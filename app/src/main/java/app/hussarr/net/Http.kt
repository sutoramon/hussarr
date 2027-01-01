package app.hussarr.net

import app.hussarr.demo.DemoServer
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManager
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.internal.tls.OkHostnameVerifier

data class ServerCertificate(val fingerprint: String, val subject: String)

/**
 * Certificates are validated as usual. Homelab servers often use self-signed ones, so the user
 * can approve a single certificate per server; it is then pinned by its SHA-256 fingerprint.
 */
object Http {
    private val base = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        // Credentials travel in headers and form bodies: never carry them to another address.
        .followRedirects(false)
        .addInterceptor(DemoServer)
        .addInterceptor(Snapshot)
        .build()

    private val pinned = ConcurrentHashMap<String, OkHttpClient>()

    fun clientFor(fingerprint: String): OkHttpClient {
        return if (fingerprint.isBlank()) base else pinned.getOrPut(fingerprint) { pinnedClient(fingerprint) }
    }

    /** All clients share the connections of the first one. */
    internal fun forgetConnections() = base.connectionPool.evictAll()

    fun parseUrl(baseUrl: String): HttpUrl? = baseUrl.trim().toHttpUrlOrNull()

    private fun pinnedClient(fingerprint: String): OkHttpClient {
        val system = systemTrustManager()
        val trust = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) =
                system.checkClientTrusted(chain, authType)

            override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
                if (chain.firstOrNull()?.sha256() == fingerprint) return
                system.checkServerTrusted(chain, authType)
            }

            override fun getAcceptedIssuers(): Array<X509Certificate> = system.acceptedIssuers
        }
        val context = SSLContext.getInstance("TLS")
        context.init(null, arrayOf<TrustManager>(trust), SecureRandom())
        return base.newBuilder()
            .sslSocketFactory(context.socketFactory, trust)
            .hostnameVerifier { host, session ->
                val leaf = runCatching { session.peerCertificates.first() as X509Certificate }.getOrNull()
                leaf?.sha256() == fingerprint || OkHostnameVerifier.verify(host, session)
            }
            .build()
    }

    private fun systemTrustManager(): X509TrustManager =
        TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
            .apply { init(null as KeyStore?) }
            .trustManagers.filterIsInstance<X509TrustManager>().first()

    /**
     * Reads the certificate a server presents so the user can decide about it.
     * The handshake is stopped as soon as the certificate is seen and nothing is ever sent.
     */
    fun fetchCertificate(baseUrl: String, route: SocketFactory? = null): ServerCertificate? {
        val url = parseUrl(baseUrl)?.takeIf { it.isHttps } ?: return null
        var seen: X509Certificate? = null
        val capture = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) =
                throw CertificateException("Not supported")

            override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
                seen = chain.firstOrNull()
                throw CertificateException("Captured for review")
            }

            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
        runCatching {
            val context = SSLContext.getInstance("TLS")
            context.init(null, arrayOf<TrustManager>(capture), SecureRandom())
            (route?.createSocket() ?: Socket(Proxy.NO_PROXY)).use { plain ->
                plain.connect(InetSocketAddress(url.host, url.port), 5_000)
                plain.soTimeout = 5_000
                (context.socketFactory.createSocket(plain, url.host, url.port, true) as SSLSocket).use { ssl ->
                    if (url.host.any(Char::isLetter) && ':' !in url.host) {
                        ssl.sslParameters = ssl.sslParameters.apply { serverNames = listOf(SNIHostName(url.host)) }
                    }
                    ssl.startHandshake()
                }
            }
        }
        return seen?.let { ServerCertificate(it.sha256(), it.subjectX500Principal.name) }
    }
}

internal fun X509Certificate.sha256(): String =
    MessageDigest.getInstance("SHA-256").digest(encoded).joinToString(":") { "%02X".format(it) }
