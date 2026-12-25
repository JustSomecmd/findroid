package dev.jdtech.jellyfin.export

import java.io.InputStream
import java.io.OutputStream

/** What went wrong with the storage an export is written to. */
enum class StorageProblem {
    /** Taken out, or no longer allowed to be written to. */
    GONE,
    FULL,
    /** The file is larger than the storage's file system takes, as with 4 GB on FAT32. */
    TOO_LARGE,
}

/** Reading or writing the export itself failed, rather than the server's side of it. */
class ExportStorageException(val problem: StorageProblem, cause: Throwable? = null) :
    Exception(cause?.message ?: problem.name, cause)

/**
 * A folder of the export, wherever it is. Names are of files and folders directly in it. Everything
 * here throws an [ExportStorageException] when the storage fails.
 */
interface ExportFolder {
    /** The size of the file [name], or null when there's none. */
    fun size(name: String): Long?

    /** The folder [name] in this one, made when it isn't there. */
    fun folder(name: String): ExportFolder

    fun read(name: String): InputStream?

    /** Writes the file [name], from the start or after its first [from] bytes. */
    fun write(name: String, from: Long = 0L): ExportOutput

    /** Gives the file [from] the name [to], in place of a file that has it. */
    fun rename(from: String, to: String)

    fun delete(name: String)
}

abstract class ExportOutput : OutputStream() {
    /** How much still fits on the storage, or null when it doesn't say. */
    abstract val freeBytes: Long?

    /** Waits for what was written to be on the storage, which may be unplugged next. */
    abstract fun sync()
}

/** Files are written under this ending and renamed once they're whole. */
const val PART_SUFFIX = ".part"

/** Writes the whole file [name], which only takes the old one's place once it's complete. */
inline fun ExportFolder.writeWhole(name: String, content: (OutputStream) -> Unit) {
    val part = name + PART_SUFFIX
    write(part).use { out ->
        val buffered = out.buffered()
        content(buffered)
        buffered.flush()
        out.sync()
    }
    rename(part, name)
}

fun ExportFolder.writeText(name: String, text: String) =
    writeWhole(name) { it.write(text.encodeToByteArray()) }
