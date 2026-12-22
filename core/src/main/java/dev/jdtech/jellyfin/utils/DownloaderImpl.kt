package dev.jdtech.jellyfin.utils

import android.content.Context
import android.os.Environment
import android.os.StatFs
import android.text.format.Formatter
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.database.ServerDatabaseDao
import dev.jdtech.jellyfin.models.FindroidEpisode
import dev.jdtech.jellyfin.models.FindroidItem
import dev.jdtech.jellyfin.models.FindroidMovie
import dev.jdtech.jellyfin.models.FindroidSource
import dev.jdtech.jellyfin.models.FindroidSourceType
import dev.jdtech.jellyfin.models.FindroidSources
import dev.jdtech.jellyfin.models.FindroidTrickplayInfo
import dev.jdtech.jellyfin.models.UiText
import dev.jdtech.jellyfin.models.toFindroidEpisode
import dev.jdtech.jellyfin.models.toFindroidEpisodeDto
import dev.jdtech.jellyfin.models.toFindroidMediaStreamDto
import dev.jdtech.jellyfin.models.toFindroidMovie
import dev.jdtech.jellyfin.models.toFindroidMovieDto
import dev.jdtech.jellyfin.models.toFindroidSeasonDto
import dev.jdtech.jellyfin.models.toFindroidSegmentsDto
import dev.jdtech.jellyfin.models.toFindroidShowDto
import dev.jdtech.jellyfin.models.toFindroidSource
import dev.jdtech.jellyfin.models.toFindroidSourceDto
import dev.jdtech.jellyfin.models.toFindroidTrickplayInfoDto
import dev.jdtech.jellyfin.models.toFindroidUserDataDto
import dev.jdtech.jellyfin.repository.JellyfinRepository
import dev.jdtech.jellyfin.repository.MediaChanges
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.tubearchivist.TaOfflineStore
import dev.jdtech.jellyfin.work.ImagesDownloaderWorker
import dev.jdtech.jellyfin.work.MediaDownloadQueue
import dev.jdtech.jellyfin.work.MediaDownloadWorker
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.ceil
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import timber.log.Timber

