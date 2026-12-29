package app.shelflink.devicetests

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import org.junit.Assert.assertNotEquals
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters

/** Reads the books that BrowserTest put on the shelf. */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class ReaderTest {

    private val phone = Phone()

    private fun open(title: String) {
        phone.closeApp()
        phone.openApp()
        phone.tap(By.textContains(title))
        phone.showControls()
        Thread.sleep(1200)
    }

    private fun openAlice() = open("Adventures in Wonderland")

    private fun close() {
        phone.device.pressBack()
        Thread.sleep(700)
    }

    @Test
    fun a_contentsAndReturning() {
        openAlice()
        phone.tap("Contents")
        phone.see(By.textStartsWith("I. "))
        phone.picture("reader-contents")
        phone.tap(By.textStartsWith("III. "))
        phone.see(By.textStartsWith("Back to"))
        phone.picture("reader-return-button")
        phone.hideControls()
        repeat(2) { phone.swipePage() }
        phone.picture("reader-page")
    }

    @Test
    fun b_themesAndTextSettings() {
        openAlice()
        phone.tap("Display")
        phone.picture("display-theme")
        for (theme in listOf("Sepia", "Sage", "Dusk", "Black", "Paper")) {
            phone.see(By.text("Light"))
            if (!phone.sees(theme)) phone.device.swipe(900, themeRow(), 300, themeRow(), 15)
            phone.tap(theme)
            Thread.sleep(500)
            phone.picture("theme-${theme.lowercase()}")
            phone.device.swipe(300, themeRow(), 1000, themeRow(), 15)
            Thread.sleep(400)
        }
        phone.tap("Text")
        phone.tapIcon("Larger text")
        phone.tapIcon("Larger text")
        phone.see("120%")
        phone.tap("Literata")
        Thread.sleep(700)
        phone.picture("display-text")
        phone.scrollDown()
        phone.tapIcon("Lines: more")
        phone.tapIcon("Lines: more")
        phone.scrollDown()
        phone.tap("Both sides")
        Thread.sleep(700)
        phone.picture("display-spacing")
        phone.tap("Page")
        phone.picture("display-page")
        close()
        phone.hideControls()
        phone.picture("reader-own-settings")
        openAlice()
        phone.tap("Display")
        phone.tap("Text")
        phone.see("120%")
        phone.scrollDown()
        phone.see("150%")
        phone.tap("Page")
        phone.tap("Scroll")
        close()
        phone.hideControls()
        phone.device.swipe(540, 1800, 540, 900, 20)
        Thread.sleep(700)
        phone.picture("reader-scrolling")
        phone.showControls()
        phone.tap("Display")
        phone.tap("Page")
        phone.tap("Turn pages")
        close()
    }

    private fun themeRow() = phone.see(By.text("Paper"), 3).visibleCenter.y

    @Test
    fun c_bookmarksHighlightsAndNotes() {
        openAlice()
        phone.tapIcon("Add bookmark")
        phone.see(By.desc("Remove bookmark"))
        phone.picture("reader-bookmark")
        phone.hideControls()
        select()
        phone.picture("reader-selection")
        phone.tap("Highlight")
        Thread.sleep(1200)
        phone.picture("reader-highlight")
        phone.device.click(540, WORD)
        phone.see("Your note")
        phone.picture("note-sheet")
        phone.tapIcon("Blue")
        phone.type("Remember this")
        phone.device.waitForIdle(1000)
        phone.tap("Done")
        Thread.sleep(800)
        phone.showControls()
        phone.tap("Contents")
        phone.tap("Bookmarks")
        phone.see(By.desc("Remove bookmark"))
        phone.picture("contents-bookmarks")
        phone.tap("Notes")
        phone.see("Remember this")
        phone.picture("contents-notes")
        close()
        openAlice()
        phone.tap("Contents")
        phone.tap("Notes")
        phone.see("Remember this")
        close()
    }

    private fun select() {
        phone.device.swipe(540, WORD, 540, WORD, 220)
        phone.see("Highlight")
    }

    @Test
    fun d_searching() {
        openAlice()
        phone.tapIcon("Search this book")
        phone.type("rabbit")
        phone.device.pressEnter()
        phone.see(By.textContains("results"))
        Thread.sleep(1500)
        phone.picture("search-results")
        phone.tap(By.textContains("abbit").clazz("android.widget.TextView"))
        phone.see(By.textStartsWith("1 of "))
        Thread.sleep(1200)
        phone.picture("search-hit")
        phone.tapIcon("Next result")
        phone.see(By.textStartsWith("2 of "))
        phone.tapIcon("Close search")
    }

    @Test
    fun e_readingAloud() = readAloud("Adventures in Wonderland", "epub")

    private fun readAloud(title: String, name: String) {
        open(title)
        phone.tap("Read aloud")
        val works = phone.device.wait(Until.hasObject(By.desc("Pause")), 20_000)
        Thread.sleep(2500)
        phone.picture("read-aloud-$name")
        phone.note("NOTE read aloud $name plays: $works, on screen: ${phone.words()}")
        if (!works) return
        phone.tapIcon("Voice and sleep timer")
        phone.see("Sleep timer")
        Thread.sleep(1000)
        phone.picture("read-aloud-settings")
        close()
        phone.device.pressHome()
        Thread.sleep(3000)
        val service = phone.shell("dumpsys activity services ${Phone.APP}")
        check("SpeechService" in service) { "It stopped in the background" }
        phone.device.openNotification()
        Thread.sleep(1500)
        phone.picture("read-aloud-notification")
        phone.device.pressBack()
        phone.openApp()
    }

    @Test
    fun f_theSliderAndProgress() {
        openAlice()
        val slider = phone.see(By.desc("Place in the book")).visibleBounds
        phone.device.click(slider.left + slider.width() * 7 / 10, slider.centerY())
        phone.see(By.textStartsWith("Back to"))
        phone.picture("reader-slider")
        phone.tapIcon("Dismiss")
        phone.tapIcon("Back")
        phone.see(By.textContains("% read"))
        phone.picture("shelf-continue")
    }

    @Test
    fun g_pdfPages() {
        open("manual")
        phone.picture("pdf-first-open")
        phone.tap("Contents")
        phone.tap("Middle part")
        phone.see(By.textStartsWith("Page 16 of 30"))
        phone.tap("Go to page")
        phone.type("4")
        phone.picture("pdf-go-to-page")
        phone.tap("Go")
        phone.see(By.textStartsWith("Page 4 of 30"))
        phone.tap("Display")
        phone.tap("Sepia")
        phone.tap("Page")
        phone.picture("pdf-display")
        close()
        phone.hideControls()
        Thread.sleep(800)
        phone.picture("pdf-sepia")
    }

    @Test
    fun h_pdfHighlightsAndSearch() {
        open("manual")
        phone.hideControls()
        Thread.sleep(500)
        phone.device.swipe(500, WORD, 500, WORD, 200)
        phone.see("Highlight")
        phone.picture("pdf-selection")
        phone.tap("Highlight")
        Thread.sleep(800)
        phone.picture("pdf-highlight")
        phone.showControls()
        phone.tap("Contents")
        phone.tap("Notes")
        phone.see(By.desc("Note"))
        phone.picture("pdf-notes")
        close()
        phone.showControls()
        phone.tapIcon("Search this book")
        phone.type("rabbit")
        phone.device.pressEnter()
        phone.see(By.textContains("results"))
        Thread.sleep(2500)
        phone.picture("pdf-search-results")
        phone.tap(By.textContains("abbit").clazz("android.widget.TextView"))
        phone.see(By.textStartsWith("1 of "))
        Thread.sleep(1200)
        phone.picture("pdf-search-hit")
        phone.tapIcon("Close search")
    }

    @Test
    fun i_pdfTurnsPages() {
        open("manual")
        phone.tap("Display")
        phone.tap("Page")
        phone.tap("Turn pages")
        phone.tap("Whole page")
        close()
        val before = phone.see(By.text(java.util.regex.Pattern.compile("Page \\d+ of 30.*"))).text
        phone.hideControls()
        phone.swipePage()
        phone.device.click(1040, 1200)
        Thread.sleep(800)
        phone.picture("pdf-pages")
        phone.showControls()
        assertNotEquals(before, phone.see(By.text(java.util.regex.Pattern.compile("Page \\d+ of 30.*"))).text)
        phone.tap("Display")
        phone.tap("Page")
        phone.tap("Scroll down")
        phone.tap("Full width")
        close()
    }

    @Test
    fun j_pdfReadingAloud() = readAloud("manual", "pdf")

    private companion object {
        const val WORD = 1000
    }
}
