package app.shelflink.devicetests

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters

/** A website without a catalog: it opens in the app, and books from it go to the shelf. */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class BrowserTest {

    private val phone = Phone()

    private fun openSite() {
        phone.openApp()
        phone.tap("Libraries")
        phone.tap(By.text("Corner Bookshop"))
        phone.see("Corner Bookshop")
        Thread.sleep(1500)
    }

    private fun closeDownload() {
        phone.tapIcon("Dismiss")
        Thread.sleep(500)
    }

    @Test
    fun a_addingASiteWithoutACatalogOpensIt() {
        phone.forgetEverything()
        phone.openApp()
        phone.picture("shelf-empty")
        phone.tap("Libraries")
        Thread.sleep(500)
        phone.picture("libraries")
        phone.tap("Add library")
        phone.type("${Phone.SITE}/site")
        phone.picture("add-library")
        // A tap that misses the dialog keeps the address.
        phone.device.click(540, 150)
        Thread.sleep(500)
        phone.confirm("Add")
        phone.see(By.desc("Close website"), 30)
        Thread.sleep(2000)
        phone.picture("browser")
    }

    @Test
    fun b_epubGoesToTheShelf() {
        openSite()
        phone.tapOnPage("Download Alice (EPUB)")
        phone.see("On your shelf")
        phone.picture("browser-caught-epub")
        phone.tap("Read")
        phone.showControls()
        phone.picture("reader-first-open")
        phone.tapIcon("Back")
        phone.see(By.desc("Close website"))
        closeDownload()
    }

    @Test
    fun c_pdfGoesToTheShelf() {
        openSite()
        phone.tapOnPage("Download the manual (PDF)")
        phone.see("On your shelf")
        phone.tapIcon("Close website")
        phone.tap("Shelf")
        phone.see(By.textContains("manual"))
        phone.see(By.textContains("Alice"))
        phone.picture("shelf-two-books")
    }

    @Test
    fun d_fileMadeInThePageIsCaught() {
        openSite()
        phone.tapOnPage("Made in the page (EPUB)")
        check(waitForShelf()) { "Not caught: ${phone.words()}" }
        phone.picture("browser-caught-blob")
        closeDownload()
    }

    private fun waitForShelf(): Boolean {
        repeat(60) {
            if (phone.has("(On|Already on) your shelf")) return true
            Thread.sleep(250)
        }
        return false
    }

    @Test
    fun e_membersOnlyFileWorksAfterSigningIn() {
        openSite()
        phone.tapOnPage("Members' copy (EPUB)")
        phone.seeContaining("not a book")
        phone.picture("browser-needs-sign-in")
        closeDownload()
        phone.tapOnPage("Sign in")
        phone.tapOnPage("Back to the shop")
        phone.tapOnPage("Members' copy (EPUB)")
        phone.see("On your shelf")
        closeDownload()
    }

    @Test
    fun f_lockedBookOpensInTheSitesReader() {
        openSite()
        phone.tapOnPage("The Locked Novel")
        phone.tapOnPage("Download for Adobe Digital Editions")
        phone.see("This book is locked")
        phone.picture("browser-locked-with-reader")
        phone.tap("Open web reader")
        phone.seeContaining("own reader")
        phone.picture("browser-site-reader")
    }

    @Test
    fun g_lockedBookWithoutAReaderSaysSo() {
        openSite()
        phone.tapOnPage("The Sealed Novel")
        phone.tapOnPage("Download for Adobe Digital Editions")
        phone.see("This book is locked")
        phone.seeContaining("no web reader")
        phone.picture("browser-locked-no-reader")
        phone.tap("OK")
    }

    @Test
    fun h_newWindowsOpenInTheSamePlace() {
        openSite()
        phone.tapOnPage("Open in a new window")
        phone.seeContaining("Opened in the same place")
        phone.device.pressBack()
        phone.tapOnPage("Sign in")
    }

    @Test
    fun i_privateLibraryAsksForASignIn() {
        phone.openApp()
        phone.tap("Libraries")
        phone.tap("Add library")
        phone.type("${Phone.SERVER}/private/opds")
        phone.confirm("Add")
        phone.see("This library needs a sign-in")
        phone.typeInto(0, "reader")
        phone.typeInto(1, "wrong")
        phone.picture("library-sign-in")
        signIn()
        phone.seeContaining("accept that name")
        phone.typeInto(0, "reader")
        phone.typeInto(1, "books")
        signIn()
        phone.seeContaining("Author 1")
        phone.picture("library-signed-in")
        // The sign-in is still there after the app was closed.
        phone.closeApp()
        phone.openApp()
        phone.tap("Libraries")
        phone.tap(By.text("10.0.2.2:8099"))
        phone.seeContaining("Author 1")
    }

    @Test
    fun j_downloadIsCaughtAfterAHumanCheck() {
        openSite()
        phone.tapOnPage("After a check (EPUB)")
        phone.tapOnPage("I am human")
        phone.see("On your shelf")
        phone.picture("browser-after-check")
        closeDownload()
    }

    private fun signIn() = phone.tap(By.text("Sign in"))
}
