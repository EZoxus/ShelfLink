package app.shelflink.reader

import org.junit.Assert.assertEquals
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** Compares every translation with the English words. */
class TranslationsTest {

    private val placeholder = Regex("%\\d+\\$[a-z]|%%")

    /** The placeholders of each text, by its name. */
    private fun read(file: File): Map<String, List<Set<String>>> {
        val root = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).documentElement
        val texts = mutableMapOf<String, List<Set<String>>>()
        for (index in 0 until root.childNodes.length) {
            val element = root.childNodes.item(index) as? Element ?: continue
            if (element.getAttribute("translatable") == "false") continue
            val items = element.getElementsByTagName("item")
            val words = if (items.length == 0) listOf(element.textContent) else List(items.length) { items.item(it).textContent }
            texts[element.getAttribute("name")] = words.map { text -> placeholder.findAll(text).map { it.value }.toSet() }
        }
        return texts
    }

    @Test
    fun `translations are complete`() {
        val resources = File("src/main/res")
        val english = read(File(resources, "values/strings.xml"))
        val translations = resources.listFiles().orEmpty().filter { it.name.startsWith("values-") }.map { File(it, "strings.xml") }.filter { it.exists() }
        assertEquals(1, translations.size)
        for (file in translations) assertEquals(english, read(file))
    }
}
