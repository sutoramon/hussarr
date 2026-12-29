package app.hussarr

import android.app.KeyguardManager
import android.content.Context
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hussarr.data.LanguageChoice
import app.hussarr.data.SettingsStore
import app.hussarr.data.ThemeChoice
import app.hussarr.ui.HussarrApp
import app.hussarr.ui.LockScreen
import app.hussarr.ui.theme.HussarrTheme
import app.hussarr.widget.DownloadsWidget
import app.hussarr.widget.ServersWidget
import app.hussarr.widget.UpcomingWidget

class MainActivity : ComponentActivity() {
    private val store by lazy { SettingsStore.get(this) }
    private var locked by mutableStateOf(false)

    @Suppress("DEPRECATION")
    private val legacyUnlock = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == RESULT_OK) unlocked()
    }

    /** Not taken again after the phone is turned. */
    private var shared by mutableStateOf<Shared?>(null)

    private lateinit var shownLanguage: LanguageChoice

    override fun attachBaseContext(newBase: Context) {
        shownLanguage = SettingsStore.language(newBase)
        super.attachBaseContext(AppLanguage.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) shared = Shared.from(intent)
        setContent {
            val settings by store.settings.collectAsStateWithLifecycle()
            val dark = when (settings.theme) {
                ThemeChoice.SYSTEM -> isSystemInDarkTheme()
                ThemeChoice.LIGHT -> false
                ThemeChoice.DARK -> true
            }
            LaunchedEffect(settings.language) {
                if (settings.language != shownLanguage) {
                    (application as HussarrApplication).useLanguage()
                    UpcomingWidget.redraw(application)
                    ServersWidget().redraw(application)
                    DownloadsWidget().redraw(application)
                    recreate()
                }
            }
            LaunchedEffect(dark) {
                val clear = android.graphics.Color.TRANSPARENT
                val style = if (dark) SystemBarStyle.dark(clear) else SystemBarStyle.light(clear, clear)
                enableEdgeToEdge(style, style)
            }
            // Keeps the content out of screenshots and the app switcher.
            LaunchedEffect(settings.lock) {
                if (settings.lock) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
            }
            val content = rememberSaveableStateHolder()
            HussarrTheme(dark) {
                if (locked) LockScreen(::askToUnlock) else content.SaveableStateProvider("app") { HussarrApp(shared, { shared = null }) }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        val away = SystemClock.elapsedRealtime() - leftAt
        if (store.settings.value.lock && canLock(this) && (!unlockedOnce || away > GRACE_MS)) {
            if (!locked) {
                locked = true
                askToUnlock()
            }
        } else {
            locked = false
        }
    }

    override fun onStop() {
        super.onStop()
        // Also while turning the phone or changing the language, which come back at once.
        if (!locked) leftAt = SystemClock.elapsedRealtime()
    }

    private fun askToUnlock() {
        if (Build.VERSION.SDK_INT >= 30) {
            promptForBiometrics()
        } else {
            val keyguard = getSystemService(KeyguardManager::class.java)
            @Suppress("DEPRECATION")
            keyguard?.createConfirmDeviceCredentialIntent(getString(R.string.app_name), getString(R.string.unlock_body))
                ?.let(legacyUnlock::launch)
        }
    }

    @RequiresApi(30)
    private fun promptForBiometrics() {
        BiometricPrompt.Builder(this)
            .setTitle(getString(R.string.unlock_title))
            .setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL,
            )
            .build()
            .authenticate(
                CancellationSignal(),
                mainExecutor,
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = unlocked()
                },
            )
    }

    private fun unlocked() {
        unlockedOnce = true
        leftAt = SystemClock.elapsedRealtime()
        locked = false
    }

    companion object {
        private const val GRACE_MS = 30_000L

        // Per process, so rotating the phone does not ask again but a restart does.
        private var unlockedOnce = false
        private var leftAt = 0L

        /** The lock relies on the phone's own fingerprint, face or PIN. */
        fun canLock(context: android.content.Context): Boolean =
            context.getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true

        /** Turning the lock on must not lock the user out of the screen they are on. */
        fun startUnlocked() {
            unlockedOnce = true
        }
    }
}
