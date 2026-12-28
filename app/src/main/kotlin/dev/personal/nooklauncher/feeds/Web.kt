package dev.personal.nooklauncher.feeds

import android.content.Context
import dev.personal.nooklauncher.catalogs.Net
import dev.personal.nooklauncher.catalogs.Problem
import dev.personal.nooklauncher.wikipedia.Wikipedia
import okhttp3.Response
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException

/** A page that can't be shown as an article, because its website refuses it or because it hardly has any text. */
class Refused(message: String) : Problem(message)

/** A feed that was found at an address, with what its server wants to hear the next time. */
class FoundFeed(val address: String, val text: FeedText, val etag: String, val changed: String) {
    /** For one with summaries: whether the web page of an article gave its full text. Null when that wasn't tried. */
    var hasFull: Boolean? = null
    val name get() = text.title.ifEmpty { Address.site(address) }
}

/** What feeds ask of the web. Everything here is slow and stays off the main thread. */
object Web {
    private const val MOST_FEED = 6_000_000
    private const val MOST_PAGE = 5_000_000
    private const val MOST_PICTURE = 6_000_000L
    private const val MOST_FOUND = 3
    /** With fewer words than this a page is a video, a login or a notice. */
    private const val FEW = 100
    private const val FEEDS = "application/atom+xml, application/rss+xml, application/xml;q=0.9, text/html;q=0.8, */*;q=0.5"
    private const val PICTURES = "image/jpeg, image/png, image/webp, image/gif"

    private fun get(context: Context, address: String, accept: String, more: Map<String, String> = emptyMap()) =
        Net.get(context, address, null, Wikipedia.agent(context) + mapOf("Accept" to accept) + more)

    private fun text(response: Response, most: Int): String {
        val body = response.body() ?: throw Problem("The server sent nothing.")
        val out = ByteArrayOutputStream()
        body.byteStream().use { input ->
            val buffer = ByteArray(16_384)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                out.write(buffer, 0, count)
                if (out.size() > most) throw Problem("This is too large for the Nook.")
            }
        }
        return FeedReader.textOf(out.toByteArray(), body.contentType()?.charset()?.name())
    }

    // ---------- feeds ----------

    /** Null when nothing has changed since the last time. */
    fun feed(context: Context, feed: Feed): FoundFeed? {
        val known = HashMap<String, String>()
        if (feed.etag.isNotEmpty()) known["If-None-Match"] = feed.etag
        if (feed.changed.isNotEmpty()) known["If-Modified-Since"] = feed.changed
        get(context, feed.address, FEEDS, known).use { response ->
            if (response.code() == 304) return null
            Net.check(response, null)
            return found(response, feed.address, text(response, MOST_FEED)) ?: throw Problem("There is no feed at this address any more.")
        }
    }

    private fun found(response: Response, address: String, text: String) =
        FeedReader.read(text, address)?.let { FoundFeed(address, it, response.header("ETag").orEmpty(), response.header("Last-Modified").orEmpty()) }

    /** The feed at an address that is known to have one. */
    fun one(context: Context, address: String): FoundFeed = feed(context, Feed(address, ""))!!

    /** The feeds of a website, or the one at this very address. */
    fun find(context: Context, address: String): List<FoundFeed> {
        val page: String
        val place: String
        get(context, address, FEEDS).use { response ->
            Net.check(response, null)
            place = response.request().url().toString()
            page = text(response, MOST_FEED)
            found(response, place, page)?.let { return listOf(it.tried(context)) }
        }
        fun open(link: String) = try {
            get(context, link, FEEDS).use { if (it.isSuccessful) found(it, it.request().url().toString(), text(it, MOST_FEED)) else null }
        } catch (e: IOException) {
            null
        }
        val named = FeedReader.named(page, place).take(MOST_FOUND).mapNotNull { open(it.address) }
        val all = named.ifEmpty { listOfNotNull(FeedReader.guesses(place).asSequence().mapNotNull { open(it) }.firstOrNull()) }
        return all.distinctBy { it.address }.map { it.tried(context) }
    }

    /** Whether you can read more than its summaries. The second article counts too, as the newest may be a video. */
    private fun FoundFeed.tried(context: Context): FoundFeed {
        if (text.isShort) hasFull = text.items.filter { it.link.isNotEmpty() }.take(2).any { item ->
            try {
                page(context, item.link, "", "", words(item.html))
                true
            } catch (e: IOException) {
                false
            }
        }
        return this
    }

    fun words(html: String) = FeedReader.line(html).split(' ').count { it.isNotEmpty() }

    // ---------- pages ----------

    class Page(val title: String, val text: PageText)

    /** The article of a web page. With an empty [title] it gets its own. [known] is how many words the Nook has of it already. */
    fun page(context: Context, link: String, title: String, below: String, known: Int): Page {
        val html: String
        val place: String
        get(context, link, "text/html, application/xhtml+xml").use { response ->
            if (response.code() in listOf(401, 402, 403, 404, 410, 451)) throw Refused("The website doesn’t give this page to the Nook.")
            Net.check(response, null)
            val type = response.body()?.contentType()?.subtype().orEmpty()
            if (type.isNotEmpty() && "html" !in type) throw Refused("This isn’t a page with text.")
            place = response.request().url().toString()
            html = text(response, MOST_PAGE)
        }
        val main = MainText(html)
        val name = title.ifEmpty { main.title.ifEmpty { Address.shown(link) } }
        val text = PageWriter(place, name, below).write(main.ofPage(), main.picture)
        if (text.words < maxOf(FEW, known + known / 4)) throw Refused("This page has hardly any text the Nook can show.")
        return Page(name, text)
    }

    // ---------- pictures ----------

    /** One that doesn't exist any more leaves an empty file, so that nobody asks for it again. */
    fun picture(context: Context, address: String, to: File) {
        get(context, address, PICTURES).use { response ->
            if (response.code() == 429 || response.code() >= 500) Net.check(response, null)
            val body = response.body()
            if (response.isSuccessful && body != null && body.contentLength() <= MOST_PICTURE) to.outputStream().use { out ->
                val input = body.byteStream()
                val buffer = ByteArray(16_384)
                var size = 0L
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    size += count
                    if (size > MOST_PICTURE) break
                    out.write(buffer, 0, count)
                }
                if (size > MOST_PICTURE) out.channel.truncate(0)
            } else to.createNewFile()
        }
    }
}

