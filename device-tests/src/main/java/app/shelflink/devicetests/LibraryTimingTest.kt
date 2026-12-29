package app.shelflink.devicetests

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import org.junit.Test
import org.junit.runner.RunWith

/** Times what a person waits for in a library. Works with any version of the app. */
@RunWith(AndroidJUnit4::class)
class LibraryTimingTest {

    private val phone = Phone()
    private val label = InstrumentationRegistry.getArguments().getString("label", "app")

    @Test
    fun timings() {
        phone.forgetEverything()
        phone.openApp()
        phone.tap("Libraries")
        phone.tap("Add library")
        phone.type("${Phone.SERVER}/opds")
        phone.confirm("Add")
        // Newer versions open a library as soon as it has been added.
        phone.see(By.text("Test Library"))
        Thread.sleep(1500)
        if (phone.sees("Popular books")) leaveLibrary()
        phone.closeApp()
        phone.openApp()
        phone.tap("Libraries")

        time("open library") { phone.tap("Test Library"); phone.see("Popular books") }
        phone.tap("Popular books")
        val start = System.nanoTime()
        time("open book list", start) { waitForRows(books = true) }
        time("covers on screen", start) { waitForCovers() }
        phone.picture("$label-list")
        // Let everything that is still loading finish, so it doesn't disturb the next steps.
        Thread.sleep(4000)

        phone.device.executeShellCommand("dumpsys gfxinfo ${Phone.APP} reset")
        repeat(6) { phone.device.swipe(540, 1800, 540, 700, 12); Thread.sleep(250) }
        time("covers after scrolling") { waitForCovers() }
        repeat(6) { phone.device.swipe(540, 700, 540, 1800, 12); Thread.sleep(250) }
        time("covers after scrolling back") { waitForCovers() }
        frames()

        time("back") { phone.goBack(); waitForRows(books = false) }
        phone.see("Subject 1")
        time("open book list again") { phone.tap("Popular books"); waitForRows(books = true) }
        time("covers again") { waitForCovers() }
        phone.device.pressBack()
        phone.see("Subject 1")
        phone.type("river")
        time("search") { phone.device.pressEnter(); phone.seeContaining("The River") }
        phone.device.pressBack()

        phone.see("Popular books")
        leaveLibrary()
        time("reopen library") { phone.tap("Test Library"); phone.see("Popular books") }
        phone.closeApp()
        phone.openApp()
        phone.tap("Libraries")
        time("open library after restart") { phone.tap("Test Library"); phone.see("Popular books") }
        time("covers after restart") { phone.tap("Popular books"); waitForCovers() }
    }

    private fun leaveLibrary() {
        repeat(3) {
            if (phone.sees("Add library")) return
            phone.device.pressBack()
            Thread.sleep(700)
        }
    }

    private fun waitForCovers() {
        val end = System.currentTimeMillis() + 60_000
        while (phone.coversVisible() < COVERS) {
            check(System.currentTimeMillis() < end) { "Only ${phone.coversVisible()} covers appeared" }
        }
    }

    private fun waitForRows(books: Boolean) {
        val end = System.currentTimeMillis() + 60_000
        while (!phone.rowsVisible(books)) check(System.currentTimeMillis() < end) { "The rows didn't appear" }
    }

    private fun frames() {
        val report = phone.device.executeShellCommand("dumpsys gfxinfo ${Phone.APP}")
        for (line in listOf("Janky frames:", "90th percentile:", "95th percentile:", "99th percentile:")) {
            val value = report.lineSequence().firstOrNull { line in it }?.substringAfter(line)?.trim()
            phone.note("TIMING $label | scrolling, ${line.trim(':')} | $value")
        }
    }

    private fun time(what: String, start: Long = System.nanoTime(), action: () -> Unit) {
        action()
        phone.note("TIMING $label | $what | ${(System.nanoTime() - start) / 1_000_000} ms")
    }

    private companion object {
        const val COVERS = 6
    }
}
