package com.deeper.download

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.deeper.download.core.extractSharedLink
import com.deeper.download.ui.AppRoot
import com.deeper.download.ui.DeeperTheme

class MainActivity : AppCompatActivity() {
    private var incomingLink by mutableStateOf<String?>(null)
    private var incomingPage by mutableStateOf<String?>(null)

    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0 &&
            intent?.getBooleanExtra("deeper.skip_home", false) == true
        ) deeperApp.skipHomePage = true
        if (savedInstanceState == null) readLink(intent)
        setContent {
            DeeperTheme {
                AppRoot(
                    incomingLink = incomingLink,
                    onIncomingConsumed = { incomingLink = null },
                    incomingPage = incomingPage,
                    onPageConsumed = { incomingPage = null },
                    onDownloadStarted = ::afterDownloadStarted,
                )
            }
        }
    }

    override fun onStop() {
        super.onStop()
        deeperApp.protection.flush()
        // D17: persist the WebView's cookies when the app goes to the background, best-effort,
        // so a session is not lost to a process kill before the store writes itself out.
        runCatching { android.webkit.CookieManager.getInstance().flush() }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        readLink(intent)
    }

    private fun readLink(intent: Intent?) {
        when (intent?.action) {
            // This activity is exported, so any app can send this action: web addresses only.
            ACTION_OPEN_PAGE -> incomingPage = intent.dataString?.takeIf {
                it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true)
            }
            Intent.ACTION_SEND -> if (intent.type == "text/plain") {
                val text = intent.getStringExtra(Intent.EXTRA_TEXT) ?: return
                extractSharedLink(text)?.let { incomingLink = it }
            }
            Intent.ACTION_VIEW -> {
                val data = intent.dataString ?: return
                if (data.startsWith("http://", ignoreCase = true) ||
                    data.startsWith("https://", ignoreCase = true) ||
                    data.startsWith("magnet:", ignoreCase = true)
                ) {
                    incomingLink = data
                }
            }
        }
    }

    companion object {
        const val ACTION_OPEN_PAGE = "com.deeper.download.OPEN_PAGE"
    }

    private fun granted(permission: String) =
        ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

    /** Asks for what a running download needs, only when it is first needed. Returns true if files will use the app folder. */
    private fun afterDownloadStarted(): Boolean {
        // POST_NOTIFICATIONS is not asked for here any more: the Compose
        // layer asks at the first download, with an explanation first.
        val missing = ArrayList<String>()
        val needsStorage = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q && !granted(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        if (needsStorage) missing += Manifest.permission.WRITE_EXTERNAL_STORAGE
        if (missing.isNotEmpty()) permissions.launch(missing.toTypedArray())
        return needsStorage
    }
}
