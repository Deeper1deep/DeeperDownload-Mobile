package com.deeper.download.platform

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File

/**
 * Hands a verified update APK to the system installer. There is no
 * silent install: the user always sees Android's installer UI.
 *
 * The manifest's `signingCertSha256` is deliberately NOT compared here.
 * Android's installer already enforces same-signer updates for release
 * builds, and debug builds (applicationId suffix `.debug`) are signed
 * with a different certificate, so gating on it would block debug and
 * test flows. What is enforced before this point is the manifest's
 * SHA-256 and size (see [AppUpdateChecker]).
 */
object AppUpdateInstall {

    /** Whether the app may request package installs (Android 8+). Below Android 8 the global setting applies and the installer decides. */
    fun canRequestInstalls(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return true
        return runCatching { context.packageManager.canRequestPackageInstalls() }.getOrDefault(false)
    }

    /** The installer intent for a verified APK in the app's cache. */
    fun installIntent(context: Context, apkFile: File): Intent {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", apkFile)
        return Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    /**
     * Launches the system installer. `FLAG_ACTIVITY_NEW_TASK` is added
     * only when [context] is not an Activity (the usual call site is a
     * composable, whose context is the Activity, so no flag is added
     * there). Never throws: a missing installer is the caller's error
     * to show, not a crash.
     */
    fun launchInstall(context: Context, apkFile: File): Boolean = runCatching {
        val intent = installIntent(context, apkFile)
        if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        true
    }.getOrDefault(false)

    /** The system Settings screen where the user allows unknown-app installs for this package. */
    fun unknownSourcesSettingsIntent(context: Context): Intent =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
}
