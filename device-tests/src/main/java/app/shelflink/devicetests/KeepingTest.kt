package app.shelflink.devicetests

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import java.util.regex.Pattern

/** Looks after the books of the earlier tests: details, backups, files from the phone, and removing. */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class KeepingTest {

    private val phone = Phone()

    private fun restart() {
        phone.closeApp()
        phone.openApp()
        phone.see("Libraries")
        Thread.sleep(1200)
    }

    private fun options(title: String) {
        phone.see(By.textContains(title)).longClick()
        phone.see("Edit details")
    }

    /** Something in Android's own file picker. */
    private fun picker(words: String) = By.pkg(Pattern.compile(".*documentsui")).text(Pattern.compile(words))

    @Test
    fun a_editingDetails() {
        phone.shell("cmd uimode night no")
        phone.shell("settings put system font_scale 1.0")
        restart()
        options("manual")
        phone.tap("Edit details")
        phone.see("Save")
        phone.typeInto(0, "The Handbook")
        phone.typeInto(1, "Ann Author")
        phone.picture("edit-details")
        phone.tap("Save")
        phone.seeContaining("Ann Author")
        phone.device.pressBack()
        restart()
        phone.seeContaining("The Handbook")
        phone.picture("shelf-edited")
    }

    @Test
    fun b_sideways() {
        restart()
        try {
            phone.device.setOrientationLeft()
            Thread.sleep(2500)
            phone.picture("landscape-shelf")
            phone.tap(By.textContains("Adventures in Wonderland"))
            phone.see(By.text("Display"))
            Thread.sleep(2500)
            phone.picture("landscape-reader-controls")
            phone.hideControls()
            phone.swipePage()
            phone.picture("landscape-reader")
            phone.showControls()
            phone.tap("Display")
            Thread.sleep(1200)
            phone.picture("landscape-display")
        } finally {
            phone.device.setOrientationNatural()
            phone.device.unfreezeRotation()
        }
    }

    @Test
    fun c_moreLibraries() {
        restart()
        phone.tap("Libraries")
        phone.tap("More free libraries")
        Thread.sleep(1200)
        phone.picture("libraries-more")
    }

    @Test
    fun d_backupAndRestore() {
        restart()
        phone.tapIcon("Settings")
        phone.scrollTo("Save a backup")
        phone.tap("Save a backup")
        phone.tap(picker("(?i)save"))
        phone.see("Restore a backup")
        Thread.sleep(5000)

        phone.forgetEverything()
        phone.openApp()
        phone.see("Your shelf is empty")
        phone.tapIcon("Settings")
        phone.scrollTo("Restore a backup")
        phone.tap("Restore a backup")
        Thread.sleep(2000)
        phone.picture("restore-picker")
        phone.tap(picker("ShelfLink.*"))
        phone.see("Restore a backup")
        Thread.sleep(5000)
        phone.device.pressBack()

        phone.seeContaining("The Handbook")
        phone.seeContaining("% read")
        phone.picture("restored-shelf")
        phone.tap("Libraries")
        phone.see("Corner Bookshop")
        restart()
        options("The Handbook")
        phone.see("Holiday")
        phone.see("Remove from favourites")
        phone.device.pressBack()
        phone.tap(By.textContains("Adventures in Wonderland"))
        phone.showControls()
        phone.tap("Contents")
        phone.tap("Notes")
        phone.see("Remember this")
        phone.tap("Bookmarks")
        phone.see(By.desc("Remove bookmark"))
        phone.picture("restored-bookmarks")
    }

    @Test
    fun e_removing() {
        restart()
        options("The Handbook")
        phone.tap("Remove book")
        phone.seeContaining("This deletes")
        phone.picture("remove-book")
        phone.tap("Remove")
        phone.waitUntilGone("The Handbook")
        restart()
        check(!phone.has(".*The Handbook.*")) { "The book came back" }
    }

    @Test
    fun f_addingFromThePhone() {
        restart()
        phone.tapIcon("Add books")
        Thread.sleep(2500)
        phone.picture("add-from-phone")
        phone.tap(picker("phone-book.*"))
        phone.seeContaining("Phone Book")
        Thread.sleep(1500)
        phone.picture("added-from-phone")
    }
}
