package app.hussarr

import android.content.Intent
import android.net.Uri
import android.os.Build

/** Something another app handed over. Nothing happens with it before the user says where it goes. */
data class Shared(val files: List<Uri>, val mime: String, val link: String?) {
    val isMedia: Boolean get() = mime.startsWith("image/") || mime.startsWith("video/") || mime == "*/*"
    val isDownload: Boolean get() = link != null || mime in DOWNLOADS

    companion object {
        private val DOWNLOADS = setOf("application/x-bittorrent", "application/x-nzb")
        private val LINK = Regex("(magnet:\\?|https?://)\\S+")

        /** The first link in a shared text, which often has a title in front. */
        fun link(text: String): String? = LINK.find(text)?.value

        fun from(intent: Intent?): Shared? {
            val shared = when (intent?.action) {
                Intent.ACTION_VIEW -> Shared(emptyList(), "", intent.dataString?.takeIf { it.startsWith("magnet:") })
                Intent.ACTION_SEND -> Shared(listOfNotNull(uri(intent)), intent.type.orEmpty(), intent.getStringExtra(Intent.EXTRA_TEXT)?.let(::link))
                Intent.ACTION_SEND_MULTIPLE -> Shared(uris(intent), intent.type.orEmpty(), null)
                else -> return null
            }
            // A path instead of a content address could point into this app's own files.
            val files = shared.files.filter { it.scheme == "content" && it.authority?.startsWith(BuildConfig.APPLICATION_ID) != true }
            // Text without a link is kept, so that the user is told that there is no place for it.
            return shared.copy(files = files, link = shared.link.takeIf { files.isEmpty() }).takeIf { intent.action != Intent.ACTION_VIEW || it.link != null }
        }

        private fun uri(intent: Intent): Uri? =
            if (Build.VERSION.SDK_INT >= 33) {
                intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_STREAM)
            }

        private fun uris(intent: Intent): List<Uri> =
            if (Build.VERSION.SDK_INT >= 33) {
                intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                @Suppress("DEPRECATION") intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM)
            }.orEmpty()
    }
}
