package app.hussarr

import app.hussarr.net.PaperThumbnail
import app.hussarr.net.PaperlessClient
import coil.ImageLoader
import coil.decode.DataSource
import coil.decode.ImageSource
import coil.fetch.FetchResult
import coil.fetch.Fetcher
import coil.fetch.SourceResult
import coil.key.Keyer
import coil.request.Options
import kotlinx.coroutines.runInterruptible
import okio.Buffer

/** Loads the first pages of documents like [ImmichFetcher] loads photos: in memory only, never in the disk cache. */
class PaperlessFetcher(private val image: PaperThumbnail, private val options: Options) : Fetcher {
    override suspend fun fetch(): FetchResult {
        val bytes = runInterruptible { PaperlessClient(image.server).thumbnail(image.documentId) }
        return SourceResult(ImageSource(Buffer().write(bytes), options.context), null, DataSource.NETWORK)
    }

    class Factory : Fetcher.Factory<PaperThumbnail> {
        override fun create(data: PaperThumbnail, options: Options, imageLoader: ImageLoader): Fetcher = PaperlessFetcher(data, options)
    }

    class ThumbnailKeyer : Keyer<PaperThumbnail> {
        override fun key(data: PaperThumbnail, options: Options) = "paperless/${data.server.id}/${data.documentId}"
    }
}
