package app.shelflink.devicetests

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.Configurator
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import java.io.File
import java.util.regex.Pattern

/** The phone, with the app on it. Every wait fails with a screenshot if nothing appears. */
class Phone {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    val device: UiDevice = UiDevice.getInstance(instrumentation)
    private val pictures = checkNotNull(instrumentation.targetContext.getExternalFilesDir(null))

    init {
        // The default is to wait for the screen to stop moving, which spoils every timing.
        Configurator.getInstance().waitForIdleTimeout = 0
    }

    fun forgetEverything() {
        device.executeShellCommand("pm clear $APP")
        // Android goes on clearing for a moment, and closes the app if it's opened during that.
        Thread.sleep(3000)
    }

    fun openApp() {
        val context = instrumentation.targetContext
        val intent = checkNotNull(context.packageManager.getLaunchIntentForPackage(APP)) { "$APP isn't installed" }
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NEW_TASK))
        repeat(15) { attempt ->
            if (attempt == 5 || attempt == 10) context.startActivity(intent)
            if (device.wait(Until.hasObject(By.pkg(APP)), 2_000)) return
            // On a busy computer, Android can say this about its own home screen, on top of the app.
            device.findObject(By.textContains("isn't responding"))?.let {
                note("NOTE Android's message: ${it.text}")
                device.findObject(By.text("Wait"))?.click()
            }
        }
        picture("failed-open")
        throw AssertionError("The app didn't open")
    }

    /** Taps the dialog's button, again if the keyboard moved it away from the first tap. */
    fun confirm(button: String) {
        repeat(3) {
            tap(button)
            if (device.wait(Until.gone(By.text(button)), 12_000)) return
        }
        picture("failed-confirm")
        throw AssertionError("The dialog stays open. On screen: ${words()}")
    }

    /** Goes back without waiting for anything. UiDevice.pressBack can take a second longer than the app. */
    fun goBack() {
        val now = SystemClock.uptimeMillis()
        for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
            val key = KeyEvent(
                now, now, action, KeyEvent.KEYCODE_BACK, 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0,
                KeyEvent.FLAG_FROM_SYSTEM, InputDevice.SOURCE_KEYBOARD,
            )
            check(instrumentation.uiAutomation.injectInputEvent(key, true)) { "Android refused the back key" }
        }
    }

    fun closeApp() {
        device.pressHome()
        device.executeShellCommand("am force-stop $APP")
    }

    fun see(text: String, seconds: Int = 20): UiObject2 = see(By.text(text), seconds)

    fun seeContaining(text: String, seconds: Int = 20): UiObject2 = see(By.textContains(text), seconds)

    fun see(selector: BySelector, seconds: Int = 20): UiObject2 {
        val end = System.currentTimeMillis() + seconds * 1000
        while (System.currentTimeMillis() < end) {
            device.findObject(selector)?.let { return it }
            Thread.sleep(25)
        }
        picture("failed-" + selector.toString().filter { it.isLetterOrDigit() }.take(50))
        throw AssertionError("Not on screen after $seconds s: $selector. On screen: ${words()}")
    }

    fun sees(text: String) = device.hasObject(By.text(text))

    fun waitUntilGone(text: String, seconds: Int = 20) {
        check(device.wait(Until.gone(By.text(text)), seconds * 1000L)) { "Still on screen: $text" }
    }

    fun tap(text: String) = tap(By.text(text))

    /** Taps a button that has a picture and no text. */
    fun tapIcon(description: String) = tap(By.desc(description))

    /** Taps one of the tabs at the bottom, and not something else with the same name. */
    fun tapTab(text: String) {
        see(text)
        device.findObjects(By.text(text)).maxBy { it.visibleCenter.y }.click()
    }

    fun tap(selector: BySelector) {
        repeat(5) {
            try {
                return see(selector).click()
            } catch (e: StaleObjectException) {
                // The screen was redrawn between finding it and tapping it.
                Thread.sleep(100)
            }
        }
        throw AssertionError("Kept moving: $selector")
    }

    fun type(text: String) {
        see(By.clazz("android.widget.EditText"))
        typeInto(0, text)
    }

    fun typeInto(field: Int, text: String) {
        see(By.clazz("android.widget.EditText"))
        repeat(5) {
            try {
                val target = device.findObjects(By.clazz("android.widget.EditText"))[field]
                // Setting the text alone doesn't give the field the keyboard, and Enter needs it.
                target.click()
                Thread.sleep(300)
                device.findObjects(By.clazz("android.widget.EditText"))[field].text = text
                // Until the keyboard is up, the buttons next to the field can still move.
                Thread.sleep(1500)
                return
            } catch (e: StaleObjectException) {
                // The keyboard moved the screen.
                Thread.sleep(200)
            }
        }
        throw AssertionError("Can't type $text")
    }

    /** Taps something on a web page. */
    fun tapOnPage(text: String) {
        repeat(100) { attempt ->
            // The emulator's web view sometimes forgets to tell what's on the page.
            if (attempt == 50) device.findObject(By.desc("Reload"))?.click()
            (device.findObject(By.text(text)) ?: device.findObject(By.desc(text)))?.let { return it.click() }
            Thread.sleep(250)
        }
        picture("failed-page-" + text.filter { it.isLetterOrDigit() })
        throw AssertionError("Not on the page: $text. On screen: ${words()}")
    }

    /** Taps a link on a real web page, wherever it is on the page. */
    fun tapLink(text: String) {
        val middle = device.displayHeight / 2
        repeat(30) {
            val link = device.findObject(By.textContains(text)) ?: device.findObject(By.descContains(text))
            val y = link?.let { runCatching { it.visibleCenter.y }.getOrNull() }
            if (link != null && y != null && y in device.displayHeight / 8..device.displayHeight * 7 / 8) return link.click()
            device.swipe(540, middle + 500, 540, middle - 400, 20)
            Thread.sleep(500)
        }
        picture("failed-link-" + text.filter { it.isLetterOrDigit() })
        throw AssertionError("Not on the page: $text")
    }

    /** Taps the middle of a book's page, which shows or hides the controls. */
    fun tapPage() = device.click(device.displayWidth / 2, device.displayHeight / 2)

    fun showControls() {
        repeat(4) {
            if (device.wait(Until.hasObject(By.text("Display")), 1500)) return
            tapPage()
        }
        see("Display")
    }

    fun hideControls() {
        repeat(4) {
            if (device.wait(Until.gone(By.text("Display")), 1500)) return
            tapPage()
        }
        waitUntilGone("Display")
    }

    fun swipePage() {
        val y = device.displayHeight / 2
        device.swipe(device.displayWidth * 9 / 10, y, device.displayWidth / 10, y, 12)
        Thread.sleep(700)
    }

    fun scrollDown() {
        val x = device.displayWidth / 2
        device.swipe(x, device.displayHeight * 88 / 100, x, device.displayHeight * 60 / 100, 25)
        Thread.sleep(400)
    }

    /** Finds something further down in a list. */
    fun scrollTo(text: String) {
        see(By.pkg(APP))
        repeat(12) {
            if (device.hasObject(By.textContains(text))) return
            scrollDown()
        }
        seeContaining(text)
    }

    fun shell(command: String): String = device.executeShellCommand(command)

    /** Words to compare later, also after the app has been updated. */
    fun remember(name: String, value: String) = File(pictures, "remember-$name.txt").writeText(value)

    fun recall(name: String): String = File(pictures, "remember-$name.txt").readText()

    fun has(pattern: String) = device.hasObject(By.text(Pattern.compile(pattern, Pattern.DOTALL)))

    fun words(): String = runCatching {
        device.findObjects(By.pkg(APP).text(Pattern.compile(".+", Pattern.DOTALL))).map { it.text.take(60) }.toString()
    }.getOrElse { "?" }

    /** Saves what's on the screen, for a person to look at. */
    fun picture(name: String) {
        Thread.sleep(400)
        device.takeScreenshot(File(pictures, "$name.png"))
    }

    /** How many of the test library's pink covers can be seen in a list. */
    fun coversVisible(): Int {
        val screen = instrumentation.uiAutomation.takeScreenshot() ?: return 0
        val picture = screen.copy(Bitmap.Config.ARGB_8888, false)
        val x = picture.width / 9
        var covers = 0
        var length = 0
        for (y in 0 until picture.height step 4) {
            val color = picture.getPixel(x, y)
            val pink = Color.red(color) > 170 && Color.green(color) < 100 && Color.blue(color) in 80..190
            length = if (pink) length + 1 else 0
            if (length == 15) covers++
        }
        screen.recycle()
        picture.recycle()
        return covers
    }

    /**
     * Whether the rows of a library's page can be seen: books, which have a cover in front of their
     * title, or folders, which don't. It looks at the picture, because what Android tells about the
     * screen can be half a second late.
     */
    fun rowsVisible(books: Boolean): Boolean {
        val screen = instrumentation.uiAutomation.takeScreenshot() ?: return false
        val picture = screen.copy(Bitmap.Config.ARGB_8888, false)
        fun textIn(columns: IntRange): Boolean {
            var dark = 0
            for (y in 520 until 2150 step 3) for (x in columns step 3) {
                val color = picture.getPixel(x, y)
                if (Color.red(color) < 110 && Color.green(color) < 110 && Color.blue(color) < 110) dark++
            }
            return dark > 20
        }
        // Only a folder's text runs through the space between a cover and its title.
        val folders = textIn(184..214)
        val result = if (books) !folders && textIn(225..480) else folders
        screen.recycle()
        picture.recycle()
        return result
    }

    fun note(line: String) {
        Log.i("ShelfLinkTest", line)
        File(pictures, "notes.txt").appendText(line + "\n")
    }

    companion object {
        const val APP = "app.shelflink.reader.test"

        /** The computer that runs the emulator, as seen from inside it. */
        const val SERVER = "http://10.0.2.2:8099"

        /** The same computer without any catalog. */
        const val SITE = "http://10.0.2.2:8098"
    }
}
