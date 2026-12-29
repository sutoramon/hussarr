package app.hussarr

import app.hussarr.net.ImmichClient
import app.hussarr.net.ImmichImage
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

/**
 * Loads photos through the app's own client, so the key, a second address and an approved
 * certificate all apply. Personal photos are kept in memory only, never in the disk cache.
 */
class ImmichFetcher(private val image: ImmichImage, private val options: Options) : Fetcher {
    override suspend fun fetch(): FetchResult {
        val bytes = runInterruptible { ImmichClient(image.server).image(image.assetId, image.size) }
        return SourceResult(ImageSource(Buffer().write(bytes), options.context), null, DataSource.NETWORK)
    }

    class Factory : Fetcher.Factory<ImmichImage> {
        override fun create(data: ImmichImage, options: Options, imageLoader: ImageLoader): Fetcher = ImmichFetcher(data, options)
    }

    class ImageKeyer : Keyer<ImmichImage> {
        override fun key(data: ImmichImage, options: Options) = "immich/${data.server.id}/${data.assetId}/${data.size}"
    }
}
