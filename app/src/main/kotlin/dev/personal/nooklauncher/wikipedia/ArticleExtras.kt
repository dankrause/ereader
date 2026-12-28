package dev.personal.nooklauncher.wikipedia

import org.json.JSONArray
import org.json.JSONObject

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
