package dev.personal.nooklauncher.feeds

import org.junit.Test
import java.io.File

/** Shows what becomes of real pages and feeds, when PAGES names a folder with some: nothing here can fail, it is for reading. */
class PagesTest {
    @Test fun realPages() {
        val folder = System.getenv("PAGES")?.let { File(it) } ?: return
        val out = File(folder, "out").apply { mkdirs() }
        val summary = StringBuilder()
        for (file in folder.listFiles()!!.sorted()) {
            val text = file.takeIf { it.isFile && it.extension in listOf("html", "feed", "xml") }?.readText() ?: continue
            val start = System.nanoTime()
            if (file.extension == "html") {
                val main = MainText(text)
                val page = PageWriter("https://example.org/a/", main.title, "").write(main.ofPage(), main.picture)
                summary.append("${file.name}\t${page.words}\t${page.pictures.size}\t${(System.nanoTime() - start) / 1_000_000}\t${main.title}\n")
                File(out, file.name).writeText(page.parts.joinToString("\n"))
            } else {
                val feed = FeedReader.read(text, "https://example.org/feed")
                summary.append("${file.name}\t${feed?.title}\t${feed?.isShort}\t${feed?.items?.size}\t${feed?.site}\n")
                feed?.items?.take(3)?.forEachIndexed { i, item ->
                    val page = PageWriter(item.link, item.title, "").write(MainText(item.html).ofFeed())
                    summary.append("\t${item.kind}\t${page.words}\t${page.pictures.size}\t${java.util.Date(item.time)}\t${item.title}\n")
                    File(out, file.nameWithoutExtension + ".$i.item").writeText(page.parts.joinToString("\n"))
                }
            }
        }
        File(out, "summary.txt").writeText(summary.toString())
    }
}
