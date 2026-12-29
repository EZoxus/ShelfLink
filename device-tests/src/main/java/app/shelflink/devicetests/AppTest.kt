package app.shelflink.devicetests

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import org.junit.After
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters

/** The shelf, libraries and settings, after BrowserTest and ReaderTest. */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class AppTest {

    private val phone = Phone()

    @After
    fun usualPhone() {
        phone.shell("cmd uimode night no")
        phone.shell("settings put system font_scale 1.0")
        phone.shell("cmd connectivity airplane-mode disable")
    }

    private fun restart() {
        phone.closeApp()
        phone.openApp()
        phone.see("Libraries")
        Thread.sleep(1200)
    }

    private fun options(title: String) {
        phone.see(By.textContains(title)).longClick()
        phone.see("Collections")
    }

    @Test
    fun a_bookOptionsAndCollections() {
        restart()
        options("manual")
        phone.picture("book-sheet")
        phone.tap("Add to favourites")
        Thread.sleep(500)
        if (!phone.sees("Collections")) options("manual")
        phone.tap("Collections")
        phone.tap("New collection")
        phone.type("Holiday")
        phone.tap("Create")
        Thread.sleep(700)
        Thread.sleep(3000)
        phone.picture("book-sheet-after-typing")
        if (phone.sees("Done")) phone.tap("Done")
        phone.tap("Collections")
        phone.see("New collection")
        Thread.sleep(1000)
        phone.picture("collections-dialog")
        phone.tap("Done")
        phone.device.pressBack()
        Thread.sleep(600)
        phone.tap("Favourites")
        phone.see(By.textContains("manual"))
        val row = phone.see("Favourites").visibleCenter.y
        phone.device.swipe(900, row, 200, row, 15)
        phone.tap("Holiday")
        phone.see(By.textContains("manual"))
        phone.picture("shelf-collection")
    }

    @Test
    fun b_layoutsAndSorting() {
        restart()
        phone.tapIcon("Layout and sorting")
        phone.see("Sort by")
        Thread.sleep(1000)
        phone.picture("shelf-options")
        phone.tap("List")
        phone.tap("Title")
        phone.device.pressBack()
        restart()
        phone.picture("shelf-list")
        phone.tapIcon("Layout and sorting")
        phone.tap("Large covers")
        phone.device.pressBack()
        Thread.sleep(600)
        phone.picture("shelf-covers")
        phone.tapIcon("Layout and sorting")
        phone.tap("Grid")
        phone.device.pressBack()
        phone.tapIcon("Search your shelf")
        phone.type("ali")
        phone.see(By.textContains("Alice"))
        Thread.sleep(500)
        phone.picture("shelf-search")
    }

    @Test
    fun c_statistics() {
        restart()
        phone.tapTab("Reading")
        phone.see("Your reading")
        phone.picture("stats")
    }

    @Test
    fun d_settingsAndAppThemes() {
        restart()
        phone.tapIcon("Settings")
        phone.see("App theme")
        phone.picture("settings")
        phone.tap("Black")
        phone.tap(By.desc("Plum"))
        Thread.sleep(500)
        phone.picture("settings-black-plum")
        phone.device.pressBack()
        restart()
        phone.picture("shelf-black-plum")
        phone.tapIcon("Settings")
        phone.tap("Same as phone")
        phone.tap(By.desc("Forest"))
    }

    @Test
    fun e_searchesAllLibraries() {
        restart()
        phone.tap("Libraries")
        phone.tap("Add library")
        phone.type("${Phone.SERVER}/opds")
        phone.confirm("Add")
        phone.see("Popular books")
        phone.picture("library-home")
        phone.tap("Popular books")
        phone.seeContaining("Author 1")
        Thread.sleep(2500)
        phone.picture("library-list")
        phone.tap(By.textContains("Author 1"))
        phone.see("Download EPUB")
        Thread.sleep(2000)
        phone.picture("library-book")
        restart()
        phone.tap("Libraries")
        phone.type("river")
        phone.device.pressEnter()
        Thread.sleep(6000)
        phone.picture("libraries-search-all")
        phone.scrollTo("The River")
        phone.picture("libraries-search-more")
    }

    @Test
    fun f_offline() {
        restart()
        phone.shell("cmd connectivity airplane-mode enable")
        Thread.sleep(2000)
        phone.tap("Libraries")
        phone.tap("Test Library")
        phone.see("Popular books")
        Thread.sleep(3000)
        phone.picture("library-offline-saved")
        phone.tap("Subject 3")
        phone.see("Can’t load this page")
        phone.picture("library-offline-missing")
    }

    @Test
    fun g_dark() {
        phone.shell("cmd uimode night yes")
        tour("dark")
    }

    @Test
    fun h_largeText() {
        phone.shell("settings put system font_scale 1.5")
        tour("large-text")
    }

    private fun tour(name: String) {
        restart()
        phone.picture("$name-shelf")
        phone.tap("Libraries")
        Thread.sleep(700)
        phone.picture("$name-libraries")
        phone.tap("Test Library")
        phone.tap("Popular books")
        phone.seeContaining("Author 1")
        Thread.sleep(2500)
        phone.picture("$name-list")
        phone.tap(By.textContains("Author 1"))
        phone.see("Download EPUB")
        Thread.sleep(1500)
        phone.picture("$name-book")
        restart()
        phone.tapTab("Reading")
        Thread.sleep(500)
        phone.picture("$name-stats")
        phone.tap("Shelf")
        phone.tapIcon("Settings")
        Thread.sleep(500)
        phone.picture("$name-settings")
        restart()
        phone.tap(By.textContains("Adventures in Wonderland"))
        phone.showControls()
        phone.picture("$name-reader")
        phone.tap("Display")
        Thread.sleep(500)
        phone.picture("$name-display")
        phone.tap("Text")
        phone.picture("$name-display-text")
    }
}
