package app.shelflink.reader.books

import app.shelflink.reader.data.BookFormat
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class FileInspectorTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val epub = FileKind.Readable(BookFormat.EPUB)
    private val pdf = FileKind.Readable(BookFormat.PDF)

    @Test
    fun `recognises an epub`() =
        assertEquals(epub, FileInspector.inspect(zip("META-INF/container.xml")))

    @Test
    fun `protected fonts do not make an epub locked`() =
        assertEquals(
            epub,
            FileInspector.inspect(zip("META-INF/container.xml", "META-INF/encryption.xml")),
        )

    @Test
    fun `an epub with an Adobe licence is locked`() =
        assertEquals(
            FileKind.Locked,
            FileInspector.inspect(zip("META-INF/container.xml", "META-INF/rights.xml")),
        )

    @Test
    fun `an epub with an LCP licence is locked`() =
        assertEquals(
            FileKind.Locked,
            FileInspector.inspect(zip("META-INF/container.xml", "META-INF/license.lcpl")),
        )

    @Test
    fun `an ordinary zip is not a book`() =
        assertEquals(FileKind.Unsupported, FileInspector.inspect(zip("photo.jpg")))

    @Test
    fun `a cut-off zip is not a book`() =
        assertEquals(FileKind.Unsupported, FileInspector.inspect(text("PK\u0003\u0004 cut off")))

    @Test
    fun `recognises a pdf`() =
        assertEquals(pdf, FileInspector.inspect(text("%PDF-1.7\n...")))

    @Test
    fun `recognises a pdf with bytes before its marker`() =
        assertEquals(pdf, FileInspector.inspect(text("\n\n\n%PDF-1.4\n...")))

    @Test
    fun `an Adobe lending ticket is locked`() =
        assertEquals(
            FileKind.Locked,
            FileInspector.inspect(text("<?xml version=\"1.0\"?><fulfillmentToken fulfillmentType=\"loan\">")),
        )

    @Test
    fun `a login page is not a book`() =
        assertEquals(
            FileKind.Unsupported,
            FileInspector.inspect(text("<!DOCTYPE html><title>Sign in</title>")),
        )

    @Test
    fun `an empty file is not a book`() =
        assertEquals(FileKind.Unsupported, FileInspector.inspect(text("")))

    private fun text(content: String): File =
        folder.newFile().apply { writeText(content) }

    private fun zip(vararg entries: String): File = folder.newFile().apply {
        ZipOutputStream(outputStream()).use { zip ->
            for (entry in entries) {
                zip.putNextEntry(ZipEntry(entry))
                zip.write(1)
                zip.closeEntry()
            }
        }
    }
}
