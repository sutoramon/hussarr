package app.hussarr

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import app.hussarr.background.WatchWorker
import app.hussarr.demo.DemoMedia
import app.hussarr.demo.DemoServer
import app.hussarr.net.PhoneNetwork
import app.hussarr.net.Snapshot
import coil.ImageLoader
import coil.ImageLoaderFactory
import java.io.File
import java.net.Inet4Address
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import okhttp3.OkHttpClient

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
        Snapshot.folder = File(filesDir, "home")
        getSystemService(ConnectivityManager::class.java)?.let(::follow)
        WatchWorker.sync(this)
    }

    /** At home or away, over Wi-Fi, mobile data or a VPN: servers are looked for again after each change. */
    private fun follow(manager: ConnectivityManager) {
        var default: Network? = null
        var wifi: Network? = null
        fun tell() = PhoneNetwork.update { it.copy(wifi = wifi?.let { w -> PhoneNetwork.Wifi(w.socketFactory, default = w == default, bind = w::bindSocket) }) }
        manager.registerDefaultNetworkCallback(
            object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    default = network
                    PhoneNetwork.update { it.copy(online = true) }
                    tell()
                    PhoneNetwork.changed()
                }

                override fun onLost(network: Network) {
                    default = null
                    PhoneNetwork.update { it.copy(online = false, vpn = false) }
                    tell()
                }

                override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) =
                    PhoneNetwork.update { it.copy(vpn = capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) }
            },
        )
        val request = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build()
        manager.registerNetworkCallback(
            request,
            object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    wifi = network
                    tell()
                    PhoneNetwork.changed()
                }

                override fun onLost(network: Network) {
                    if (wifi == network) {
                        wifi = null
                        PhoneNetwork.update { it.copy(home = null) }
                    }
                    tell()
                }

                override fun onLinkPropertiesChanged(network: Network, properties: LinkProperties) {
                    val own = properties.linkAddresses.firstOrNull { it.address is Inet4Address } ?: return
                    PhoneNetwork.update { it.copy(home = own.address.hostAddress.orEmpty() to own.prefixLength) }
                }
            },
        )
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .components {
            add(ImmichFetcher.ImageKeyer())
            add(ImmichFetcher.Factory())
            add(PaperlessFetcher.ThumbnailKeyer())
            add(PaperlessFetcher.Factory())
            add(PlexFetcher.PosterKeyer())
            add(PlexFetcher.Factory())
        }
        // Enough for a screen of thumbnails without flooding a small server while scrolling.
        .fetcherDispatcher(Dispatchers.IO.limitedParallelism(8))
        // Posters come from other servers than the user's own; this client carries no credentials.
        .okHttpClient { OkHttpClient.Builder().addInterceptor(DemoServer).build() }
        .crossfade(true)
        .build()
}
