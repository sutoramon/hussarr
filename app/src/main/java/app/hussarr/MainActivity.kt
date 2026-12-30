package app.hussarr

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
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
import app.hussarr.background.WatchWorker
import app.hussarr.data.LanguageChoice
import app.hussarr.data.SettingsStore
import app.hussarr.data.ThemeChoice
import app.hussarr.ui.Destination
import app.hussarr.ui.HussarrApp
import app.hussarr.ui.LockScreen
import app.hussarr.ui.theme.HussarrTheme
import app.hussarr.widget.BaseWidget

class MainActivity : ComponentActivity() {
    private val store by lazy { SettingsStore.get(this) }
    private var locked by mutableStateOf(false)

    @Suppress("DEPRECATION")
    private val legacyUnlock = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == RESULT_OK) unlocked()
    }

    /** Not taken again after the phone is turned. */
    private var shared by mutableStateOf<Shared?>(null)

    /** Asked for by a widget. */
    private var page by mutableStateOf<Destination?>(null)

    private lateinit var shownLanguage: LanguageChoice

    override fun attachBaseContext(newBase: Context) {
        shownLanguage = SettingsStore.language(newBase)
        super.attachBaseContext(AppLanguage.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            shared = Shared.from(intent)
            page = pageOf(intent)
        }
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
                    BaseWidget.ALL.forEach { it.redraw(application) }
                    WatchWorker.refreshWidgets(application)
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
                if (locked) LockScreen(::askToUnlock) else content.SaveableStateProvider("app") { HussarrApp(shared, { shared = null }, page, { page = null }) }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        pageOf(intent)?.let { page = it }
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
        if (!isChangingConfigurations) WatchWorker.refreshWidgets(application)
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
        private const val PAGE = "page"

        /** Opens the app on one of its pages, by name. */
        fun open(context: Context, page: String?): Intent =
            page(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP), page)

        fun page(intent: Intent, page: String?): Intent = if (page == null) intent else intent.putExtra(PAGE, page)

        private fun pageOf(intent: Intent?): Destination? = intent?.getStringExtra(PAGE)?.let { name -> Destination.entries.firstOrNull { it.name == name } }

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
