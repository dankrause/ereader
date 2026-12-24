package dev.personal.nooklauncher.online

import java.util.Calendar
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import dev.personal.nooklauncher.books.Epub
import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClubsTest {
    private val club = JSONObject(
        """{"rev":7,"main":{"name":"Thursday Readers","curator":null,"secret":true,"comments":true,"openInvite":false,"code":"MAPLE 4827","offer":null,"names":{"a":"Dana","b":"Kim"},
        "members":[{"id":"a","name":"Dana","since":1},{"id":"b","name":"Kim","since":2}],"banned":{},"invited":{},
        "current":{"id":"m","title":"Middlemarch","authors":"George Eliot","hash":"00","size":5,"file":"there","out":[]},"next":null,"target":{"date":"2027-01-15"}},
        "places":{"b":{"seen":5,"place":{"book":"m","page":61,"pages":100,"heading":"Two"},"marks":3}},
        "decide":{"round":{"id":"r","by":"b","stage":"vote","until":9,"secret":true,"books":[{"id":"x","title":"X"},{"id":"y","title":"Y"}],"answers":{"b":"book"},"comments":[],"voted":["b"],"mine":null},
        "proposals":[{"id":"p","kind":"target","by":"b","until":9,"state":"open","secret":true,"comments":[],"voted":["b"],"mine":null,"target":{"weekly":5}}]},
        "done":{"decided":[{"id":"d1","kind":"finish","at":1},{"id":"d2","kind":"left","who":"c","at":2}],"shelf":[{"id":"s","title":"Emma","ratings":{},"members":["a"],"ended":3,"started":2}]}}"""
    )

    private fun after(act: JSONObject) = OnlineClub("c", foresee(club, "a", act))
    private fun act(what: String) = JSONObject().put("do", what)

    @Test fun readsWhatTheServiceSays() {
        val c = OnlineClub("c", club)
        assertFalse(c.isCurated)
        assertEquals("Middlemarch", c.current?.title)
        assertNull(c.next)
        assertEquals(Goal(date = "2027-01-15"), c.goal)
        assertEquals(61, c.places["b"]?.page)
        assertNull("not voted, which isn't the same as voting for nothing", c.round?.mine)
        assertEquals(5, c.proposals[0].goal?.weekly)
        assertEquals("the newest first", "d2", c.decided[0].id)
        assertEquals("You", c.nameOf("a", "a"))
        assertTrue(c.mayInvite("a"))
    }

    @Test fun whatYouDidShowsAtOnce() {
        assertEquals(false, after(act("vote").put("id", "p").put("yes", false)).proposals[0].mine)
        assertEquals(setOf("a", "b"), after(act("vote").put("id", "p").put("yes", true)).proposals[0].voted)
        assertEquals(listOf("y"), after(act("rank").put("books", JSONArray(listOf("y")))).round?.mine)
        assertEquals(setOf("a"), after(act("sit").put("book", "m").put("out", true)).current?.out)
        assertEquals(4, after(act("rate").put("book", "s").put("stars", 4)).shelf[0].ratings["a"])
        assertEquals("Hello", after(act("say").put("on", "p").put("at", 3L).put("text", "Hello")).proposals[0].comments[0].text)
        assertNull("nothing is changed for good", OnlineClub("c", club).proposals[0].mine)
    }

    @Test fun survivesARestart() {
        val state = State(
            JSONObject().put("uid", "a"), mapOf("c" to club), listOf(act("pass").put("club", "c")), listOf(News("Thursday Readers", "Too late.")),
            mapOf(State.nameOf("c", "m") to Reads(true, "/x.epub", true, 9, setOf("b:1"), mapOf("5" to "sum"), "about", "{}", 3), State.nameOf("c", "n") to Reads()), mapOf("00" to "/x.epub"), setOf("c"), -5, 8
        )
        val again = State.of(JSONObject(state.toJson().toString()))
        assertEquals(state.toJson().toString(), again.toJson().toString())
        assertEquals(state.reads, again.reads)
        assertNull("not decided yet", again.reads.getValue("c/n").shares)
    }

    @Test fun aDamagedFileFallsBackToTheOneBefore() {
        val file = File.createTempFile("clubs", ".json")
        State.write(file, State(met = 1))
        State.write(file, State(met = 2))
        assertEquals(2, State.read(file).met)
        file.writeText("{\"met\":")
        assertEquals(1, State.read(file).met)
    }

    private fun at(year: Int, month: Int, day: Int, hour: Int = 12) = Calendar.getInstance().apply { clear(); set(year, month - 1, day, hour, 0) }.timeInMillis

    @Test fun daysInWords() {
        val now = at(2026, 12, 24, 22)
        assertEquals("today", dayName(at(2026, 12, 24, 23), now))
        assertEquals("tomorrow", dayName(at(2026, 12, 25, 1), now))
        assertEquals("Thursday, a week from now, could be either", "December 31", dayName(at(2026, 12, 31), now))
        assertEquals("yesterday", pastDay(at(2026, 12, 23, 1), now))
        assertEquals("Connect by Friday to count your vote", deadline(at(2026, 12, 25), at(2026, 12, 20), "to count your vote"))
        assertEquals("The time is up. Connect to see the result.", deadline(now - 1, now, "to count your vote"))
    }

    @Test fun pace() {
        val now = at(2026, 12, 24)
        assertEquals("2027-01-15", goalDate(22, now))
        assertEquals("Finish by January 15", goalText(Goal("2027-01-15")))
        assertEquals("About 22 pages a day from here.", paceText(Goal("2027-01-15"), 420, 912, now))
        assertEquals("You are there.", paceText(Goal("2027-01-15"), 912, 912, now))
        assertEquals("The day has passed. You have 1 page to go.", paceText(Goal("2026-12-20"), 911, 912, now))
        assertEquals("", paceText(Goal(weekly = 2), 3, 9, now))
    }

    @Test fun results() {
        fun d(text: String) = outcomeText(Decision(JSONObject(text)))
        assertEquals("Passed, 3 for, 1 against", d("""{"kind":"finish","yes":3,"no":1,"voted":4,"of":5,"passed":true}"""))
        assertEquals("Too few votes: 1 of 5", d("""{"kind":"finish","yes":1,"no":0,"voted":1,"of":5,"passed":false,"why":"few"}"""))
        assertEquals("“X” won", d("""{"kind":"next","winner":"x","books":[{"id":"x","title":"X"}],"voted":2,"of":2}"""))
        assertEquals("Advisory · 1 for, 0 against", d("""{"kind":"finish","yes":1,"no":0,"voted":1,"of":5,"advice":true,"open":true}"""))
    }

    @Test fun isbns() {
        assertEquals("9780441013593", isbnOf("urn:isbn:978-0-441-01359-3"))
        assertEquals("", isbnOf("urn:uuid:1234"))
    }

    private fun epub(vararg files: Pair<String, String>) = File.createTempFile("book", ".epub").apply {
        ZipOutputStream(outputStream()).use { zip ->
            for ((name, text) in files) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray())
            }
        }
    }

    private fun encrypted(how: String) = Pair("META-INF/encryption.xml", "<encryption><enc:EncryptedData><enc:EncryptionMethod Algorithm=\"$how\"/></enc:EncryptedData></encryption>")

    @Test fun copyProtection() {
        assertFalse(Epub.isLocked(epub(Pair("a.html", "x"))))
        assertFalse("disguised fonts are fine", Epub.isLocked(epub(encrypted("http://www.idpf.org/2008/embedding"))))
        assertTrue(Epub.isLocked(epub(encrypted("http://www.w3.org/2001/04/xmlenc#aes128-cbc"))))
        assertTrue(Epub.isLocked(epub(Pair("META-INF/rights.xml", "<rights/>"))))
    }
}
