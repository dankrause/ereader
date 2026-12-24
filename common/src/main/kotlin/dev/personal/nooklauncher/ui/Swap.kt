package dev.personal.nooklauncher.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import dev.personal.nooklauncher.device.EInk

/**
 * Controls that can use the panel's fast black-and-white mode (DU).
 *
 * The rule: a tap may only swap black and white inside a fixed rectangle. The rounded border belongs to the parent
 * and is never redrawn, so slight ghosting right at the edge is the only cost.
 */
typealias Painter = (canvas: Canvas, paint: Paint, width: Float, height: Float) -> Unit

/** The rectangle that swaps. Only [set] redraws it, always in the fast mode. */
@SuppressLint("ViewConstructor")
class SwapFace(context: Context, private var on: Boolean, private val painter: Painter) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    fun set(value: Boolean) {
        if (value == on) return
        on = value
        EInk.invalidate(this, EInk.DU)
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(if (on) BLACK else WHITE)
        paint.color = if (on) WHITE else BLACK
        paint.style = Paint.Style.FILL
        painter(canvas, paint, width.toFloat(), height.toFloat())
    }
}

fun Context.textPainter(text: String, size: Float = Type.SMALL): Painter = { canvas, paint, w, h ->
    paint.textSize = dp(size).toFloat()
    paint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    paint.textAlign = Paint.Align.CENTER
    canvas.drawText(text, w / 2, h / 2 - (paint.ascent() + paint.descent()) / 2, paint)
}

/** On/off control: black when on. */
@SuppressLint("ViewConstructor")
class SwapToggle(context: Context, on: Boolean, painter: Painter, border: Boolean = true, onChange: (Boolean) -> Unit) :
    FrameLayout(context) {
    private val face = SwapFace(context, on, painter)
    var isOn = on
        private set

    init {
        if (border) background = context.outline()
        val inset = context.dp(2f)
        addView(face, LayoutParams(MATCH, MATCH).apply { setMargins(inset, inset, inset, inset) })
        setOnClickListener {
            show(!isOn)
            onChange(isOn)
        }
    }

    /** Shows a state without reporting it as a change. */
    fun show(value: Boolean) {
        isOn = value
        face.set(value)
    }
}

/** One choice out of a few, in a single bordered strip. */
@SuppressLint("ViewConstructor")
open class SwapGroup(context: Context, painters: List<Painter>, weights: List<Float>, selected: Int, onPick: (Int) -> Unit) :
    LinearLayout(context) {
    private val faces = painters.mapIndexed { i, painter -> SwapFace(context, i == selected, painter) }

    constructor(context: Context, labels: List<String>, selected: Int, onPick: (Int) -> Unit) :
        this(context, labels.map { context.textPainter(it) }, labels.map { it.length + 3f }, selected, onPick)

    init {
        orientation = HORIZONTAL
        background = context.outline()
        val inset = context.dp(2f)
        setPadding(inset, inset, inset, inset)
        faces.forEachIndexed { i, face ->
            addView(face, LayoutParams(0, MATCH, weights[i]))
            face.setOnClickListener {
                show(i)
                onPick(i)
            }
        }
    }

    /** A touch on the border counts for the choice beside it, so that all of the control's height reacts. */
    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            val x = event.x.coerceIn(paddingLeft.toFloat(), width - paddingRight - 1f)
            val y = event.y.coerceIn(paddingTop.toFloat(), height - paddingBottom - 1f)
            event.setLocation(x, y)
        }
        return super.dispatchTouchEvent(event)
    }

    /** Marks a choice without reporting it as a pick. */
    fun show(selected: Int) = faces.forEachIndexed { i, face -> face.set(i == selected) }
}

/** One choice out of a few, as plain words. The chosen one is underlined, and only the line is redrawn. */
@SuppressLint("ViewConstructor")
class Tabs(context: Context, labels: List<String>, selected: Int, bold: Boolean = true, onPick: (Int) -> Unit) : LinearLayout(context) {
    private val lines = labels.mapIndexed { i, _ -> SwapFace(context, i == selected) { _, _, _, _ -> } }

    init {
        orientation = HORIZONTAL
        labels.forEachIndexed { i, text ->
            val tab = context.column()
            val word = context.label(text, Type.TEXT, bold = bold)
            word.gravity = Gravity.BOTTOM
            tab.addView(word, LayoutParams(WRAP, 0, 1f))
            tab.addView(lines[i], LayoutParams(MATCH, context.dp(LINE)).margins(context, top = LINE_GAP))
            // The space between two tabs belongs to the left one, so there is no dead strip to miss.
            val box = FrameLayout(context)
            if (i < labels.size - 1) box.setPadding(0, 0, context.dp(GAP), 0)
            box.addView(tab, FrameLayout.LayoutParams(WRAP, MATCH))
            box.setOnClickListener {
                lines.forEachIndexed { k, line -> line.set(k == i) }
                onPick(i)
            }
            addView(box, LayoutParams(WRAP, MATCH))
        }
    }

    companion object {
        private const val GAP = 19f
        private const val LINE = 2.5f
        private const val LINE_GAP = 3f
        /** What is below the words of the tabs. */
        const val BELOW = LINE + LINE_GAP
    }
}

/** Puts text in the same row as [Tabs] on the same line as their words. */
fun <T : TextView> T.besideTabs(): T = apply {
    gravity = (gravity and Gravity.HORIZONTAL_GRAVITY_MASK) or Gravity.BOTTOM
    setPadding(paddingLeft, 0, paddingRight, context.dp(Tabs.BELOW))
}

/** Minus, value, plus. Only the value changes, and it is pure black on white, so it is updated fast too. */
@SuppressLint("ViewConstructor")
open class Stepper(context: Context, value: String, onStep: (Int) -> String) : LinearLayout(context) {
    private var shown = value
    private val face = SwapFace(context, false) { c, p, w, h -> context.textPainter(shown, Type.LABEL)(c, p, w, h) }

    init {
        orientation = HORIZONTAL
        addView(context.button("−") { show(onStep(-1)) }, context.size(TARGET, TARGET))
        addView(face, LayoutParams(0, MATCH, 1f))
        addView(context.button("+") { show(onStep(1)) }, context.size(TARGET, TARGET))
        for (i in listOf(0, 2)) getChildAt(i).setPadding(0, 0, 0, 0)
    }

    fun show(value: String) {
        if (value == shown) return
        shown = value
        EInk.invalidate(face, EInk.DU)
    }
}
