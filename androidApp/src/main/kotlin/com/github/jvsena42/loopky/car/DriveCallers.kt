package com.github.jvsena42.loopky.car

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import com.github.jvsena42.loopky.BuildConfig

/**
 * Who may browse decks and press buttons through the exported media service. The service has to be
 * exported for Android Auto to bind it, and without this any installed app could read the deck
 * titles and grade cards.
 */
class DriveCallers(private val context: Context) {

    /**
     * Trusted already covers our own notification, System UI and Bluetooth. The packages named here
     * hold no permission that says so, so they also have to be the copy the device shipped with: a
     * name alone can be taken by any app where the real one is missing.
     */
    @OptIn(UnstableApi::class)
    fun isAllowed(controller: MediaSession.ControllerInfo): Boolean =
        controller.isTrusted ||
            (
                controller.isPackageNameVerified &&
                    controller.packageName in CAR_AND_ASSISTANT &&
                    (BuildConfig.DEBUG || isPreinstalled(controller.packageName))
                )

    private fun isPreinstalled(packageName: String): Boolean = try {
        context.packageManager.getApplicationInfo(packageName, 0).flags and ApplicationInfo.FLAG_SYSTEM != 0
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    private companion object {
        val CAR_AND_ASSISTANT = setOf(
            "com.google.android.projection.gearhead",
            "com.google.android.googlequicksearchbox",
            "com.google.android.carassistant",
        )
    }
}
