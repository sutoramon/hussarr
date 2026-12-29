package app.hussarr

import android.content.Context
import android.content.Intent
import android.os.Build

/** Only an app that came from Google Play can be rated there. */
fun installedFromPlay(context: Context): Boolean = runCatching {
    val manager = context.packageManager
    val installer = if (Build.VERSION.SDK_INT >= 30) {
        manager.getInstallSourceInfo(context.packageName).installingPackageName
    } else {
        @Suppress("DEPRECATION")
        manager.getInstallerPackageName(context.packageName)
    }
    installer == "com.android.vending"
}.getOrDefault(false)

fun shareText(context: Context, text: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    runCatching { context.startActivity(Intent.createChooser(send, null)) }
}
