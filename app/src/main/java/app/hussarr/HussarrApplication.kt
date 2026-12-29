package app.hussarr

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.net.ConnectivityManager
import android.net.Network
import app.hussarr.background.WatchWorker
import app.hussarr.demo.DemoMedia
import app.hussarr.demo.DemoServer
import app.hussarr.net.Routes
import coil.ImageLoader
import coil.ImageLoaderFactory
import okhttp3.OkHttpClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi

class HussarrApplication : Application(), ImageLoaderFactory {
    private var localized: Resources? = null

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        useLanguage()
    }

    /** Notifications and the widget get their texts from here. */
    override fun getResources(): Resources = localized ?: super.getResources()

    /** Also after a change: the phone sets its own default locale then. */
    fun useLanguage() {
        localized = AppLanguage.wrap(baseContext).resources
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        useLanguage()
    }

    override fun onCreate() {
        super.onCreate()
        DemoServer.media = DemoMedia(this)
        // At home or away: let each server's usual address have the first try again.
        getSystemService(ConnectivityManager::class.java)?.registerDefaultNetworkCallback(
            object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) = Routes.reset()
            },
        )
        WatchWorker.sync(this)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .components {
            add(ImmichFetcher.ImageKeyer())
            add(ImmichFetcher.Factory())
            add(PaperlessFetcher.ThumbnailKeyer())
            add(PaperlessFetcher.Factory())
        }
        // Enough for a screen of thumbnails without flooding a small server while scrolling.
        .fetcherDispatcher(Dispatchers.IO.limitedParallelism(8))
        // Posters come from other servers than the user's own; this client carries no credentials.
        .okHttpClient { OkHttpClient.Builder().addInterceptor(DemoServer).build() }
        .crossfade(true)
        .build()
}
