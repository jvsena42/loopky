package com.github.jvsena42.loopky.ui.importflow

import android.content.Context
import android.graphics.Bitmap
import com.google.android.gms.common.moduleinstall.InstallStatusListener
import com.google.android.gms.common.moduleinstall.ModuleInstall
import com.google.android.gms.common.moduleinstall.ModuleInstallRequest
import com.google.android.gms.common.moduleinstall.ModuleInstallStatusUpdate.InstallState
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Reads the words in a picture, on the device. */
internal class PictureText(private val context: Context) {

    private var prepared: TextRecognizer? = null

    suspend fun read(picture: Bitmap): String {
        val recognizer = prepared ?: recognizer().also { install(it); prepared = it }
        return recognizer.process(InputImage.fromBitmap(picture, 0)).awaited().text
    }

    /**
     * One script at a time is all ML Kit reads, so the reader's languages decide. The East Asian
     * recognizers read Latin letters too, which is why having one of them anywhere on the list wins.
     */
    private fun recognizer(): TextRecognizer {
        val locales = context.resources.configuration.locales
        val languages = (0 until locales.size()).map { locales[it].language }
        val options = languages.firstNotNullOfOrNull { language ->
            when (language) {
                Locale.JAPANESE.language -> JapaneseTextRecognizerOptions.Builder().build()
                Locale.KOREAN.language -> KoreanTextRecognizerOptions.Builder().build()
                Locale.CHINESE.language -> ChineseTextRecognizerOptions.Builder().build()
                else -> null
            }
        } ?: TextRecognizerOptions.DEFAULT_OPTIONS
        return TextRecognition.getClient(options)
    }

    /** The model is a Play-services module. Recognising before it has arrived fails outright. */
    private suspend fun install(recognizer: TextRecognizer) {
        val modules = ModuleInstall.getClient(context)
        if (modules.areModulesAvailable(recognizer).awaited().areModulesAvailable()) return
        suspendCancellableCoroutine { continuation ->
            lateinit var listener: InstallStatusListener
            fun finish(failure: Throwable?) {
                modules.unregisterListener(listener)
                if (!continuation.isActive) return
                if (failure == null) continuation.resume(Unit) else continuation.resumeWithException(failure)
            }
            listener = InstallStatusListener { update ->
                when (update.installState) {
                    InstallState.STATE_COMPLETED -> finish(null)
                    InstallState.STATE_FAILED, InstallState.STATE_CANCELED ->
                        finish(IllegalStateException("text recognition module: install state ${update.installState}"))
                }
            }
            val request = ModuleInstallRequest.newBuilder().addApi(recognizer).setListener(listener).build()
            modules.installModules(request)
                .addOnSuccessListener { if (it.areModulesAlreadyInstalled()) finish(null) }
                .addOnFailureListener { finish(it) }
            continuation.invokeOnCancellation { modules.unregisterListener(listener) }
        }
    }
}

private suspend fun <T> Task<T>.awaited(): T = suspendCancellableCoroutine { continuation ->
    addOnSuccessListener { continuation.resume(it) }
    addOnFailureListener { continuation.resumeWithException(it) }
}
