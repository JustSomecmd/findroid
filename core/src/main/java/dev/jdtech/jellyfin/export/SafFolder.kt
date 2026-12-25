package dev.jdtech.jellyfin.export

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.os.storage.StorageManager
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import java.io.FileOutputStream
import java.io.InputStream
import timber.log.Timber

/**
 * A folder the user picked with Android's file picker, on the phone or a USB drive, or one inside
 * it. What's in it is read once and kept, as asking for every file is slow with thousands of them.
 */
class SafFolder
private constructor(
    private val context: Context,
    private val tree: Uri,
    private val documentId: String,
) : ExportFolder {
    private class Child(val documentId: String, val size: Long, val isFolder: Boolean)

    private val resolver = context.contentResolver
    private val children: MutableMap<String, Child> by lazy { storage { readChildren() } }

    private fun uri(id: String) = DocumentsContract.buildDocumentUriUsingTree(tree, id)

    private fun readChildren(): MutableMap<String, Child> {
        val found = HashMap<String, Child>()
        val cursor =
            resolver.query(
                DocumentsContract.buildChildDocumentsUriUsingTree(tree, documentId),
                arrayOf(
                    Document.COLUMN_DOCUMENT_ID,
                    Document.COLUMN_DISPLAY_NAME,
                    Document.COLUMN_SIZE,
                    Document.COLUMN_MIME_TYPE,
                ),
                null,
                null,
                null,
            ) ?: throw ExportStorageException(StorageProblem.GONE)
        cursor.use {
            while (it.moveToNext()) {
                found[it.getString(1).orEmpty()] =
                    Child(
                        documentId = it.getString(0),
                        size = it.getLong(2),
                        isFolder = it.getString(3) == Document.MIME_TYPE_DIR,
                    )
            }
        }
        return found
    }

    private fun create(name: String, type: String): String {
        val made =
            DocumentsContract.createDocument(resolver, uri(documentId), type, name)
                ?: throw ExportStorageException(StorageProblem.GONE)
        return DocumentsContract.getDocumentId(made)
    }

    override fun size(name: String): Long? = children[name]?.takeIf { !it.isFolder }?.size

    override fun folder(name: String): ExportFolder = storage {
        val id =
            children[name]?.takeIf { it.isFolder }?.documentId
                ?: create(name, Document.MIME_TYPE_DIR).also { children[name] = Child(it, 0, true) }
        SafFolder(context, tree, id)
    }

    override fun read(name: String): InputStream? = storage {
        children[name]
            ?.takeIf { !it.isFolder }
            ?.let { resolver.openInputStream(uri(it.documentId)) }
    }

    override fun write(name: String, from: Long): ExportOutput = storage {
        val id = children[name]?.documentId ?: create(name, ANY_TYPE)
        val file =
            resolver.openFileDescriptor(uri(id), if (from > 0) "rw" else "rwt")
                ?: throw ExportStorageException(StorageProblem.GONE)
        SafOutput(file, from) { size -> children[name] = Child(id, size, false) }
    }

    override fun rename(from: String, to: String) {
        delete(to)
        storage {
            val child = children[from] ?: throw ExportStorageException(StorageProblem.GONE)
            // The address changes with the name, on storage that has the name in it
            val renamed = DocumentsContract.renameDocument(resolver, uri(child.documentId), to)
            val id = renamed?.let { DocumentsContract.getDocumentId(it) } ?: child.documentId
            children.remove(from)
            children[to] = Child(id, child.size, child.isFolder)
        }
    }

    override fun delete(name: String) = storage {
        children[name]?.let {
            DocumentsContract.deleteDocument(resolver, uri(it.documentId))
            children.remove(name)
        }
        Unit
    }

    private class SafOutput(
        private val file: ParcelFileDescriptor,
        from: Long,
        private val onClosed: (size: Long) -> Unit,
    ) : ExportOutput() {
        private val out = FileOutputStream(file.fileDescriptor)
        private var size = from
        private var closed = false

        init {
            storage {
                try {
                    if (from > 0) out.channel.truncate(from).position(from)
                } catch (e: Exception) {
                    file.close()
                    throw e
                }
            }
        }

        override val freeBytes: Long?
            get() =
                try {
                    Os.fstatvfs(file.fileDescriptor).let { it.f_bavail * it.f_frsize }
                } catch (e: ErrnoException) {
                    Timber.w(e, "The storage doesn't say how much is free")
                    null
                }

        override fun write(b: Int) = write(byteArrayOf(b.toByte()))

        override fun write(b: ByteArray, off: Int, len: Int) = storage {
            out.write(b, off, len)
            size += len
        }

        override fun flush() = storage { out.flush() }

        override fun sync() = storage { file.fileDescriptor.sync() }

        override fun close() {
            if (closed) return
            closed = true
            try {
                storage {
                    out.close()
                    file.close()
                }
            } finally {
                onClosed(size)
            }
        }
    }

    companion object {
        /** A type that has Android keep names as they're given, rather than add an ending. */
        private const val ANY_TYPE = "application/octet-stream"

        /** The folder behind [tree], as the file picker gave it. */
        fun of(context: Context, tree: Uri): SafFolder = storage {
            SafFolder(context, tree, DocumentsContract.getTreeDocumentId(tree))
        }

        /** What to call [tree]: its storage and the folder on it, such as USB drive · Backup. */
        fun nameOf(context: Context, tree: Uri): String {
            val id = DocumentsContract.getTreeDocumentId(tree)
            val volume = id.substringBefore(':', "")
            val path = id.substringAfter(':')
            val storage =
                context.getSystemService(StorageManager::class.java).storageVolumes.firstOrNull {
                    if (volume == "primary") it.isPrimary
                    else volume.isNotEmpty() && it.uuid.equals(volume, ignoreCase = true)
                }
            return listOfNotNull(
                    storage?.getDescription(context),
                    path.takeIf { it.isNotEmpty() },
                )
                .joinToString(" · ")
                .ifEmpty { id }
        }

        /** Runs [block], with whatever the storage throws as an [ExportStorageException]. */
        private inline fun <T> storage(block: () -> T): T =
            try {
                block()
            } catch (e: ExportStorageException) {
                throw e
            } catch (e: Exception) {
                val errno =
                    generateSequence<Throwable>(e) { it.cause }
                        .filterIsInstance<ErrnoException>()
                        .firstOrNull()
                        ?.errno
                throw ExportStorageException(
                    when (errno) {
                        OsConstants.ENOSPC,
                        OsConstants.EDQUOT -> StorageProblem.FULL
                        OsConstants.EFBIG -> StorageProblem.TOO_LARGE
                        else -> StorageProblem.GONE
                    },
                    e,
                )
            }
    }
}
