package dev.jdtech.jellyfin.export

import android.content.Context
import android.net.Uri
import androidx.work.BackoffPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

enum class ExportPhase {
    /** Nothing was ever exported. */
    NONE,
    /** About to start, or waiting for the server to be there again. */
    WAITING,
    RUNNING,
    DONE,
    STOPPED,
    FAILED,
}

data class ExportState(
    val phase: ExportPhase = ExportPhase.NONE,
    val progress: ExportProgress? = null,
    /** Bytes per second, once it's known. */
    val speed: Long? = null,
    val report: ExportReport? = null,
    val error: String? = null,
) {
    val active: Boolean
        get() = phase == ExportPhase.WAITING || phase == ExportPhase.RUNNING

    /** It didn't get to its end, so it can go on. */
    val unfinished: Boolean
        get() = phase == ExportPhase.STOPPED || phase == ExportPhase.FAILED
}

/** What to export, and to where. */
data class ExportJob(val tree: Uri, val channelIds: List<String>)

/** A folder picked for exports. */
data class ExportDestination(val tree: Uri, val name: String, val freeBytes: Long?)

/**
 * The export of TubeArchivist channels to the phone or a USB drive: what's asked for, kept until
 * it's done, and how far it is. [ChannelExportWorker] does the work.
 */
@Singleton
class ChannelExports @Inject constructor(@ApplicationContext private val context: Context) {
    private val prefs = context.getSharedPreferences("channel_export", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(savedState())
    val state = _state.asStateFlow()

    /** The export asked for last. */
    val job: ExportJob?
        get() {
            val saved =
                prefs.getString(KEY_JOB, null)?.let {
                    try {
                        Json.parseToJsonElement(it) as? JsonObject
                    } catch (_: IllegalArgumentException) {
                        null
                    }
                } ?: return null
            val tree = (saved["tree"] as? JsonPrimitive)?.contentOrNull ?: return null
            val channels = (saved["channels"] as? JsonArray).orEmpty()
            return ExportJob(
                Uri.parse(tree),
                channels.mapNotNull { (it as? JsonPrimitive)?.contentOrNull },
            )
        }

    /** Where exports went last, kept for the next one. */
    val lastTree: Uri?
        get() = prefs.getString(KEY_TREE, null)?.let(Uri::parse)

    fun start(job: ExportJob) {
        val saved = buildJsonObject {
            put("tree", job.tree.toString())
            put("channels", buildJsonArray { job.channelIds.forEach { add(JsonPrimitive(it)) } })
        }
        prefs.edit().putString(KEY_JOB, saved.toString()).apply()
        resume()
    }

    /** Goes on with an export that was stopped or failed. */
    fun resume() {
        set(ExportState(ExportPhase.WAITING))
        WorkManager.getInstance(context)
            .enqueueUniqueWork(
                WORK,
                ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<ChannelExportWorker>()
                    // Without the server, looked for again every so often
                    .setBackoffCriteria(BackoffPolicy.LINEAR, RETRY_SECONDS, TimeUnit.SECONDS)
                    .build(),
            )
    }

    fun stop() {
        WorkManager.getInstance(context).cancelUniqueWork(WORK)
        set(_state.value.copy(phase = ExportPhase.STOPPED, speed = null))
    }

    /** Follows the worker, unless it was stopped meanwhile. */
    internal fun progress(progress: ExportProgress, speed: Long?) = _state.update {
        if (it.active) it.copy(phase = ExportPhase.RUNNING, progress = progress, speed = speed)
        else it
    }

    internal fun set(state: ExportState) {
        _state.value = state
        prefs.edit().putString(KEY_PHASE, state.phase.name).apply()
    }

    // After the app was closed an export goes on by itself, as WorkManager starts it again
    private fun savedState(): ExportState {
        val phase = ExportPhase.entries.firstOrNull { it.name == prefs.getString(KEY_PHASE, null) }
        return when (phase) {
            ExportPhase.WAITING,
            ExportPhase.RUNNING -> ExportState(ExportPhase.WAITING)
            ExportPhase.STOPPED,
            ExportPhase.FAILED -> ExportState(ExportPhase.STOPPED)
            else -> ExportState()
        }
    }

    /**
     * Keeps [tree] for exports, also after a restart, and checks that it can be written to. Throws
     * an [ExportStorageException] when it can't.
     */
    suspend fun use(tree: Uri): ExportDestination =
        withContext(Dispatchers.IO) {
            try {
                context.contentResolver.takePersistableUriPermission(tree, ACCESS)
            } catch (e: SecurityException) {
                throw ExportStorageException(StorageProblem.GONE, e)
            }
            val folder = SafFolder.of(context, tree)
            val free = folder.write(TEST_FILE).use { it.freeBytes }
            folder.delete(TEST_FILE)
            prefs.edit().putString(KEY_TREE, tree.toString()).apply()
            ExportDestination(tree, SafFolder.nameOf(context, tree), free)
        }

    private companion object {
        const val WORK = "channel_export"
        const val RETRY_SECONDS = 30L
        const val KEY_JOB = "job"
        const val KEY_TREE = "tree"
        const val KEY_PHASE = "phase"
        const val TEST_FILE = "export-test$PART_SUFFIX"
        const val ACCESS =
            android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
                android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
    }
}
