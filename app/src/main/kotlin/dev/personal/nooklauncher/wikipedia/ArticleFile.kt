package dev.personal.nooklauncher.wikipedia

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** A picture as it is kept with an article: where Wikipedia has it in our size, who made it and what it may be used for. */
class KeptPicture(val name: String, val file: String, val caption: String, val address: String, val credit: String, val license: String)

/** What an article has beside its text. */
class ArticleExtras(val facts: List<Fact>, val pictures: List<KeptPicture>) {
    fun toJson(): String {
        val facts = JSONArray(facts.map { JSONObject().put("name", it.name).put("value", it.value).put("picture", it.picture) })
        val pictures = JSONArray(pictures.map {
            JSONObject().put("name", it.name).put("file", it.file).put("caption", it.caption).put("address", it.address).put("credit", it.credit).put("license", it.license)
        })
        return JSONObject().put("facts", facts).put("pictures", pictures).toString()
    }

    companion object {
        fun of(json: String): ArticleExtras {
            val all = JSONObject(json)
            fun <T> each(name: String, of: (JSONObject) -> T) = all.getJSONArray(name).let { list -> (0 until list.length()).map { of(list.getJSONObject(it)) } }
            return ArticleExtras(
                each("facts") { Fact(it.getString("name"), it.getString("value"), it.optString("picture").ifEmpty { null }) },
                each("pictures") {
                    KeptPicture(it.getString("name"), it.getString("file"), it.getString("caption"), it.optString("address"), it.optString("credit"), it.optString("license"))
                }
            )
        }
    }
}

/** Writes an article as a small EPUB, so that the reader for books shows it. The pictures stay beside it. No Android here. */
object ArticleFile {
    /** [source] is the line at the end that says where the article comes from. */
    fun write(file: File, article: ArticleText, source: String) {
        val parts = article.parts.toMutableList()
        parts[parts.size - 1] += "<p class=\"s\">${PageReader.escape(source)}</p>\n"
        val names = parts.indices.map { "part$it.html" }
        val items = names.joinToString("") { "<item id=\"$it\" href=\"$it\"/>" } + "<item id=\"css\" href=\"article.css\"/><item id=\"nav\" href=\"contents.html\" properties=\"nav\"/>"
        // Each line in as many lists as it is deep.
        val lines = article.contents.joinToString("\n") {
            "<ol>".repeat(it.depth + 1) + "<li><a href=\"${names[it.part]}#${it.anchor}\">${PageReader.escape(it.title)}</a></li>" + "</ol>".repeat(it.depth + 1)
        }
        ZipOutputStream(file.outputStream().buffered()).use { zip ->
            fun add(name: String, text: String) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray())
            }
            add("META-INF/container.xml", "<container><rootfiles><rootfile full-path=\"article.opf\"/></rootfiles></container>")
            add("article.opf", "<package><manifest>$items</manifest><spine>${names.joinToString("") { "<itemref idref=\"$it\"/>" }}</spine></package>")
            add("contents.html", "<html><body><nav>$lines</nav></body></html>")
            add("article.css", CSS)
            parts.forEachIndexed { i, part -> add(names[i], "<html><head></head><body>\n$part</body></html>") }
        }
    }

    /**
     * The classes [PageReader] and [TableWriter] use: a what the article is about, f a first paragraph, n a remark,
     * c below a picture, m a formula, h above a table and e below it, r a row, t what a block of rows is about, s the source.
     */
    private const val CSS = "p { margin: 0; text-indent: 1.4em } p.f { text-indent: 0 } h1 { font-size: 1.7em; margin: 0 0 0.1em 0 } h2 { font-size: 1.35em; margin: 1.1em 0 0.4em 0 }" +
        " h3 { font-size: 1.12em; margin: 1em 0 0.3em 0 } h4 { font-size: 1em; margin: 0.8em 0 0.2em 0 }" +
        " p.a { text-indent: 0; font-size: 0.85em; margin-bottom: 0.9em } p.n { text-indent: 0; font-style: italic; font-size: 0.9em; margin-bottom: 0.5em }" +
        " div.i { margin-top: 0.8em; margin-bottom: 0.4em } p.c { text-indent: 0; font-size: 0.8em; margin-bottom: 1em } p.m { text-indent: 0; margin: 0.6em 1.5em }" +
        " ul, ol, dl { margin: 0.5em 0 } dt { font-weight: bold } p.h { text-indent: 0; font-weight: bold; margin: 0.8em 0 0.3em 0 } p.e { font-size: 0.5em }" +
        " div.r { font-size: 0.85em } div.b { font-weight: bold } div.l { border-top: 1px solid } p.t { text-indent: 0; font-weight: bold; margin-top: 0.7em }" +
        " p.s { text-indent: 0; font-size: 0.8em; margin-top: 2em; border-top: 1px solid }"
}
