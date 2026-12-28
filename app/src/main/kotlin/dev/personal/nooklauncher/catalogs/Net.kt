package dev.personal.nooklauncher.catalogs

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import dev.personal.nooklauncher.system.Awake
import dev.personal.nooklauncher.system.md5
import dev.personal.nooklauncher.system.online
import okhttp3.ConnectionSpec
import okhttp3.Credentials
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.conscrypt.Conscrypt
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.Inet6Address
import java.net.UnknownHostException
import java.security.KeyStore
import java.security.SecureRandom
import java.security.cert.CertificateFactory
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLException
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/** A problem described in words for the screen. */
open class Problem(message: String) : IOException(message)

/**
 * Web access for the catalogs. Android 4.4 can't talk to most of today's HTTPS sites, so this brings its own TLS
 * (Conscrypt) and its own root certificates (assets/roots.pem, Mozilla's list).
 */
object Net {
    private const val AGENT = "NookLauncher"
    @Volatile private var client: OkHttpClient? = null

    /** Hosts that aren't on the web, and who answers for them in the same way: the book club, whose Nooks look like catalogs. */
    val inside = ConcurrentHashMap<String, (HttpUrl, Map<String, String>) -> Response>()

    fun isInside(url: String) = HttpUrl.parse(url)?.host() in inside.keys

    /** [catalog] supplies the login, which is only ever sent to that catalog's own server. */
    fun get(context: Context, url: String, catalog: Catalog?, headers: Map<String, String> = emptyMap()): Response {
        val address = HttpUrl.parse(url) ?: throw Problem("This address can’t be opened: $url")
        if (!online(context)) throw Problem("The Nook is not connected to Wi-Fi.")
        inside[address.host()]?.let { return it(address, headers) }
        val request = Request.Builder().url(address).header("User-Agent", AGENT)
        headers.forEach { (name, value) -> request.header(name, value) }
        if (catalog != null) request.tag(Catalog::class.java, catalog)
        stayFast(context)
        val start = SystemClock.uptimeMillis()
        val web = client(context)
        val ready = SystemClock.uptimeMillis()
        return web.newCall(request.build()).execute().also {
            Log.i("Net", "${address.host()}: ${it.code()}, ${it.protocol()}, setup ${ready - start} ms, answer ${SystemClock.uptimeMillis() - ready} ms")
        }
    }

    /** The code and the MIME type of what is at an address, without the thing itself. Never with a login. */
    fun kind(context: Context, url: String, method: String): Pair<Int, String?> {
        val address = HttpUrl.parse(url) ?: throw Problem("This address can’t be opened: $url")
        if (!online(context)) throw Problem("The Nook is not connected to Wi-Fi.")
        val request = Request.Builder().url(address).header("User-Agent", AGENT).header("Accept", FEEDS).method(method, null).build()
        // It shares the connections of the other one.
        val brief = client(context).newBuilder().callTimeout(KIND_S, TimeUnit.SECONDS).build()
        return brief.newCall(request).execute().use { Pair(it.code(), it.header("Content-Type")) }
    }

    /** For anything but reading a page: the book club's mailbox. Follows no login. */
    fun send(context: Context, request: Request.Builder): Response {
        if (!online(context)) throw Problem("The Nook is not connected to Wi-Fi.")
        stayFast(context)
        return client(context).newCall(request.header("User-Agent", AGENT).build()).execute()
    }

    /** Throws a [Problem] unless the server sent what was asked for. */
    fun check(response: Response, catalog: Catalog?) {
        if (response.isSuccessful) return
        val host = response.request().url().host()
        throw Problem(
            when (response.code()) {
                401 -> if (catalog?.user.isNullOrEmpty()) "$host needs a user name and password." else "$host didn’t accept the user name or password."
                403 -> "$host refused access."
                404, 410 -> "$host doesn’t have this page any more."
                429 -> "$host asks to slow down. Try again in a few minutes."
                else -> "$host answered with error ${response.code()}."
            }
        )
    }

    fun describe(e: Throwable): String = when (e) {
        is Problem -> e.message.orEmpty()
        is UnknownHostException -> "Can’t find this server. Check the address and the Wi-Fi."
        is ConnectException -> "The server doesn’t answer."
        is InterruptedIOException -> "The server took too long to answer."
        is SSLException -> "No secure connection: ${e.message?.take(90)}"
        is OutOfMemoryError -> "This page is too large for the Nook."
        is IOException -> "The connection broke off. Try again."
        else -> "Something went wrong: ${e.message ?: e.javaClass.simpleName}"
    }

    private val main = Handler(Looper.getMainLooper())
    private var fast: Awake? = null

    /** Whether the launcher is on screen; set on the main thread. */
    @Volatile var inFront = false
        set(value) {
            field = value
            // Now, not in 30 seconds: that clock stands still while the Nook sleeps, and the lock would stay all night.
            if (!value) fast?.release()
        }