class DownloaderImpl(
    private val context: Context,
    private val database: ServerDatabaseDao,
    private val jellyfinRepository: JellyfinRepository,
    private val appPreferences: AppPreferences,
    private val workManager: WorkManager,
    private val taOfflineStore: TaOfflineStore,
) : Downloader {
    // Preparing a download keeps going when the screen that started it is closed
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // Changed whenever this class changes download state in the database, so observers re-check
    private val changes = MutableStateFlow(0)

    /** Notes a change in download state, for [observeDownload] and for pages listing downloads. */
    private fun changed() {
        changes.update { it + 1 }
        MediaChanges.downloadsChanged()
    }

    private val client =
        OkHttpClient.Builder()
            .addInterceptor(OfflineMode.gate(context))
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .build()

    init {
        // Picks the queue up again if it was left waiting, for example after the app was killed
        scope.launch {
            try {
                MediaDownloadQueue.startNext(context, workManager)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e)
            }
        }
    }

    override suspend fun downloadItem(
        item: FindroidItem,
        sourceId: String,
        storageIndex: Int,
    ): UiText? = scope.async { prepareDownload(item, sourceId, storageIndex) }.await()

    private suspend fun prepareDownload(
        item: FindroidItem,
        sourceId: String,
        storageIndex: Int,
    ): UiText? {
        try {
            val source =
                jellyfinRepository.getMediaSources(item.id, true).first {
                    it.id == sourceId && it.type == FindroidSourceType.REMOTE
                }
            if (source.path.isBlank()) {
                return UiText.StringResource(CoreR.string.downloading_error)
            }
            val segments = jellyfinRepository.getSegments(item.id)
            val trickplayInfo =
                if (item is FindroidSources) {
                    item.trickplayInfo?.get(sourceId)
                } else {
                    null
                }
            val storageLocation = context.getExternalFilesDirs(null).getOrNull(storageIndex)
            if (
                storageLocation == null ||
                    Environment.getExternalStorageState(storageLocation) !=
                        Environment.MEDIA_MOUNTED
            ) {
                return UiText.StringResource(CoreR.string.storage_unavailable)
            }
            val stats = StatFs(storageLocation.path)
            if (stats.availableBytes < source.size) {
                return UiText.StringResource(
                    CoreR.string.not_enough_storage,
                    Formatter.formatFileSize(context, source.size),
                    Formatter.formatFileSize(context, stats.availableBytes),
                )
            }

            val file =
                File(
                    storageLocation,
                    "downloads/${item.id}.${source.id}${MediaDownloadWorker.DOWNLOAD_SUFFIX}",
                )
            file.parentFile?.mkdirs()
            if (file.exists()) {
                file.delete()
            }

            when (item) {
                is FindroidMovie -> {
                    database.insertMovie(
                        item.toFindroidMovieDto(
                            appPreferences.getValue(appPreferences.currentServer)
                        )
                    )
                }
                is FindroidEpisode -> {
                    val show = jellyfinRepository.getShow(item.seriesId)
                    database.insertShow(
                        show.toFindroidShowDto(
                            appPreferences.getValue(appPreferences.currentServer)
                        )
                    )
                    val season = jellyfinRepository.getSeason(item.seasonId)
                    database.insertSeason(season.toFindroidSeasonDto())
                    database.insertEpisode(
                        item.toFindroidEpisodeDto(
                            appPreferences.getValue(appPreferences.currentServer)
                        )
                    )

                    startImagesDownloader(show)
                    startImagesDownloader(season)
                }
            }

            database.insertSource(source.toFindroidSourceDto(item.id, file.path))
            database.insertUserData(item.toFindroidUserDataDto(jellyfinRepository.getUserId()))

            downloadExternalMediaStreams(item, source, storageLocation)

            segments.forEach { database.insertSegment(it.toFindroidSegmentsDto(item.id)) }

            if (trickplayInfo != null) {
                downloadTrickplayData(item.id, sourceId, trickplayInfo)
            }

            startImagesDownloader(item)

            MediaDownloadWorker.clearDownloadState(context, source.id)
            MediaDownloadWorker.saveExpectedBytes(context, source.id, source.size)
            MediaDownloadQueue.add(
                context,
                workManager,
                MediaDownloadQueue.Entry(
                    itemId = item.id,
                    sourceId = source.id,
                    url = source.path,
                    title = item.name,
                    networkType = networkType(),
                ),
            )
            changed()
            if (item is FindroidEpisode) saveTubeArchivistDetails(item)
            return null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.e(e)
            try {
                val source = jellyfinRepository.getMediaSources(item.id).first { it.id == sourceId }
                deleteItem(item, source)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {}
            return if (e.message != null) UiText.DynamicString(e.message!!)
            else UiText.StringResource(CoreR.string.unknown_error)
        }
    }

    /** Keeps TubeArchivist's description, comments and SponsorBlock segments for offline use. */
    private fun saveTubeArchivistDetails(item: FindroidEpisode) {
        scope.launch {
            try {
                taOfflineStore.saveForDownload(item.id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "Could not save TubeArchivist details")
            }
        }
    }

    override suspend fun pauseDownload(item: FindroidItem) {
        withContext(Dispatchers.IO) {
            // A running download goes back to the front of the queue as paused, so the queue
            // waits for it instead of starting the next one. Its address is fetched again on
            // resume, so none is stored here.
            val partial =
                database.getSources(item.id).firstOrNull {
                    it.path.endsWith(MediaDownloadWorker.DOWNLOAD_SUFFIX)
                }
            val running = partial?.let {
                MediaDownloadQueue.Entry(
                    itemId = item.id,
                    sourceId = it.id,
                    url = "",
                    title = item.name,
                    networkType = networkType(),
                )
            }
            // Marked as paused first, so the stopping worker doesn't start the next download
            MediaDownloadQueue.pause(context, item.id, running)
            cancelMediaDownload(item.id)
            changed()
        }
    }

    /** Cancels the worker and waits until WorkManager has stored that, so observers see it. */
    private suspend fun cancelMediaDownload(itemId: UUID) {
        val name = MediaDownloadWorker.uniqueWorkName(itemId)
        MediaDownloadQueue.stoppingOnPurpose(itemId)
        workManager.cancelUniqueWork(name)
        withTimeoutOrNull(STATE_WAIT_MS) {
            workManager.getWorkInfosForUniqueWorkFlow(name).first { infos ->
                infos.all { it.state.isFinished }
            }
        }
    }

    override suspend fun resumeDownload(item: FindroidItem): UiText? =
        withContext(Dispatchers.IO) {
            // Already downloading, waiting for the network, or waiting in the queue
            val hasActiveWork =
                workManager
                    .getWorkInfosForUniqueWorkFlow(MediaDownloadWorker.uniqueWorkName(item.id))
                    .first()
                    .any { !it.state.isFinished }
            // Waiting in the queue and not paused: it starts by itself when its turn comes
            val queued = MediaDownloadQueue.entry(context, item.id)
            if (hasActiveWork || (queued != null && !queued.paused)) {
                return@withContext null
            }

            val partial =
                database.getSources(item.id).firstOrNull {
                    it.path.endsWith(MediaDownloadWorker.DOWNLOAD_SUFFIX)
                } ?: return@withContext UiText.StringResource(CoreR.string.downloading_error)

            // Ask the server for a fresh address, so an expired login doesn't block the download
            val url = freshUrl(item.id, partial.id)
            if (url.isNullOrBlank()) {
                return@withContext UiText.StringResource(
                    CoreR.string.download_error_server_unreachable
                )
            }

            MediaDownloadWorker.resetFailures(context, partial.id)
            // A paused download in the queue continues from its place; anything else, like a
            // failed one, is added again
            val resumedInPlace =
                queued != null &&
                    MediaDownloadQueue.resume(context, workManager, item.id, url, networkType())
            if (!resumedInPlace) {
                MediaDownloadQueue.add(
                    context,
                    workManager,
                    MediaDownloadQueue.Entry(
                        itemId = item.id,
                        sourceId = partial.id,
                        url = url,
                        title = item.name,
                        networkType = networkType(),
                    ),
                )
            }
            changed()
            null
        }

    override suspend fun cancelDownload(item: FindroidItem) {
        withContext(Dispatchers.IO) {
            cancelMediaDownload(item.id)
            val source = database.getSources(item.id).firstOrNull()?.toFindroidSource(database)
            if (source != null) {
                deleteItem(item, source)
            } else {
                changed()
            }
        }
    }

    override suspend fun deleteItem(item: FindroidItem, source: FindroidSource) {
        withContext(Dispatchers.IO) { deleteItemFiles(item, source) }
    }

    override suspend fun deleteDownload(itemId: UUID): Boolean =
        scope
            .async {
                val source =
                    database
                        .getSources(itemId)
                        .firstOrNull { it.type == FindroidSourceType.LOCAL }
                        ?.toFindroidSource(database) ?: return@async false
                val userId = jellyfinRepository.getUserId()
                val item: FindroidItem =
                    try {
                        database.getEpisode(itemId).toFindroidEpisode(database, userId)
                    } catch (e: Exception) {
                        try {
                            database.getMovie(itemId).toFindroidMovie(database, userId)
                        } catch (e: Exception) {
                            Timber.w(e, "The download of $itemId is neither a movie nor an episode")
                            return@async false
                        }
                    }
                deleteItemFiles(item, source)
                true
            }
            .await()

    override suspend fun isDownloaded(itemId: UUID): Boolean =
        withContext(Dispatchers.IO) {
            database.getSources(itemId).any { it.type == FindroidSourceType.LOCAL }
        }

    private val forgetting = AtomicBoolean(false)

    override fun forgetMissingFiles() {
        if (!forgetting.compareAndSet(false, true)) return
        scope.launch {
            try {
                val ids = database.getMovies().map { it.id } + database.getEpisodes().map { it.id }
                for (id in ids) {
                    val local =
                        database.getSources(id).filter { it.type == FindroidSourceType.LOCAL }
                    // Downloading or paused downloads are left to the downloader
                    if (
                        local.isEmpty() ||
                            local.any { it.path.endsWith(MediaDownloadWorker.DOWNLOAD_SUFFIX) }
                    ) {
                        continue
                    }
                    if (local.all { fileGone(File(it.path)) }) {
                        Timber.i("The file of the download $id is gone, forgetting the download")
                        deleteDownload(id)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "Could not check downloads for missing files")
            } finally {
                forgetting.set(false)
            }
        }
    }

    /**
     * Whether [file] was deleted, as opposed to being on storage that isn't there now, such as a
     * memory card taken out, where it may come back.
     */
    private fun fileGone(file: File): Boolean {
        if (file.exists()) return false
        val internal = file.path.startsWith(context.filesDir.path)
        val mounted =
            try {
                Environment.getExternalStorageState(file) == Environment.MEDIA_MOUNTED
            } catch (e: Exception) {
                false
            }
        return internal || mounted
    }

    private suspend fun deleteItemFiles(item: FindroidItem, source: FindroidSource) {
        MediaDownloadQueue.remove(context, item.id)
        taOfflineStore.delete(item.id)
        cancelMediaDownload(item.id)

        when (item) {
            is FindroidMovie -> {
                database.deleteMovie(item.id)
            }
            is FindroidEpisode -> {
                database.deleteEpisode(item.id)
                val remainingEpisodes = database.getEpisodesBySeasonId(item.seasonId)
                if (remainingEpisodes.isEmpty()) {
                    database.deleteSeason(item.seasonId)
                    database.deleteUserData(item.seasonId)
                    File(context.filesDir, "trickplay/${item.seasonId}").deleteRecursively()
                    File(context.filesDir, "images/${item.seasonId}").deleteRecursively()
                    val remainingSeasons = database.getSeasonsByShowId(item.seriesId)
                    if (remainingSeasons.isEmpty()) {
                        database.deleteShow(item.seriesId)
                        database.deleteUserData(item.seriesId)
                        File(context.filesDir, "trickplay/${item.seriesId}").deleteRecursively()
                        File(context.filesDir, "images/${item.seriesId}").deleteRecursively()
                    }
                }
            }
        }

        database.deleteSource(source.id)
        File(source.path).delete()
        MediaDownloadWorker.clearDownloadState(context, source.id)

        val mediaStreams = database.getMediaStreamsBySourceId(source.id)
        for (mediaStream in mediaStreams) {
            File(mediaStream.path).delete()
        }
        database.deleteMediaStreamsBySourceId(source.id)

        database.deleteUserData(item.id)

        File(context.filesDir, "trickplay/${item.id}").deleteRecursively()
        File(context.filesDir, "images/${item.id}").deleteRecursively()

        changed()
        MediaDownloadQueue.startNext(context, workManager)
    }

    /** Asks the server for a current download address of a source, or null if that fails. */
    private suspend fun freshUrl(itemId: UUID, sourceId: String): String? =
        try {
            jellyfinRepository
                .getMediaSources(itemId, true)
                .firstOrNull { it.type == FindroidSourceType.REMOTE && it.id == sourceId }
                ?.path
                ?.takeIf { it.isNotBlank() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.e(e)
            null
        }

    /** The partly downloaded source of an item, or null if it has none. */
    private suspend fun partialSource(itemId: UUID) =
        database.getSources(itemId).firstOrNull {
            it.path.endsWith(MediaDownloadWorker.DOWNLOAD_SUFFIX)
        }

    override suspend fun startNow(
        item: FindroidItem,
        interrupted: FindroidItem?,
        order: List<UUID>,
    ) {
        withContext(Dispatchers.IO) {
            val partial = partialSource(item.id) ?: return@withContext
            // Without an address for the new download, the running one keeps going
            val url = freshUrl(item.id, partial.id) ?: return@withContext

            // The running download goes back in the queue where the user put it, keeping what it
            // already has. If no address can be found for it, it waits there as paused.
            val interruptedEntry = interrupted?.let { running ->
                val runningPartial = partialSource(running.id) ?: return@let null
                val runningUrl = freshUrl(running.id, runningPartial.id)
                MediaDownloadQueue.Entry(
                    itemId = running.id,
                    sourceId = runningPartial.id,
                    url = runningUrl.orEmpty(),
                    title = running.name,
                    networkType = networkType(),
                    paused = runningUrl == null,
                )
            }
            if (interrupted != null) cancelMediaDownload(interrupted.id)

            MediaDownloadQueue.startNow(
                context,
                workManager,
                item.id,
                url,
                networkType(),
                interruptedEntry,
                order,
            )
            changed()
        }
    }

    override fun queuedItemIds(): List<UUID> = MediaDownloadQueue.queuedItemIds(context)

    override suspend fun reorderQueue(items: List<FindroidItem>) {
        withContext(Dispatchers.IO) {
            // Paused downloads outside the queue (from older versions) join it, still paused,
            // where they were put
            for (item in items) {
                if (MediaDownloadQueue.entry(context, item.id) != null) continue
                val partial = partialSource(item.id) ?: continue
                val hasActiveWork =
                    workManager
                        .getWorkInfosForUniqueWorkFlow(MediaDownloadWorker.uniqueWorkName(item.id))
                        .first()
                        .any { !it.state.isFinished }
                if (hasActiveWork) continue
                MediaDownloadQueue.pause(
                    context,
                    item.id,
                    MediaDownloadQueue.Entry(
                        itemId = item.id,
                        sourceId = partial.id,
                        url = "",
                        title = item.name,
                        networkType = networkType(),
                    ),
                )
            }
            MediaDownloadQueue.reorder(context, items.map { it.id })
            // Moving a download in front of a paused one that was holding the queue starts it
            MediaDownloadQueue.startNext(context, workManager)
        }
    }

    override fun observeDownload(itemId: UUID): Flow<DownloadInfo> =
        combine(
                workManager.getWorkInfosForUniqueWorkFlow(
                    MediaDownloadWorker.uniqueWorkName(itemId)
                ),
                changes,
                MediaDownloadQueue.changes,
            ) { workInfos, _, _ ->
                workInfos.firstOrNull { !it.state.isFinished } ?: workInfos.lastOrNull()
            }
            .map { workInfo -> toDownloadInfo(itemId, workInfo) }
            // Queue and download changes elsewhere often leave this one as it was
            .distinctUntilChanged()
            .flowOn(Dispatchers.IO)

    private suspend fun toDownloadInfo(itemId: UUID, workInfo: WorkInfo?): DownloadInfo {
        val state = workInfo?.state

        if (workInfo != null && state == WorkInfo.State.RUNNING) {
            val downloaded = workInfo.progress.getLong(MediaDownloadWorker.PROGRESS_DOWNLOADED, -1L)
            val total = workInfo.progress.getLong(MediaDownloadWorker.PROGRESS_TOTAL, -1L)
            if (downloaded >= 0) {
                return DownloadInfo(
                    status = DownloadStatus.RUNNING,
                    progress = progressOf(downloaded, total),
                    canResume = true,
                    bytesPerSecond =
                        workInfo.progress.getLong(MediaDownloadWorker.PROGRESS_SPEED, -1L),
                )
            }
        }

        val sources = database.getSources(itemId)
        val partial = sources.firstOrNull { it.path.endsWith(MediaDownloadWorker.DOWNLOAD_SUFFIX) }
        if (partial == null) {
            // A finished download's work is kept after the download is deleted, such as from the
            // question after watching it, so it only counts while its file is kept too
            val kept = sources.any { it.type == FindroidSourceType.LOCAL }
            return if (state == WorkInfo.State.SUCCEEDED && kept) {
                DownloadInfo(status = DownloadStatus.SUCCESSFUL, progress = 1f)
            } else {
                DownloadInfo(status = DownloadStatus.NONE)
            }
        }

        val progress =
            progressOf(
                File(partial.path).length(),
                MediaDownloadWorker.getExpectedBytes(context, partial.id),
            )
        val queueEntry = MediaDownloadQueue.entry(context, itemId)
        return when {
            state == WorkInfo.State.RUNNING ->
                DownloadInfo(DownloadStatus.RUNNING, progress = progress, canResume = true)
            // Waiting for the network, or for a retry after a connection problem
            state == WorkInfo.State.ENQUEUED || state == WorkInfo.State.BLOCKED ->
                DownloadInfo(DownloadStatus.PENDING, progress = progress, canResume = true)
            queueEntry?.paused == true ->
                DownloadInfo(DownloadStatus.PAUSED, progress = progress, canResume = true)
            queueEntry != null ->
                DownloadInfo(DownloadStatus.QUEUED, progress = progress, canResume = true)
            state == WorkInfo.State.FAILED ->
                DownloadInfo(
                    status = DownloadStatus.FAILED,
                    progress = progress,
                    errorText =
                        workInfo
                            ?.outputData
                            ?.let { MediaDownloadWorker.errorMessage(it) }
                            ?.let { UiText.DynamicString(it) },
                    canResume = true,
                )
            else -> DownloadInfo(DownloadStatus.PAUSED, progress = progress, canResume = true)
        }
    }

    private fun progressOf(downloaded: Long, total: Long): Float =
        if (total > 0) (downloaded.toFloat() / total).coerceIn(0f, 1f) else 0f

    private fun networkType(): NetworkType =
        when {
            !appPreferences.getValue(appPreferences.downloadOverMobileData) -> NetworkType.UNMETERED
            !appPreferences.getValue(appPreferences.downloadWhenRoaming) -> NetworkType.NOT_ROAMING
            // No constraint: the worker retries by itself when the server can't be reached
            else -> NetworkType.NOT_REQUIRED
        }

    companion object {
        private const val STATE_WAIT_MS = 2000L
    }

    /**
     * Subtitle files are small, so they are downloaded right away. A subtitle that fails is skipped
     * instead of failing the whole download.
     */
    private suspend fun downloadExternalMediaStreams(
        item: FindroidItem,
        source: FindroidSource,
        storageLocation: File,
    ) {
        for (mediaStream in source.mediaStreams.filter { it.isExternal }) {
            val url = mediaStream.path
            if (url.isNullOrBlank()) continue
            val id = UUID.randomUUID()
            val file = File(storageLocation, "downloads/${item.id}.${source.id}.$id")
            val downloaded = withContext(Dispatchers.IO) { downloadSmallFile(url, file) }
            if (downloaded) {
                database.insertMediaStream(
                    mediaStream.toFindroidMediaStreamDto(id, source.id, file.path)
                )
            }
        }
    }

    private fun downloadSmallFile(url: String, file: File): Boolean {
        val temp = File(file.path + MediaDownloadWorker.DOWNLOAD_SUFFIX)
        try {
            val request = Request.Builder().url(url).build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    Timber.w("Failed to download ${file.name}: HTTP ${response.code}")
                    return false
                }
                temp.outputStream().use { output ->
                    response.body.byteStream().use { input -> input.copyTo(output) }
                }
            }
            if (file.exists()) {
                file.delete()
            }
            return temp.renameTo(file)
        } catch (e: IOException) {
            Timber.e(e)
            temp.delete()
            return false
        } catch (e: IllegalArgumentException) {
            Timber.e(e)
            temp.delete()
            return false
        }
    }

    private suspend fun downloadTrickplayData(
        itemId: UUID,
        sourceId: String,
        trickplayInfo: FindroidTrickplayInfo,
    ) {
        val maxIndex =
            ceil(
                    trickplayInfo.thumbnailCount
                        .toDouble()
                        .div(trickplayInfo.tileWidth * trickplayInfo.tileHeight)
                )
                .toInt()
        val byteArrays = mutableListOf<ByteArray>()
        // The sheets are numbered from 0, so the last one is one below their number
        for (i in 0 until maxIndex) {
            jellyfinRepository.getTrickplayData(itemId, trickplayInfo.width, i)?.let { byteArray ->
                byteArrays.add(byteArray)
            }
        }
        saveTrickplayData(itemId, sourceId, trickplayInfo, byteArrays)
    }

    private suspend fun saveTrickplayData(
        itemId: UUID,
        sourceId: String,
        trickplayInfo: FindroidTrickplayInfo,
        byteArrays: List<ByteArray>,
    ) {
        val basePath = "trickplay/$itemId/$sourceId"
        database.insertTrickplayInfo(trickplayInfo.toFindroidTrickplayInfoDto(sourceId))
        File(context.filesDir, basePath).mkdirs()
        for ((i, byteArray) in byteArrays.withIndex()) {
            val file = File(context.filesDir, "$basePath/$i")
            file.writeBytes(byteArray)
        }
    }

    private fun startImagesDownloader(item: FindroidItem) {
        val downloadImagesRequest =
            OneTimeWorkRequestBuilder<ImagesDownloaderWorker>()
                .setInputData(workDataOf(ImagesDownloaderWorker.KEY_ITEM_ID to item.id.toString()))
                .build()

        workManager.enqueue(downloadImagesRequest)
    }
}
