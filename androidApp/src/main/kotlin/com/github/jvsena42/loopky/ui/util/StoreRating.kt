package com.github.jvsena42.loopky.ui.util

import android.app.Activity
import android.util.Log
import com.github.jvsena42.loopky.util.runSuspendCatching
import com.google.android.play.core.ktx.launchReview
import com.google.android.play.core.ktx.requestReview
import com.google.android.play.core.review.ReviewManagerFactory

/**
 * Play's in-app rating card. Fails quietly, like the update prompt: a debug build, a sideloaded APK
 * and a device without Play have no card, and Play never says whether it showed one.
 *
 * Play takes a moment to answer, so [canShow] is asked again once it has. [onAsk] runs right before
 * the card is launched, and not at all when Play could not be reached or the moment has passed.
 */
internal suspend fun Activity.requestStoreRating(canShow: () -> Boolean, onAsk: () -> Unit) {
    val manager = ReviewManagerFactory.create(this)
    runSuspendCatching {
        val card = manager.requestReview()
        if (!canShow()) return@runSuspendCatching
        onAsk()
        manager.launchReview(this, card)
    }.onFailure { Log.w(TAG, "requestStoreRating: no card — ${it.message}") }
}

private const val TAG = "Loopky/StoreRating"
