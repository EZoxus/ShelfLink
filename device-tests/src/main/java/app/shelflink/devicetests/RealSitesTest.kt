package app.shelflink.devicetests

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters

/** Opens real websites. They change and can be down, so this never fails a build. The pictures are for a person. */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class RealSitesTest {

    private val phone = Phone()

    private fun add(address: String, name: String) {
        phone.forgetEverything()
        phone.openApp()
        phone.tap("Libraries")
        phone.tap("Add library")
        phone.type(address)
        phone.confirm("Add")
        phone.see(By.desc("Close website"), 40)
        Thread.sleep(9000)
        phone.picture("real-$name")
    }

    private fun caught(name: String) {
        try {
            phone.see("Read", 60)
            phone.picture("real-$name-caught")
            phone.tap("Read")
            phone.showControls()
            Thread.sleep(4000)
            phone.picture("real-$name-open")
        } finally {
            phone.picture("real-$name-end")
        }
    }

    @Test
    fun a_standardEbooks() = add("standardebooks.org", "standard")

    @Test
    fun b_standardEbooksDownload() {
        add("standardebooks.org/ebooks/lewis-carroll/alices-adventures-in-wonderland/john-tenniel", "standard-book")
        phone.tapLink("Compatible epub")
        caught("standard-book")
    }

    /** Looks a word up in the real dictionary, and has it translated. Needs the book of the test before. */
    @Test
    fun e_dictionaryAndTranslation() {
        phone.forgetEverything()
        phone.openApp()
        phone.tap("Libraries")
        phone.tap("Add library")
        phone.type("${Phone.SITE}/site")
        phone.confirm("Add")
        phone.tapOnPage("Download Alice (EPUB)")
        phone.see("On your shelf")
        phone.tap("Read")
        phone.showControls()
        phone.hideControls()
        Thread.sleep(1500)
        phone.device.swipe(540, 1000, 540, 1000, 220)
        phone.see("Look up")
        phone.picture("look-up-menu")
        phone.tap("Look up")
        phone.see(By.textContains("Wiktionary"), 30)
        Thread.sleep(700)
        phone.picture("look-up-found")
        phone.scrollDown()
        phone.tap("Türkçe")
        phone.see(By.textContains("through MyMemory"), 30)
        Thread.sleep(700)
        phone.picture("look-up-translated")
    }

    @Test
    fun c_globalGrey() = add("globalgreyebooks.com", "globalgrey")

    @Test
    fun d_planetEbook() {
        add("planetebook.com/the-great-gatsby", "planet")
        phone.tapLink("ePUB")
        caught("planet")
    }
}
