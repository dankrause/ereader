package dev.personal.nooklauncher.reader

import android.content.Context
import android.content.pm.PackageManager
import android.content.res.AssetManager
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Environment
import android.util.Log
import java.io.File
import java.util.Locale

/** A font with its styles. One that is missing is made from the others when drawing. */
class Face(val name: String, val regular: Typeface, private val bold: Typeface?, private val italic: Typeface?, private val both: Typeface?) {
    fun dress(paint: Paint, isBold: Boolean, isItalic: Boolean) {
        val exact = when {
            isBold && isItalic -> both
            isBold -> bold
            isItalic -> italic
            else -> regular
        }
        val nearest = exact ?: if (isItalic) italic ?: bold ?: regular else regular
        paint.typeface = nearest
        paint.isFakeBoldText = isBold && exact == null && nearest !== bold
        paint.textSkewX = if (isItalic && exact == null && nearest !== italic) SLANT else 0f
    }

    private companion object {
        const val SLANT = -0.22f
    }
}

/** The fonts for reading: those of the Nook's own reader, a few that come with the launcher, and yours from the "Fonts" folder. */
object Faces {
    private const val TAG = "Faces"
    private const val ASSETS = "reader/fonts"
    const val FIRST = "Malabar"

    /** Names of the files in the Nook's reader, and what people call them. */
    private val STOCK = listOf(
        "Malabar" to "Malabar", "Baskerville" to "Baskerville", "Georgia" to "Georgia", "MundoSans" to "Mundo Sans", "JoannaSans" to "Joanna Sans",
        "AscenderSans" to "Ascender Sans", "OpenDyslexic" to "OpenDyslexic"
    )
    private val OURS = listOf("Literata" to "Literata", "Bitter" to "Bitter", "EBGaramond" to "EB Garamond", "Merriweather" to "Merriweather", "Atkinson" to "Atkinson")

    val folder get() = File(Environment.getExternalStorageDirectory(), "Fonts")

    /** For code and the like: Courier from the Nook's reader. The Nook's Android has an ordinary font under that name. */
    @Volatile
    var typed = Face("", Typeface.MONOSPACE, null, null, null)
        private set

    private var loaded: List<Face> = emptyList()
    private var seen = ""

    /** Loads them the first time, and again when the files in the folder are others. Not on the main thread. */
    @Synchronized
    fun all(context: Context): List<Face> {
        val files = folder.listFiles().orEmpty().filter { it.extension.lowercase(Locale.US) in listOf("ttf", "otf") }.sortedBy { it.name }
        val now = files.joinToString("|") { "${it.name} ${it.length()}" }
        if (loaded.isNotEmpty() && now == seen) return loaded
        val reader = nooksReader(context)
        val stock = STOCK.mapNotNull { (file, name) ->
            fun style(style: String) = reader?.let { load(it, "fonts/$file-$style.ttf") }
            style("Regular")?.let { Face(name, it, style("Bold"), style("Italic"), style("BoldItalic")) }
        }
        fun courier(style: String) = reader?.let { load(it, "fonts/CourierStd$style.otf") }
        courier("")?.let { typed = Face("", it, courier("-Bold"), courier("-Oblique"), courier("-BoldOblique")) }
        val ours = OURS.map { (file, name) ->
            fun style(style: String) = Typeface.createFromAsset(context.assets, "$ASSETS/$file-$style.ttf")
            Face(name, style("Regular"), style("Bold"), style("Italic"), style("BoldItalic"))
        }
        val known = (stock + ours).map { it.name }
        loaded = stock + ours + yours(files).filter { it.name !in known }
        seen = now
        return loaded
    }

    /** The Nook's reader keeps its fonts inside its app, and Android lets us read them there. */
    private fun nooksReader(context: Context) = try {
        context.createPackageContext("bn.ereader", 0).assets
    } catch (e: PackageManager.NameNotFoundException) {
        // Not a Nook, or the reader is gone. The other fonts remain.
        null
    }

