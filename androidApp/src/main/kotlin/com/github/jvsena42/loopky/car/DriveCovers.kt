package com.github.jvsena42.loopky.car

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.icu.text.BreakIterator
import android.net.Uri
import androidx.core.graphics.createBitmap
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.size.Scale
import coil3.toBitmap
import com.github.jvsena42.loopky.data.repository.MediaRepository
import com.github.jvsena42.loopky.domain.model.MediaRef
import com.github.jvsena42.loopky.presentation.drive.DriveCover
import com.github.jvsena42.loopky.util.Log
import com.github.jvsena42.loopky.util.runSuspendCatching
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.security.MessageDigest
import kotlin.time.Duration.Companion.seconds

/**
 * Deck covers as small files a car can be pointed at through [DriveCoverProvider]. A file is named
 * by what it pictures, so a deck that changes its cover gets a new address and no car shows the old
 * one from its cache. To be used from [scope]'s single thread.
 */
@Suppress("TooManyFunctions")
class DriveCovers(
    private val context: Context,
    private val scope: CoroutineScope,
    private val mediaRepository: MediaRepository,
) {
    private val directory = DriveCoverProvider.directoryOf(context)

    /** Starting with what the last drive left. */
    private val ready = directory.list().orEmpty().toMutableSet()
    private val loading = mutableMapOf<String, Deferred<Boolean>>()
    private val downloads = Semaphore(PARALLEL_DOWNLOADS)

    /** The best picture of [cover] at hand, or null when there is none yet. */
    fun uriOf(cover: DriveCover?): Uri? = cover
        ?.let { listOfNotNull(it.imageFile(), it.emojiFile()) }
        ?.firstOrNull { it in ready }
        ?.let(DriveCoverProvider::uriOf)

    /** Gets [covers] ready, and says whether any of them is new. One that fails is left out. */
    @OptIn(ExperimentalCoroutinesApi::class)
    suspend fun prepare(covers: List<DriveCover>): Boolean {
        val jobs = covers.flatMap { cover ->
            listOfNotNull(
                cover.emojiFile()?.let { file -> load(file) { drawEmoji(requireNotNull(cover.emoji)) } },
                cover.imageFile()?.let { file -> load(file) { fetch(cover, requireNotNull(cover.image)) } },
            )
        }
        // Joined rather than awaited: [clear] cancels them, and that is not the caller's failure.
        jobs.joinAll()
        return jobs.any { !it.isCancelled && it.getCompleted() }
    }

    /** Drops every picture but those of [covers]. */
    fun keepOnly(covers: List<DriveCover>) {
        val wanted = covers.flatMap { listOfNotNull(it.imageFile(), it.emojiFile()) }.toSet()
        ready.filter { it !in wanted }.forEach(::delete)
    }

    fun clear() {
        loading.values.forEach { it.cancel() }
        loading.clear()
        ready.clear()
        // Not only what is [ready]: a cover being saved just now may land without being listed.
        directory.listFiles()?.forEach { it.delete() }
    }

    private fun delete(file: String) {
        ready -= file
        File(directory, file).delete()
    }

    /** Null when [file] is ready already. */
    private fun load(file: String, picture: suspend () -> Bitmap): Deferred<Boolean>? {
        // The system may empty the cache under a running app.
        if (file in ready && File(directory, file).exists()) return null
        return loading.getOrPut(file) {
            scope.async {
                try {
                    val isSaved = runSuspendCatching { save(picture(), file) }
                        .onFailure { Log.w(TAG, "load: FAILED — ${it.message}") }.isSuccess
                    if (isSaved) ready += file
                    isSaved
                } finally {
                    if (loading[file] === coroutineContext[Job]) loading -= file
                }
            }
        }
    }

    private suspend fun save(picture: Bitmap, file: String) = withContext(Dispatchers.IO) {
        directory.mkdirs()
        // Renamed into place, so the provider never opens half a picture.
        val unfinished = File.createTempFile("cover", null, directory)
        try {
            unfinished.outputStream().use { picture.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, it) }
            // Not after a sign-out has emptied the directory.
            ensureActive()
            check(unfinished.renameTo(File(directory, file))) { "Could not move the cover into place" }
        } finally {
            unfinished.delete()
        }
    }

    /** Timed from its turn, or the end of a long list would run out of time in the queue. */
    private suspend fun fetch(cover: DriveCover, image: MediaRef.Image): Bitmap = downloads.withPermit {
        checkNotNull(withTimeoutOrNull(LOADING_TIMEOUT) { download(cover, image) }) { "Timed out" }
    }

    private suspend fun download(cover: DriveCover, image: MediaRef.Image): Bitmap {
        val url = image.url
        // The address comes from the deck's author, and Coil would open a file on this phone too.
        require(url == null || url.startsWith("https://")) { "Not a web address" }
        val source = url ?: mediaRepository.get(cover.authorPubky, cover.deckId, image).getOrThrow()
        val request = ImageRequest.Builder(context)
            .data(source)
            .size(SIZE_PX)
            .scale(Scale.FILL)
            .allowHardware(false)
            .build()
        val result = SingletonImageLoader.get(context).execute(request)
        val picture = checkNotNull(result as? SuccessResult) { "Could not load the cover" }.image.toBitmap()
        return tile { canvas -> canvas.drawBitmap(picture, picture.centreSquare(), Rect(0, 0, SIZE_PX, SIZE_PX), smooth) }
    }

    /** One character, whatever the author typed: a car must not be made to show a sentence. */
    private suspend fun drawEmoji(emoji: String): Bitmap = tile { canvas ->
        val end = BreakIterator.getCharacterInstance().run {
            setText(emoji)
            next()
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = SIZE_PX * EMOJI_SHARE
            textAlign = Paint.Align.CENTER
            color = EMOJI_INK
        }
        val baseline = (SIZE_PX - paint.ascent() - paint.descent()) / 2
        canvas.drawText(emoji, 0, end, SIZE_PX / 2f, baseline, paint)
    }

    private suspend fun tile(draw: (Canvas) -> Unit): Bitmap = withContext(Dispatchers.Default) {
        createBitmap(SIZE_PX, SIZE_PX).also { bitmap ->
            draw(Canvas(bitmap).apply { drawColor(TILE_COLOR) })
        }
    }

    private fun Bitmap.centreSquare(): Rect {
        val side = minOf(width, height)
        val left = (width - side) / 2
        val top = (height - side) / 2
        return Rect(left, top, left + side, top + side)
    }

    private fun DriveCover.imageFile(): String? = image?.let { fileOf(it.url ?: it.sha256) }

    private fun DriveCover.emojiFile(): String? = emoji?.let { fileOf("emoji:$it") }

    private fun fileOf(key: String): String = MessageDigest.getInstance("SHA-256")
        .digest(key.encodeToByteArray())
        .joinToString("", postfix = ".jpg") { "%02x".format(it) }

    private companion object {
        const val TAG = "Loopky/DriveCovers"
        const val SIZE_PX = 480
        const val JPEG_QUALITY = 85
        const val EMOJI_SHARE = 0.55f

        /** The light palette's `accentPrimarySoft` and ink, as behind a cover on the phone. */
        const val TILE_COLOR = 0xFFFFE8D6.toInt()
        const val EMOJI_INK = 0xFF1A1326.toInt()
        const val PARALLEL_DOWNLOADS = 4
        val LOADING_TIMEOUT = 30.seconds
        val smooth = Paint(Paint.FILTER_BITMAP_FLAG)
    }
}
