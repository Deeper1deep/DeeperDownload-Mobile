package com.deeper.download

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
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
import com.deeper.download.core.extractFirstUrl
import com.deeper.download.ui.AppRoot
import com.deeper.download.ui.DeeperTheme

class MainActivity : AppCompatActivity() {
    private var incomingLink by mutableStateOf<String?>(null)
    private var incomingMagnet by mutableStateOf<String?>(null)
    private var incomingTorrent by mutableStateOf<Uri?>(null)

    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) readLink(intent)
        setContent {
            DeeperTheme {
                AppRoot(
                    incomingLink = incomingLink,
                    incomingMagnet = incomingMagnet,
                    incomingTorrent = incomingTorrent,
                    onIncomingConsumed = { incomingLink = null; incomingMagnet = null; incomingTorrent = null },
                    onDownloadStarted = ::afterDownloadStarted,
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        readLink(intent)
    }

    private fun readLink(intent: Intent?) {
        when (intent?.action) {
            Intent.ACTION_SEND -> if (intent.type == "text/plain") {
                val text = intent.getStringExtra(Intent.EXTRA_TEXT) ?: return
                val magnet = MAGNET.find(text)?.value
                if (magnet != null) incomingMagnet = magnet else extractFirstUrl(text)?.let { incomingLink = it }
            }
            Intent.ACTION_VIEW -> {
                val data = intent.data ?: return
                when (data.scheme?.lowercase()) {
                    "magnet" -> incomingMagnet = data.toString()
                    "content", "file" -> incomingTorrent = data
                }
            }
        }
    }

    private companion object {
        val MAGNET = Regex("magnet:\\?\\S+", RegexOption.IGNORE_CASE)
    }

    private fun granted(permission: String) =
        ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

    /** Asks for what a running download needs, only when it is first needed. Returns true if files will use the app folder. */
    private fun afterDownloadStarted(): Boolean {
        val missing = ArrayList<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !granted(Manifest.permission.POST_NOTIFICATIONS)) {
            missing += Manifest.permission.POST_NOTIFICATIONS
        }
        val needsStorage = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q && !granted(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        if (needsStorage) missing += Manifest.permission.WRITE_EXTERNAL_STORAGE
        if (missing.isNotEmpty()) permissions.launch(missing.toTypedArray())
        return needsStorage
    }
}
