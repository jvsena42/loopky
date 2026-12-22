package com.github.jvsena42.loopky.ui.util

import android.util.Log
import androidx.activity.ComponentActivity
import androidx.lifecycle.Lifecycle
import com.github.jvsena42.loopky.util.runSuspendCatching
import com.google.android.play.core.ktx.launchReview
import com.google.android.play.core.ktx.requestReview
import com.google.android.play.core.review.ReviewManagerFactory

/**
 * Play's in-app rating card. Fails quietly, like the update prompt: a debug build, a sideloaded APK
 * and a device without Play have no card, and Play never says whether it showed one.
 *
 * [onAsk] runs right before the card is launched, and not at all when Play could not be reached or
 * the app has left the screen meanwhile.
 */
internal suspend fun ComponentActivity.requestStoreRating(onAsk: () -> Unit) {
    val manager = ReviewManagerFactory.create(this)
    runSuspendCatching {
        val card = manager.requestReview()
        if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return@runSuspendCatching
        onAsk()
        manager.launchReview(this, card)
    }.onFailure { Log.w(TAG, "requestStoreRating: no card — ${it.message}") }
}

private const val TAG = "Loopky/StoreRating"
