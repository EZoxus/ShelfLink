package app.shelflink.devicetests

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import org.junit.After
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import java.util.regex.Pattern

/** The wooden shelf, series, automatic backups and the app in Turkish. Needs the books of the earlier tests. */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class ShelfTest {

    private val phone = Phone()

    @After
    fun usualPhone() {
        phone.shell("cmd uimode night no")
        phone.shell("settings put system font_scale 1.0")
    }

    private fun restart(tab: String = "Libraries") {
        phone.closeApp()
        phone.openApp()
        phone.see(tab)
        Thread.sleep(1500)
    }

    private fun choose(vararg names: String) {
        phone.tapIcon("Layout and sorting")
        phone.see("Sort by")
        Thread.sleep(800)
        names.forEach { phone.tap(it) }
        phone.device.pressBack()
        Thread.sleep(1000)
    }

    @Test
    fun a_seriesFromTheFiles() {
        restart()
        phone.tap("Libraries")
        phone.tap(By.text("Corner Bookshop"))
        for (number in listOf(2, 1, 3)) {
            phone.tapOnPage("Voyage $number (EPUB)")
            phone.see("On your shelf")
            phone.tapIcon("Dismiss")
            Thread.sleep(500)
        }
        restart()
        phone.see("The Voyages")
        phone.see("3 books")
        phone.picture("series-stack")
        phone.tap("The Voyages")
        // The files have names with hyphens as their titles.
        phone.see("The First Voyage")
        phone.seeContaining("Book 1")
        Thread.sleep(700)
        phone.picture("series-open")
        phone.see("The First Voyage").longClick()
        phone.see("Edit details")
        Thread.sleep(700)
        phone.picture("series-book-sheet")
        phone.tap("Edit details")
        phone.see("Save")
        Thread.sleep(700)
        phone.picture("series-edit")
        phone.typeInto(2, "Other Voyages")
        phone.tap("Save")
        Thread.sleep(700)
        phone.device.pressBack()
        phone.device.pressBack()
        restart()
        phone.see("2 books")
        phone.see("The First Voyage")
    }

    @Test
    fun b_woodInEveryLayout() {
        restart()
        phone.picture("wood-natural-grid")
        phone.scrollDown()
        phone.picture("wood-natural-scrolled")
        restart()
        choose("Large covers")
        phone.picture("wood-natural-covers")
        choose("List")
        phone.picture("wood-natural-list")
        choose("Black wood")
        phone.picture("wood-black-list")
        choose("Grid")
        phone.picture("wood-black-grid")
        // The choice stays, and the app around the shelf keeps its own colours.
        restart()
        phone.picture("wood-black-again")
        phone.tap("Libraries")
        Thread.sleep(700)
        phone.picture("wood-black-libraries")
        phone.tap("Shelf")
        choose("Plain")
        phone.picture("wood-plain")
        choose("Automatic")
        phone.tap("Favourites")
        Thread.sleep(700)
        phone.picture("wood-filter")
    }

    @Test
    fun c_woodFollowsTheDark() {
        phone.shell("cmd uimode night yes")
        restart()
        phone.picture("wood-automatic-dark")
        phone.shell("settings put system font_scale 1.5")
        restart()
        phone.picture("wood-automatic-dark-large")
        try {
            phone.shell("settings put system font_scale 1.0")
            phone.device.setOrientationLeft()
            restart()
            Thread.sleep(1500)
            phone.picture("wood-sideways")
        } finally {
            phone.device.setOrientationNatural()
            phone.device.unfreezeRotation()
        }
    }

    /** The clock has to be dark on light wood, also when the phone itself is dark. */
    @Test
    fun d_naturalWoodOnADarkPhone() {
        phone.shell("cmd uimode night yes")
        restart()
        choose("Natural wood")
        phone.picture("wood-natural-dark-phone")
        choose("Automatic")
    }

    @Test
    fun e_automaticBackup() {
        phone.shell("mkdir -p /sdcard/Documents/Backups")
        restart()
        phone.tapIcon("Settings")
        phone.scrollTo("Automatic backup")
        phone.picture("settings-data")
        phone.tap("Automatic backup")
        Thread.sleep(2500)
        phone.picture("backup-folder-picker")
        fun picker(words: String) = By.pkg(Pattern.compile(".*documentsui")).text(Pattern.compile(words))
        if (!phone.device.hasObject(picker("Backups"))) phone.tap(picker("Documents"))
        phone.tap(picker("Backups"))
        Thread.sleep(1000)
        phone.tap(picker("(?i)use this folder"))
        phone.tap(picker("(?i)allow"))
        phone.seeContaining("Last saved", 40)
        phone.picture("backup-saved")
        val files = phone.shell("ls /sdcard/Documents/Backups")
        check(Regex("ShelfLink-[0-9-]+\\.zip").containsMatchIn(files)) { "No backup in the folder: $files" }

        phone.tap("Automatic backup")
        phone.see("Every day")
        phone.picture("backup-dialog")
        repeat(2) { round ->
            if (round > 0) phone.tap("Automatic backup")
            phone.tap("Back up now")
            Thread.sleep(6000)
        }
        val kept = phone.shell("ls /sdcard/Documents/Backups").lines().count { ".zip" in it }
        check(kept == 2) { "$kept backups were kept" }

        // Without the folder, it says so.
        phone.shell("rm -r /sdcard/Documents/Backups")
        phone.tap("Automatic backup")
        phone.tap("Back up now")
        phone.seeContaining("didn’t work")
        phone.picture("backup-folder-gone")
        phone.tap("Automatic backup")
        phone.tap("Turn off")
        phone.seeContaining("Choose a folder")
    }

    @Test
    fun f_turkish() {
        restart()
        phone.tapIcon("Settings")
        phone.tap("Türkçe")
        phone.see("Ayarlar")
        Thread.sleep(700)
        phone.picture("turkish-settings")
        restart("Kütüphaneler")
        phone.picture("turkish-shelf")
        phone.tapIcon("Görünüm ve sıralama")
        phone.see("Sıralama")
        Thread.sleep(700)
        phone.picture("turkish-shelf-options")
        phone.device.pressBack()
        phone.tap("Kütüphaneler")
        Thread.sleep(700)
        phone.picture("turkish-libraries")
        phone.tapTab("Okuma")
        Thread.sleep(700)
        phone.picture("turkish-stats")
        phone.tap("Raf")
        phone.see(By.textContains("Adventures in Wonderland")).longClick()
        phone.see("Koleksiyonlar")
        Thread.sleep(700)
        phone.picture("turkish-book-sheet")
        phone.device.pressBack()
        Thread.sleep(700)
        phone.tap(By.textContains("Adventures in Wonderland"))
        repeat(4) { if (!phone.sees("Görünüm")) { phone.tapPage(); Thread.sleep(1500) } }
        phone.picture("turkish-reader")
        phone.tap("Görünüm")
        Thread.sleep(700)
        phone.picture("turkish-display")
        phone.tap("Metin")
        Thread.sleep(500)
        phone.picture("turkish-display-text")
        phone.tap("Sayfa")
        Thread.sleep(500)
        phone.picture("turkish-display-page")
        restart("Kütüphaneler")
        phone.tapIcon("Ayarlar")
        phone.tap("English")
        phone.see("Settings")
    }

    @Test
    fun g_wordsWithoutAConnection() {
        phone.shell("cmd connectivity airplane-mode enable")
        try {
            restart()
            phone.tap(By.textContains("Adventures in Wonderland"))
            phone.showControls()
            phone.hideControls()
            Thread.sleep(1000)
            phone.device.swipe(540, 1000, 540, 1000, 220)
            phone.tap("Look up")
            phone.seeContaining("dictionary needs the internet")
            Thread.sleep(700)
            phone.picture("look-up-offline")
        } finally {
            phone.shell("cmd connectivity airplane-mode disable")
        }
    }
}
