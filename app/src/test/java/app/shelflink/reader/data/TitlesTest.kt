package app.shelflink.reader.data

import org.junit.Assert.assertEquals
import org.junit.Test

class TitlesTest {

    private fun check(expected: String, name: String) = assertEquals(expected, cleanTitle(name))

    @Test
    fun `file names become titles`() {
        check("The Great Gatsby", "The-Great-Gatsby")
        check("The Great Gatsby", "the-great-gatsby.epub")
        check("The Lord of the Rings", "the_lord_of_the_rings")
        check("Pride and Prejudice", "Pride%20and%20Prejudice (1).pdf")
        check("İnce Memed ve Çocuk", "ince_memed_ve_çocuk")
        check("1984 George Orwell", "1984_George_Orwell")
    }

    @Test
    fun `real titles stay as they are`() {
        for (title in listOf(
            "Catch-22", "Moby-Dick", "manual", "Masumiyet Müzesi", "Alice's Adventures in Wonderland",
            "Half-Blood and Half-Light: A Two-Part Story", "2024-05-01", "978-0-14-143951-8", "S.T.A.L.K.E.R.",
        )) check(title, title)
        check("Two spaces", " Two  spaces ")
    }
}
