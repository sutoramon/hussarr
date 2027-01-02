package app.hussarr.ui.common

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import app.hussarr.R
import app.hussarr.net.ApiException
import java.time.Instant
import java.time.LocalDate

/** A message that is resolved in the UI, so view models stay free of a Context and of languages. Times among [args] are told as "2 hours ago". */
data class UiText(@StringRes val id: Int, val args: List<Any> = emptyList()) {
    constructor(@StringRes id: Int, vararg args: Any) : this(id, args.toList())

    fun resolve(context: Context): String = context.getString(id, *args.map { arg ->
        when (arg) {
            is UiText -> arg.resolve(context)
            is Instant -> formatAgo(arg.toEpochMilli())
            is LocalDate -> formatDate(arg)
            else -> arg
        }
    }.toTypedArray())
}

@Composable
fun UiText.text(): String = resolve(LocalContext.current)

fun Throwable.toUiText(): UiText = when (this) {
    is ApiException.InvalidUrl -> UiText(R.string.error_url)
    is ApiException.Unauthorized -> UiText(R.string.error_unauthorized)
    is ApiException.Forbidden -> UiText(R.string.error_forbidden)
    is ApiException.UntrustedCertificate -> UiText(R.string.error_certificate)
    is ApiException.Timeout -> UiText(R.string.error_timeout)
    is ApiException.Unreachable -> UiText(R.string.error_unreachable)
    is ApiException.Redirected -> UiText(R.string.error_redirected, location)
    is ApiException.Rejected -> UiText(R.string.error_rejected)
    is ApiException.NotOffered -> UiText(R.string.error_not_offered)
    is ApiException.Http -> UiText(R.string.error_http, code)
    is ApiException.Server -> UiText(R.string.error_server, detail)
    else -> UiText(R.string.error_response)
}
