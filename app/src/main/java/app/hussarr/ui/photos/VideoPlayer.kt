package app.hussarr.ui.photos

import android.app.Activity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import app.hussarr.net.VideoSource

/** Plays over the app's own connection, so the key and an approved certificate apply. Nothing is stored. */
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
internal fun VideoPlayer(source: VideoSource, modifier: Modifier, onControls: (Boolean) -> Unit, onError: () -> Unit) {
    val context = LocalContext.current
    val failed by rememberUpdatedState(onError)
    val controls by rememberUpdatedState(onControls)
    val player = remember(source) {
        val data = OkHttpDataSource.Factory(source.client).setDefaultRequestProperties(source.headers)
        ExoPlayer.Builder(context, DefaultMediaSourceFactory(data))
            // Other apps pause their music, and pulling out the headphones pauses the video.
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
            .setHandleAudioBecomingNoisy(true)
            .build()
    }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) = failed()
        }
        player.addListener(listener)
        player.setMediaItem(MediaItem.fromUri(source.url))
        player.prepare()
        player.play()
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { player.pause() }
    KeepScreenOn()
    AndroidView(
        { ctx ->
            PlayerView(ctx).apply {
                setShowNextButton(false)
                setShowPreviousButton(false)
                setControllerVisibilityListener(PlayerView.ControllerVisibilityListener { controls(it == android.view.View.VISIBLE) })
            }
        },
        modifier,
        onRelease = { it.player = null },
        update = { it.player = player },
    )
}

@Composable
internal fun KeepScreenOn() {
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
}

/** White clock and icons at the top while a photo is shown on black in the light theme. */
@Composable
internal fun LightStatusIcons() {
    val view = LocalView.current
    DisposableEffect(view) {
        val window = (view.context as? Activity)?.window ?: return@DisposableEffect onDispose {}
        val bars = WindowCompat.getInsetsController(window, view)
        val status = bars.isAppearanceLightStatusBars
        val navigation = bars.isAppearanceLightNavigationBars
        bars.isAppearanceLightStatusBars = false
        bars.isAppearanceLightNavigationBars = false
        onDispose {
            bars.isAppearanceLightStatusBars = status
            bars.isAppearanceLightNavigationBars = navigation
        }
    }
}
