package dev.personal.nooklauncher.feeds

import dev.personal.nooklauncher.reader.ArticleFile
import dev.personal.nooklauncher.reader.ArticleHeading
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * The text of an article as [PageWriter] made it, kept beside the EPUB for the reader. Web pages seldom say how large their
 * pictures are, and the reader has to know it before they are drawn, so the EPUB is written again once they are here. No Android here.
 */
class StoryFile(val parts: List<String>, val contents: List<ArticleHeading>, val pictures: List<WebPicture>, val end: String) {
    constructor(text: PageText, end: String) : this(text.parts, text.contents, text.pictures, end)

    fun toJson(): String = JSONObject().put("version", 1).put("parts", JSONArray(parts)).put("end", end)
        .put("contents", JSONArray(contents.map { JSONObject().put("title", it.title).put("depth", it.depth).put("part", it.part).put("anchor", it.anchor) }))
        .put("pictures", JSONArray(pictures.map { JSONObject().put("name", it.name).put("address", it.address) })).toString()

    fun writeBook(file: File) = ArticleFile.write(file, parts, contents, end)

    /** With the real sizes of the pictures that are here, each a name and its width and height; null when they are right already. */
    fun fitted(sizes: Map<String, Pair<Int, Int>>, highest: Int): StoryFile? {
        val names = HashMap<String, String>()
        for (one in pictures) {
            val (width, height) = sizes[one.name] ?: continue
            if (width <= 0 || height <= 0) continue
            val (w, h) = PageWriter.sized(width, height, highest)
            val (oldW, oldH) = SIZE.find(one.name)?.destructured?.let { (a, b) -> Pair(a.toInt(), b.toInt()) } ?: continue
            if (Math.abs(oldW - w) > NEAR || Math.abs(oldH - h) > NEAR) names[one.name] = one.name.substringBefore('-') + "-${w}x$h"
        }
        if (names.isEmpty()) return null
        return StoryFile(parts.map { part -> SOURCE.replace(part) { "<img src=\"${names[it.groupValues[1]] ?: it.groupValues[1]}\"" } }, contents, pictures.map { WebPicture(names[it.name] ?: it.name, it.address) }, end)
    }

    companion object {
        private val SIZE = Regex("-(\\d+)x(\\d+)$")
        private val SOURCE = Regex("<img src=\"([^\"]+)\"")
        private const val NEAR = 2

        fun of(json: String): StoryFile {
            val all = JSONObject(json)
            fun list(name: String) = all.getJSONArray(name).let { list -> (0 until list.length()).map { list.getJSONObject(it) } }
            val parts = all.getJSONArray("parts")
            return StoryFile(
                (0 until parts.length()).map { parts.getString(it) }, list("contents").map { ArticleHeading(it.getString("title"), it.getInt("depth"), it.getInt("part"), it.getString("anchor")) },
                list("pictures").map { WebPicture(it.getString("name"), it.getString("address")) }, all.optString("end")
            )
        }
    }
}
