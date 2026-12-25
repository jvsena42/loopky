package com.github.jvsena42.loopky.car

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.ParcelFileDescriptor
import com.github.jvsena42.loopky.BuildConfig
import java.io.File
import java.io.FileNotFoundException

/**
 * Hands a car the deck covers [DriveCovers] has already prepared, because a car takes pictures only
 * by address and cannot read a homeserver. Exported for the same reason the media service is, and
 * answers the same callers. It serves finished files and never fetches one: a request from outside
 * must not be able to put this phone's network to work.
 */
class DriveCoverProvider : ContentProvider() {
    private val callers by lazy { DriveCallers(requireNotNull(context)) }

    override fun onCreate(): Boolean = true

    override fun getType(uri: Uri): String = MIME

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val context = requireNotNull(context)
        if (mode != "r" || !callers.isAllowed(Binder.getCallingUid(), callingPackage.orEmpty())) {
            throw SecurityException("Not a car")
        }
        // The name is matched whole, so no path can be walked out of the directory with it.
        val name = uri.lastPathSegment?.takeIf { FILE_NAME.matches(it) } ?: throw FileNotFoundException()
        return ParcelFileDescriptor.open(File(directoryOf(context), name), ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun query(
        uri: Uri,
        projection: Array<String>?,
        selection: String?,
        selectionArgs: Array<String>?,
        sortOrder: String?,
    ): Cursor? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<String>?): Int = 0

    companion object {
        private const val AUTHORITY = "${BuildConfig.APPLICATION_ID}.drivecovers"
        private const val MIME = "image/jpeg"
        private val FILE_NAME = Regex("[0-9a-f]{64}\\.jpg")

        fun directoryOf(context: Context): File = File(context.cacheDir, "drive-covers")

        fun uriOf(fileName: String): Uri = Uri.parse("content://$AUTHORITY/$fileName")
    }
}
