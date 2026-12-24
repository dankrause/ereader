package dev.personal.nooklauncher.web

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import dev.personal.nooklauncher.MainActivity
import dev.personal.nooklauncher.pages.Screen
import dev.personal.nooklauncher.pages.Tool
import dev.personal.nooklauncher.pages.addText
import dev.personal.nooklauncher.pages.header
import dev.personal.nooklauncher.pages.mainButton
import dev.personal.nooklauncher.pages.page
import dev.personal.nooklauncher.ui.ACTION
import dev.personal.nooklauncher.ui.BLACK
import dev.personal.nooklauncher.ui.GREY
import dev.personal.nooklauncher.ui.MATCH
import dev.personal.nooklauncher.ui.Type
import dev.personal.nooklauncher.ui.button
import dev.personal.nooklauncher.ui.column
import dev.personal.nooklauncher.ui.label
import dev.personal.nooklauncher.ui.margins
import dev.personal.nooklauncher.ui.row
import dev.personal.nooklauncher.ui.size
import dev.personal.nooklauncher.ui.weight

/** Turns the web page on and off, and shows where to find it. */
class WebScreen(host: MainActivity) : Screen(host) {
    private lateinit var area: FrameLayout
    private var shown = ""

    override val tool = Tool.SETTINGS

    override fun build(): View {
        val screen = host.page()
        screen.addView(host.header("Web access", { host.back() }))
        area = FrameLayout(host)
        screen.addView(area, LinearLayout.LayoutParams(MATCH, 0, 1f).margins(host, top = 10f))
        fill()
        return screen
    }

    override fun onWeb() {
        // Only when something on the page is different: every redraw is an e-ink update.
        if (state() != shown) host.change(area) { fill() }
    }

    private fun state() = listOf(WebAccess.on, WebAccess.address(), WebAccess.code, WebAccess.connected, WebAccess.message).joinToString("|")

    private fun fill() {
        shown = state()
        area.removeAllViews()
        area.addView(if (WebAccess.on) on() else off(), FrameLayout.LayoutParams(MATCH, MATCH))
    }

    private fun off() = host.column().apply {
        addText("Add, rename and delete books from the browser on a phone or computer, on the same Wi-Fi.", Type.MEDIUM, 0f, lines = 3)
        addText("The Nook stays awake while web access is on, which uses the battery. It turns itself off after ${WebAccess.IDLE_MINUTES} minutes without use.", Type.LABEL, 10f, GREY, 4)
        addText(WebAccess.message, Type.LABEL, 14f, lines = 2)
        addView(host.mainButton("Turn on web access") { WebAccess.start(host) }, host.size(220f, ACTION).margins(host, top = 20f))
    }

    private fun on() = host.column().apply {
        val address = WebAccess.address()
        if (address == null) {
            addText("The Nook is not connected to Wi-Fi.", Type.ROW, 0f, lines = 2)
            addText("Turn on the Wi-Fi in Settings, then come back to this page.", Type.LABEL, 8f, GREY, 2)
        } else {
            val line = host.row()
            line.gravity = Gravity.TOP
            // The code is behind the "#", which a browser keeps to itself.
            line.addView(QrView(host, Qr.encode("http://$address/#${WebAccess.code}")), host.size(210f, 210f))
            val text = host.column()
            text.addText("Scan this with a phone, or type the address in a browser on the same Wi-Fi:", Type.LABEL, 6f, GREY, 4)
            text.addView(host.label(address, Type.LARGE, bold = true), host.size(-1f, -2f).margins(host, top = 8f))
            text.addText("Then enter this code:", Type.LABEL, 20f, GREY)
            text.addView(host.label(WebAccess.code.toList().joinToString(" "), Type.TITLE, bold = true), host.size(-1f, -2f).margins(host, top = 6f))
            line.addView(text, weight().margins(host, left = 24f))
            addView(line)
            val count = WebAccess.connected
            addText(if (count == 0) "No browser connected yet" else if (count == 1) "1 browser connected" else "$count browsers connected", Type.TEXT, 22f)
        }
        addText("Turns itself off after ${WebAccess.IDLE_MINUTES} minutes without use.", Type.LABEL, 6f, GREY)
        addView(host.button("Turn off web access") { WebAccess.stop() }, host.size(220f, ACTION).margins(host, top = 20f))
    }
}

@SuppressLint("ViewConstructor")
private class QrView(context: Context, private val code: Array<BooleanArray>) : View(context) {
    private val paint = Paint().apply { color = BLACK }

    override fun onDraw(canvas: Canvas) {
        // Whole pixels, so the edges stay sharp. The page is white, which gives the rest of the edge it needs.
        val unit = minOf(width, height) / (code.size + 2)
        for ((y, row) in code.withIndex()) for ((x, on) in row.withIndex()) {
            if (on) canvas.drawRect((x + 1f) * unit, (y + 1f) * unit, (x + 2f) * unit, (y + 2f) * unit, paint)
        }
    }
}
