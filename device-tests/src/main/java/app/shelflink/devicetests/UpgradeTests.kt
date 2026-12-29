package app.shelflink.devicetests

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** Runs in the version that people have now. */
@RunWith(AndroidJUnit4::class)
class BeforeUpgradeTest {

    private val phone = Phone()

    @Test
    fun useTheOldVersion() {
        phone.forgetEverything()
        phone.openApp()
        phone.tap("Libraries")
        phone.tap("Add library")
        phone.type("${Phone.SERVER}/opds")
        phone.confirm("Add")
        phone.tap("Test Library")
        phone.tap("Popular books")
        phone.tap(By.textContains("Author 1"))
        phone.tap("Download EPUB")
        phone.tap("Read now")
        phone.see("Bookmarks")
        Thread.sleep(2000)
        phone.tap("Contents")
        phone.tap(By.textStartsWith("IV. "))
        Thread.sleep(2500)
        repeat(3) { phone.swipePage() }
        if (!phone.sees("Bookmarks")) phone.tapPage()
        phone.tap("Bookmarks")
        phone.tap("Add bookmark")
        phone.see("Delete")
        phone.device.pressBack()
        phone.tap("Text")
        phone.tap(By.desc("Larger text"))
        phone.tap("Sepia")
        phone.device.pressBack()
        Thread.sleep(1500)
        phone.picture("upgrade-1-old-reader")
        phone.closeApp()
        phone.openApp()
        phone.see(By.textContains("Alice"))
        val progress = phone.see(By.textContains("% read")).text
        check(progress.substringBefore('%').toInt() > 10) { "Not far enough into the book: $progress" }
        phone.remember("progress", progress)
        phone.picture("upgrade-2-old-shelf")
        phone.closeApp()
    }
}

/** Runs after the new version was installed over the old one. */
@RunWith(AndroidJUnit4::class)
class AfterUpgradeTest {

    private val phone = Phone()

    @Test
    fun everythingIsStillThere() {
        phone.openApp()
        phone.see(By.textContains("Alice"))
        assertEquals(phone.recall("progress"), phone.see(By.textContains("% read")).text)
        phone.picture("upgrade-3-new-shelf")
        phone.tap("Libraries")
        phone.see("Test Library")
        phone.see("Project Gutenberg")
        phone.picture("upgrade-4-new-libraries")
        phone.tap("Shelf")
        phone.tap(By.textContains("Alice"))
        phone.showControls()
        phone.picture("upgrade-5-new-reader")
        phone.tap("Contents")
        phone.tap("Bookmarks")
        phone.see(By.desc("Remove bookmark"))
        phone.picture("upgrade-6-bookmark")
        phone.device.pressBack()
        phone.showControls()
        phone.tap("Display")
        phone.tap("Text")
        phone.see("110%")
        phone.device.pressBack()
        phone.closeApp()
    }
}