    /** Without this the Wi-Fi chip naps between packets, and every answer waits for it. Ends by itself. Downloads have their own. */
    private fun stayFast(context: Context) = main.post {
        if (!inFront || !online(context)) return@post
        val lock = fast ?: Awake(context, "web", cpu = false).also { fast = it }
        lock.hold(FAST_MS)
    }

    fun warmUp(context: Context) {
        stayFast(context)
        client(context)
    }

    private fun client(context: Context) = client ?: synchronized(this) {
        client ?: build(context.applicationContext).also { client = it }
    }

    private fun build(context: Context): OkHttpClient {
        val trust = trustManager(context)
        val tls = SSLContext.getInstance("TLS", Conscrypt.newProvider())
        tls.init(null, arrayOf(trust), null)
        return OkHttpClient.Builder()
            .sslSocketFactory(tls.socketFactory, trust)
            .connectionSpecs(listOf(ConnectionSpec.MODERN_TLS, ConnectionSpec.COMPATIBLE_TLS, ConnectionSpec.CLEARTEXT))
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(40, TimeUnit.SECONDS)
            // IPv6 on the Nook often hangs until the time is up, so it comes last.
            .dns { host -> Dns.SYSTEM.lookup(host).sortedBy { it is Inet6Address } }
            .authenticator { _, response -> login(response) }
            .build()
    }

    private fun trustManager(context: Context): X509TrustManager {
        val roots = KeyStore.getInstance(KeyStore.getDefaultType())
        roots.load(null)
        val factory = CertificateFactory.getInstance("X.509")
        context.assets.open("roots.pem").use { it.reader().readText() }.split(END).forEachIndexed { i, pem ->
            if (BEGIN in pem) try {
                val one = pem.substring(pem.indexOf(BEGIN)) + END + "\n"
                roots.setCertificateEntry("root$i", factory.generateCertificate(one.byteInputStream()))
            } catch (e: Exception) {
                // a key type this Android doesn't know
            }
        }
        // Certificates you installed yourself, for a server at home.
        try {
            val installed = KeyStore.getInstance("AndroidCAStore").apply { load(null) }
            for (name in installed.aliases()) if (name.startsWith("user:")) roots.setCertificateEntry(name, installed.getCertificate(name))
        } catch (e: Exception) {
            // none
        }
        val managers = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(roots) }
        return managers.trustManagers.filterIsInstance<X509TrustManager>().first()
    }

    // ---------- login ----------

    /** Answers a server that asks for a login: Digest (Calibre's default) or Basic. */
    private fun login(response: Response): Request? {
        val request = response.request()
        val catalog = request.tag(Catalog::class.java) ?: return null
        val home = HttpUrl.parse(catalog.url) ?: return null
        val url = request.url()
        val same = url.host() == home.host() && url.port() == home.port() && url.scheme() == home.scheme()
        // Already tried, or another server: leave it at "not allowed".
        if (catalog.user.isEmpty() || !same || request.header("Authorization") != null) return null
        val asked = response.headers("WWW-Authenticate")
        val digest = asked.firstOrNull { it.startsWith("Digest", true) }
        val answer = when {
            digest != null -> digest(digest, catalog, request.method(), url.encodedPath() + (url.encodedQuery()?.let { "?$it" } ?: ""))
            asked.any { it.startsWith("Basic", true) } -> Credentials.basic(catalog.user, catalog.password, Charsets.UTF_8)
            else -> null
        } ?: return null
        return request.newBuilder().header("Authorization", answer).build()
    }

    fun digest(challenge: String, catalog: Catalog, method: String, uri: String): String? {
        val asked = Regex("(\\w+)\\s*=\\s*(?:\"([^\"]*)\"|([^\\s,]+))").findAll(challenge)
            .associate { it.groupValues[1].lowercase() to (it.groupValues[2] + it.groupValues[3]) }
        val algorithm = asked["algorithm"] ?: "MD5"
        if (!algorithm.equals("MD5", true)) return null
        val realm = asked["realm"].orEmpty()
        val nonce = asked["nonce"] ?: return null
        val who = md5("${catalog.user}:$realm:${catalog.password}")
        val what = md5("$method:$uri")
        val out = StringBuilder("Digest username=\"${catalog.user}\", realm=\"$realm\", nonce=\"$nonce\", uri=\"$uri\", algorithm=MD5")
        if (asked["qop"]?.split(',')?.any { it.trim() == "auth" } == true) {
            val own = "%016x".format(SecureRandom().nextLong())
            out.append(", qop=auth, nc=00000001, cnonce=\"$own\", response=\"${md5("$who:$nonce:00000001:$own:auth:$what")}\"")
        } else {
            out.append(", response=\"${md5("$who:$nonce:$what")}\"")
        }
        asked["opaque"]?.let { out.append(", opaque=\"$it\"") }
        return out.toString()
    }

    /** What we ask servers for. */
    const val FEEDS = "application/opds+json;q=0.8, application/atom+xml, */*;q=0.5"
    private const val KIND_S = 8L
    private const val FAST_MS = 30_000L
    private const val BEGIN = "-----BEGIN CERTIFICATE-----"
    private const val END = "-----END CERTIFICATE-----"
}
