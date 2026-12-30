package app.hussarr

import app.hussarr.net.PlexClient
import app.hussarr.net.PlexPoster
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

/** Loads posters from Plex with the token in a header, so that it is not part of any address that is kept. */
class PlexFetcher(private val image: PlexPoster, private val options: Options) : Fetcher {
    override suspend fun fetch(): FetchResult {
        val bytes = runInterruptible { PlexClient(image.server).poster(image.path) }
        return SourceResult(ImageSource(Buffer().write(bytes), options.context), null, DataSource.NETWORK)
    }

    class Factory : Fetcher.Factory<PlexPoster> {
        override fun create(data: PlexPoster, options: Options, imageLoader: ImageLoader): Fetcher = PlexFetcher(data, options)
    }

    class PosterKeyer : Keyer<PlexPoster> {
        override fun key(data: PlexPoster, options: Options) = "plex/${data.server.id}${data.path}"
    }
}
