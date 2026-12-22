package com.github.jvsena42.loopky.ui.study

import android.app.Activity
import android.util.Log
import com.github.jvsena42.loopky.util.runSuspendCatching
import com.google.android.play.core.ktx.launchReview
import com.google.android.play.core.ktx.requestReview
import com.google.android.play.core.review.ReviewManagerFactory

/**
 * Play's in-app rating card. Fails quietly, like the update prompt: a debug build, a sideloaded APK
 * and a device without Play have no card, and Play never says whether it showed one.
 */
internal suspend fun Activity.requestStoreRating() {
    val manager = ReviewManagerFactory.create(this)
    runSuspendCatching { manager.launchReview(this, manager.requestReview()) }
        .onFailure { Log.w(TAG, "requestStoreRating: no card — ${it.message}") }
}

private const val TAG = "Loopky/StoreRating"
