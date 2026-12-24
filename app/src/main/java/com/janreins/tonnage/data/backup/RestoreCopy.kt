package com.janreins.tonnage.data.backup

import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.io.IOException

/** What's on the phone couldn't be kept first, so the restore doesn't start. */
class RestoreCopyException(cause: Throwable) : Exception(
    "Tonnage couldn't keep a copy of what's here now, so nothing was changed. Free up some space on the phone and try again.",
    cause,
)

/**
 * Everything a restore is about to replace, as an ordinary backup file in the app's own storage, so
 * the last restore can be undone. There is one copy; the next restore writes over it.
 */
class RestoreCopy(private val file: File) {
    constructor(context: Context) : this(File(context.filesDir, "before-restore.json"))

    /** When the copy was made, or null when there isn't one. */
    fun savedAt(): Long? = file.takeIf { it.isFile }?.lastModified()

    /** Replaces the copy only once [bytes] are completely written. */
    fun save(bytes: ByteArray) {
        val atomic = AtomicFile(file)
        val out = atomic.startWrite()
        try {
            out.write(bytes)
            atomic.finishWrite(out)
        } catch (e: IOException) {
            atomic.failWrite(out)
            throw e
        }
        // finishWrite only logs a failed sync or rename.
        if (file.length() != bytes.size.toLong()) throw IOException("The copy wasn't written completely.")
    }

    fun read(): BackupContents = BackupJson.read(AtomicFile(file).readFully().toString(Charsets.UTF_8))
}

/** Nothing of the user's own in it, so nothing a restore would lose. */
val BackupContents.isEmpty: Boolean
    get() = workouts.isEmpty() && routines.isEmpty() && customExercises.isEmpty() && bodyWeights.isNullOrEmpty()
