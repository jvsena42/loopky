package com.github.jvsena42.loopky.car

import android.Manifest
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Process
import androidx.core.app.NotificationManagerCompat
import androidx.media3.session.MediaSession
import com.github.jvsena42.loopky.BuildConfig

/**
 * Who may browse decks and press buttons through the exported media service. The service has to be
 * exported for Android Auto to bind it, and without this any installed app could read the deck
 * titles and start a session.
 *
 * Media keys are not judged here. Android hands them to whichever session is playing, and any app
 * may send one, as button remappers do.
 *
 * It starts from the uid, the one thing about a caller the system vouches for. media3's `isTrusted`
 * does not: it checks permissions against a pid the caller may have written itself. Its
 * `isPackageNameVerified` is always false for a car's buttons before Android 13.
 */
class DriveCallers(private val context: Context) {
    private val packageManager = context.packageManager

    fun isAllowed(controller: MediaSession.ControllerInfo): Boolean = isAllowed(controller.uid, controller.packageName)

    fun isAllowed(uid: Int, packageName: String): Boolean {
        if (uid == Process.myUid() || uid == Process.SYSTEM_UID) return true
        if (packageName !in packageManager.getPackagesForUid(uid).orEmpty()) return false
        return packageName in CAR_AND_ASSISTANT && (BuildConfig.DEBUG || isPreinstalled(packageName)) ||
            CONTROL_PERMISSIONS.any { holds(it, packageName) } ||
            packageName in NotificationManagerCompat.getEnabledListenerPackages(context)
    }

    private fun holds(permission: String, packageName: String): Boolean =
        packageManager.checkPermission(permission, packageName) == PackageManager.PERMISSION_GRANTED

    /** A name alone can be taken by any app where the real one is missing. */
    private fun isPreinstalled(packageName: String): Boolean = try {
        packageManager.getApplicationInfo(packageName, 0).flags and ApplicationInfo.FLAG_SYSTEM != 0
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    private companion object {
        /** Each is in the manifest's `<queries>`, or the system would hide it from the checks above. */
        val CAR_AND_ASSISTANT = setOf(
            "com.google.android.projection.gearhead",
            "com.google.android.googlequicksearchbox",
            "com.google.android.carassistant",
        )

        /** Bluetooth and System UI, which only the system can grant. */
        val CONTROL_PERMISSIONS = listOf(
            Manifest.permission.MEDIA_CONTENT_CONTROL,
            "android.permission.STATUS_BAR_SERVICE",
        )
    }
}