    private fun load(assets: AssetManager, name: String): Typeface? = try {
        Typeface.createFromAsset(assets, name)
    } catch (e: RuntimeException) {
        Log.w(TAG, "can't use $name", e)
        null
    }

    /** Files such as "Vollkorn-BoldItalic.ttf" belong together by what is before the style. */
    private fun yours(files: List<File>): List<Face> = files.groupBy { STYLE.replace(it.nameWithoutExtension, "") }.mapNotNull { (name, styles) ->
        fun style(bold: Boolean, italic: Boolean) = styles.firstOrNull {
            val end = it.nameWithoutExtension.removePrefix(name).lowercase(Locale.US)
            bold == ("bold" in end) && italic == ("italic" in end || "oblique" in end)
        }?.let { load(it) }
        val regular = style(false, false) ?: styles.firstNotNullOfOrNull { load(it) } ?: return@mapNotNull null
        Face(name.replace(Regex("(?<=[a-z])(?=[A-Z])|_"), " ").trim(), regular, style(true, false), style(false, true), style(true, true))
    }

    private val STYLE = Regex("[-_ ]?(Regular|Roman|Book|Bold|BoldItalic|Bold Italic|BoldOblique|Italic|Oblique)$", RegexOption.IGNORE_CASE)

    /** A broken font file must not take the page with it. Android gives its own font for some of them. */
    fun load(file: File): Typeface? = try {
        Typeface.createFromFile(file).takeIf { it != Typeface.DEFAULT }
    } catch (e: RuntimeException) {
        Log.w(TAG, "can't use ${file.name}", e)
        null
    }

    fun List<Face>.named(name: String) = firstOrNull { it.name == name } ?: firstOrNull { it.name == FIRST } ?: first()
}

/**
 * The paints for the looks of a chapter, in one font and size. Android's paints are not for two threads at once: the
 * one that lays pages out and the one that draws them each have a set.
 */
class Pens(private val face: Face, private val book: Map<String, Face>, val em: Float) : Ruler {
    private val known = HashMap<Look, Paint>()
    private var chapter: Chapter? = null
    private var paints = arrayOfNulls<Paint>(0)
    private var widths = arrayOfNulls<FloatArray>(0)

    fun paint(ch: Chapter, look: Int): Paint {
        if (ch !== chapter) {
            chapter = ch
            paints = arrayOfNulls(ch.looks.size)
            widths = arrayOfNulls(ch.looks.size)
        }
        return paints[look] ?: known.getOrPut(ch.looks[look]) { paint(ch.looks[look]) }.also { paints[look] = it }
    }

    private fun paint(look: Look) = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        val font = when (look.family) {
            null -> face
            "sans-serif" -> SANS
            "monospace" -> Faces.typed
            else -> book[look.family] ?: face
        }
        font.dress(this, look.bold, look.italic)
        textSize = em * look.size
        isUnderlineText = look.underlined
        color = -0x1000000 or (look.grey * 0x10101)
    }

    override fun width(chars: CharArray, count: Int, chapter: Chapter, look: Int): Float {
        val paint = paint(chapter, look)
        val l = chapter.looks[look]
        if (l.upper) for (i in 0 until count) chars[i] = chars[i].uppercaseChar()
        // Single letters come by all the time: spaces and hyphens.
        if (count == 1 && chars[0].code < SMALL) {
            val known = widths[look] ?: FloatArray(SMALL) { -1f }.also { widths[look] = it }
            val c = chars[0].code
            if (known[c] < 0) known[c] = paint.measureText(chars, 0, 1) + l.spacing * em
            return known[c]
        }
        return paint.measureText(chars, 0, count) + count * l.spacing * em
    }

    private companion object {
        const val SMALL = 128
        val SANS = Face("", Typeface.SANS_SERIF, Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD), Typeface.create(Typeface.SANS_SERIF, Typeface.ITALIC), Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD_ITALIC))
    }
}
