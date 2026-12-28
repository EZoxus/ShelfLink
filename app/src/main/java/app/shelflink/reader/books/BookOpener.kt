package app.shelflink.reader.books

import android.content.Context
import app.shelflink.reader.data.BookFormat
import org.readium.adapter.pdfium.document.PdfiumDocumentFactory
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.publication.services.isRestricted
import org.readium.r2.shared.util.asset.AssetRetriever
import org.readium.r2.shared.util.getOrElse
import org.readium.r2.shared.util.http.DefaultHttpClient
import org.readium.r2.shared.util.mediatype.MediaType
import org.readium.r2.streamer.PublicationOpener
import org.readium.r2.streamer.parser.DefaultPublicationParser
import java.io.File

sealed interface OpenResult {
    /** The caller must close the [publication]. */
    data class Opened(val publication: Publication) : OpenResult
    data object Locked : OpenResult
    data object Unreadable : OpenResult
}

/** Opens book files with Readium. */
class BookOpener(context: Context) {

    private val httpClient = DefaultHttpClient()
    private val assetRetriever = AssetRetriever(context.contentResolver, httpClient)
    private val publicationOpener = PublicationOpener(
        publicationParser = DefaultPublicationParser(
            context,
            httpClient = httpClient,
            assetRetriever = assetRetriever,
            pdfFactory = PdfiumDocumentFactory(context),
        ),
    )

    suspend fun open(file: File, format: BookFormat): OpenResult {
        val mediaType = when (format) {
            BookFormat.EPUB -> MediaType.EPUB
            BookFormat.PDF -> MediaType.PDF
        }
        val asset = assetRetriever.retrieve(file, mediaType)
            .getOrElse { return OpenResult.Unreadable }
        val publication = publicationOpener.open(asset, allowUserInteraction = false)
            .getOrElse {
                asset.close()
                return OpenResult.Unreadable
            }
        if (publication.isRestricted) {
            publication.close()
            return OpenResult.Locked
        }
        return OpenResult.Opened(publication)
    }
}
