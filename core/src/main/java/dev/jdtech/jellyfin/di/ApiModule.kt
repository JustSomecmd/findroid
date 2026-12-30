package dev.jdtech.jellyfin.di

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dev.jdtech.jellyfin.account.ConfigBackup
import dev.jdtech.jellyfin.account.CoordinatorAccount
import dev.jdtech.jellyfin.api.JellyfinApi
import dev.jdtech.jellyfin.coordinator.CoordinatorApi
import dev.jdtech.jellyfin.coordinator.CoordinatorConfig
import dev.jdtech.jellyfin.database.ServerDatabaseDao
import dev.jdtech.jellyfin.held.HeldElsewhere
import dev.jdtech.jellyfin.held.HoldingsReport
import dev.jdtech.jellyfin.jrwi.JrwiApi
import dev.jdtech.jellyfin.jrwi.JrwiConfig
import dev.jdtech.jellyfin.jrwi.JrwiDetailsKeeper
import dev.jdtech.jellyfin.jrwi.JrwiDownloader
import dev.jdtech.jellyfin.jrwi.JrwiDownloads
import dev.jdtech.jellyfin.jrwi.JrwiJellyfinLookup
import dev.jdtech.jellyfin.jrwi.JrwiLibrary
import dev.jdtech.jellyfin.jrwi.JrwiOnPhone
import dev.jdtech.jellyfin.jrwi.JrwiPhoneLibrary
import dev.jdtech.jellyfin.jrwi.JrwiProgressStore
import dev.jdtech.jellyfin.jrwi.JrwiProgressSync
import dev.jdtech.jellyfin.jrwi.JrwiShowNext
import dev.jdtech.jellyfin.jrwi.JrwiTranscripts
import dev.jdtech.jellyfin.links.ServerLinks
import dev.jdtech.jellyfin.lists.CoordinatorLists
import dev.jdtech.jellyfin.lists.CoordinatorPlaylists
import dev.jdtech.jellyfin.net.Connection
import dev.jdtech.jellyfin.playqueue.PlayQueueStore
import dev.jdtech.jellyfin.progress.CoordinatorProgressSync
import dev.jdtech.jellyfin.progress.DownloadMarks
import dev.jdtech.jellyfin.repository.JellyfinRepository
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.streams.ServerStreams
import dev.jdtech.jellyfin.thumbs.JellyfinUserPicture
import dev.jdtech.jellyfin.thumbs.JrwiShowPictures
import dev.jdtech.jellyfin.thumbs.JrwiSiteLook
import dev.jdtech.jellyfin.thumbs.JrwiTaThumbs
import dev.jdtech.jellyfin.thumbs.KeptPictures
import dev.jdtech.jellyfin.thumbs.PictureClient
import dev.jdtech.jellyfin.tubearchivist.CoordinatorPlaylistSessionStore
import dev.jdtech.jellyfin.tubearchivist.JellyfinPlaylistSessionStore
import dev.jdtech.jellyfin.tubearchivist.TaApi
import dev.jdtech.jellyfin.tubearchivist.TaChannelNext
import dev.jdtech.jellyfin.tubearchivist.TaChannelVideos
import dev.jdtech.jellyfin.tubearchivist.TaConfig
import dev.jdtech.jellyfin.tubearchivist.TaEpisodeFinder
import dev.jdtech.jellyfin.tubearchivist.TaJellyfinLookup
import dev.jdtech.jellyfin.tubearchivist.TaLibrary
import dev.jdtech.jellyfin.tubearchivist.TaMarkedSegments
import dev.jdtech.jellyfin.tubearchivist.TaOfflineStore
import dev.jdtech.jellyfin.tubearchivist.TaPhoneLibrary
import dev.jdtech.jellyfin.tubearchivist.TaPlaylistCache
import dev.jdtech.jellyfin.tubearchivist.TaPlaylistRepository
import dev.jdtech.jellyfin.tubearchivist.TaPlaylistSessions
import dev.jdtech.jellyfin.tubearchivist.TaSearch
import dev.jdtech.jellyfin.tubearchivist.TaSeenVideos
import dev.jdtech.jellyfin.tubearchivist.TaSubscriberCounts
import dev.jdtech.jellyfin.tubearchivist.TaTopics
import dev.jdtech.jellyfin.tubearchivist.TaVideoRemover
import dev.jdtech.jellyfin.tubearchivist.TaWatchedMarks
import dev.jdtech.jellyfin.work.JrwiDownloaderImpl
import dev.jdtech.jellyfin.work.JrwiProgressWorker
import dev.jdtech.jellyfin.work.LiveNotifier
import javax.inject.Provider
import javax.inject.Singleton
import kotlinx.coroutines.runBlocking

@Module
@InstallIn(SingletonComponent::class)
object ApiModule {
    @Singleton
    @Provides
    fun provideJellyfinApi(
        @ApplicationContext application: Context,
        appPreferences: AppPreferences,
        database: ServerDatabaseDao,
    ): JellyfinApi {
        val jellyfinApi =
            JellyfinApi.getInstance(
                context = application,
                requestTimeout = appPreferences.getValue(appPreferences.requestTimeout),
                connectTimeout = appPreferences.getValue(appPreferences.connectTimeout),
                socketTimeout = appPreferences.getValue(appPreferences.socketTimeout),
            )

        val serverId = appPreferences.getValue(appPreferences.currentServer) ?: return jellyfinApi

        // Temporary wrapped in runBlocking to support `database.getServerWithAddressAndUser`
        // suspend function.
        // TODO: move this logic somewhere else.
        runBlocking {
            val serverWithAddressAndUser =
                database.getServerWithAddressAndUser(serverId) ?: return@runBlocking jellyfinApi
            val serverAddress = serverWithAddressAndUser.address ?: return@runBlocking jellyfinApi
            val user = serverWithAddressAndUser.user

            jellyfinApi.apply {
                api.update(baseUrl = serverAddress.address, accessToken = user?.accessToken)
                userId = user?.id
            }
        }

        return jellyfinApi
    }

    @Singleton
    @Provides
    fun provideTaVideoRemover(
        @ApplicationContext application: Context,
        taApi: TaApi,
    ): TaVideoRemover = TaVideoRemover(application, taApi)

    @Singleton
    @Provides
    fun provideTaApi(appPreferences: AppPreferences): TaApi =
        TaApi(
            object : TaConfig {
                override val url: String?
                    get() = appPreferences.getValue(appPreferences.tubeArchivistUrl)

                override val token: String?
                    get() = appPreferences.getValue(appPreferences.tubeArchivistToken)

                // Offline mode: none of its requests are sent
                override val online: Boolean
                    get() = !appPreferences.getValue(appPreferences.offlineMode)
            }
        )

    @Singleton
    @Provides
    fun provideTaJellyfinLookup(
        jellyfinApi: JellyfinApi,
        links: ServerLinks,
        appPreferences: AppPreferences,
    ): TaJellyfinLookup =
        TaJellyfinLookup(jellyfinApi, links) {
            !appPreferences.getValue(appPreferences.offlineMode)
        }

    @Singleton
    @Provides
    fun provideJrwiApi(appPreferences: AppPreferences): JrwiApi =
        JrwiApi(
            object : JrwiConfig {
                override val url: String?
                    get() = appPreferences.getValue(appPreferences.jrwiUrl)

                override val token: String?
                    get() = appPreferences.getValue(appPreferences.jrwiToken)

                // Offline mode: none of its requests are sent
                override val online: Boolean
                    get() = !appPreferences.getValue(appPreferences.offlineMode)
            }
        )

    @Singleton
    @Provides
    fun provideCoordinatorApi(appPreferences: AppPreferences): CoordinatorApi =
        CoordinatorApi(
            object : CoordinatorConfig {
                override val url: String?
                    get() = appPreferences.getValue(appPreferences.coordinatorUrl)

                override val token: String?
                    get() = appPreferences.getValue(appPreferences.coordinatorToken)

                // Offline mode: none of its requests are sent
                override val online: Boolean
                    get() = !appPreferences.getValue(appPreferences.offlineMode)
            }
        )

    @Singleton
    @Provides
    fun provideServerStreams(
        @ApplicationContext application: Context,
        coordinatorApi: CoordinatorApi,
        jrwiApi: JrwiApi,
        appPreferences: AppPreferences,
    ): ServerStreams {
        // The last coordinator event handled, per address, to carry on from
        val prefs = application.getSharedPreferences("server_streams", Context.MODE_PRIVATE)
        return ServerStreams(
            coordinatorApi = coordinatorApi,
            jrwiApi = jrwiApi,
            online = { !appPreferences.getValue(appPreferences.offlineMode) },
            lastCoordinatorEvent = { address ->
                prefs.getLong("coordinator:$address", -1L).takeIf { it >= 0 }
            },
            saveCoordinatorEvent = { address, id ->
                prefs.edit().putLong("coordinator:$address", id).apply()
            },
        )
    }

    @Singleton
    @Provides
    fun provideLiveNotifier(
        @ApplicationContext application: Context,
        streams: ServerStreams,
        appPreferences: AppPreferences,
        taApi: TaApi,
        coordinatorApi: CoordinatorApi,
    ): LiveNotifier = LiveNotifier(application, streams, appPreferences, taApi, coordinatorApi)

    @Singleton
    @Provides
    fun provideJrwiTaThumbs(
        @ApplicationContext application: Context,
        taApi: TaApi,
        coordinatorApi: CoordinatorApi,
        appPreferences: AppPreferences,
    ): JrwiTaThumbs = JrwiTaThumbs(application, taApi, coordinatorApi, appPreferences)

    @Singleton
    @Provides
    fun provideJrwiShowPictures(
        @ApplicationContext application: Context,
        jrwiApi: JrwiApi,
        appPreferences: AppPreferences,
    ): JrwiShowPictures = JrwiShowPictures(application, jrwiApi, appPreferences)

    @Singleton
    @Provides
    fun provideJrwiSiteLook(
        @ApplicationContext application: Context,
        jrwiApi: JrwiApi,
        appPreferences: AppPreferences,
    ): JrwiSiteLook = JrwiSiteLook(application, jrwiApi, appPreferences)

    @Singleton
    @Provides
    fun providePictureClient(
        @ApplicationContext application: Context,
        appPreferences: AppPreferences,
    ): PictureClient = PictureClient(application, appPreferences)

    // The pictures of what's downloaded, for when there's no connection
    @Singleton
    @Provides
    fun provideKeptPictures(
        @ApplicationContext application: Context,
        appPreferences: AppPreferences,
        taApi: TaApi,
        jrwiApi: JrwiApi,
        client: PictureClient,
        database: ServerDatabaseDao,
        taOfflineStore: TaOfflineStore,
        taPhone: TaPhoneLibrary,
        jrwiDownloads: JrwiDownloads,
        jrwiTaThumbs: JrwiTaThumbs,
        // Online or offline, as it is at the time
        repository: Provider<JellyfinRepository>,
    ): KeptPictures =
        KeptPictures(
            application,
            appPreferences,
            taApi,
            jrwiApi,
            client,
            database,
            taOfflineStore,
            taPhone,
            jrwiDownloads,
            jrwiTaThumbs,
        ) {
            repository.get()
        }

    @Singleton
    @Provides
    fun provideJellyfinUserPicture(
        @ApplicationContext application: Context,
        jellyfinApi: JellyfinApi,
        appPreferences: AppPreferences,
    ): JellyfinUserPicture = JellyfinUserPicture(application, jellyfinApi, appPreferences)

    @Singleton
    @Provides
    fun provideHeldElsewhere(
        coordinatorApi: CoordinatorApi,
        appPreferences: AppPreferences,
    ): HeldElsewhere = HeldElsewhere(coordinatorApi, appPreferences)

    // Phase 6: what's downloaded, told to the coordinator
    @Singleton
    @Provides
    fun provideHoldingsReport(
        coordinatorApi: CoordinatorApi,
        appPreferences: AppPreferences,
        // Online or offline, as it is at the time
        repository: Provider<JellyfinRepository>,
        jrwiDownloads: JrwiDownloads,
        taOfflineStore: TaOfflineStore,
    ): HoldingsReport =
        HoldingsReport(
            coordinatorApi,
            appPreferences,
            { repository.get() },
            jrwiDownloads,
            taOfflineStore,
        )

    @Singleton
    @Provides
    fun provideJrwiJellyfinLookup(
        jellyfinApi: JellyfinApi,
        links: ServerLinks,
        appPreferences: AppPreferences,
    ): JrwiJellyfinLookup =
        JrwiJellyfinLookup(jellyfinApi, links) {
            !appPreferences.getValue(appPreferences.offlineMode)
        }

    // The coordinator's lists: removed videos and Watch Later (phase 4)
    @Singleton
    @Provides
    fun provideCoordinatorLists(
        coordinatorApi: CoordinatorApi,
        streams: ServerStreams,
    ): CoordinatorLists = CoordinatorLists(coordinatorApi, streams)

    // The coordinator's link table, asked before the app's own lookups (phase 2)
    @Singleton
    @Provides
    fun provideServerLinks(coordinatorApi: CoordinatorApi): ServerLinks =
        ServerLinks(coordinatorApi)

    @Singleton
    @Provides
    fun provideJrwiProgressStore(@ApplicationContext application: Context): JrwiProgressStore =
        JrwiProgressStore(application)

    @Singleton
    @Provides
    fun provideJrwiProgressSync(
        @ApplicationContext application: Context,
        jrwiApi: JrwiApi,
        lookup: JrwiJellyfinLookup,
        links: ServerLinks,
        progressSync: CoordinatorProgressSync,
        taApi: TaApi,
        taOfflineStore: TaOfflineStore,
        store: JrwiProgressStore,
        // Online or offline, as it is at the time
        repository: Provider<JellyfinRepository>,
    ): JrwiProgressSync =
        JrwiProgressSync(
            jrwiApi,
            lookup,
            links,
            progressSync,
            taApi,
            taOfflineStore,
            store,
            sendLater = { JrwiProgressWorker.enqueue(application) },
        ) {
            repository.get()
        }

    @Singleton
    @Provides
    fun provideJrwiDownloads(@ApplicationContext application: Context): JrwiDownloads =
        JrwiDownloads(application)

    // What's on the phone of the JRWI archive, and the one place the pages read its lists from, the
    // archiver's or in offline mode the phone's
    @Singleton
    @Provides
    fun provideJrwiPhoneLibrary(
        downloads: JrwiDownloads,
        progressStore: JrwiProgressStore,
        // Online or offline, as it is at the time
        repository: Provider<JellyfinRepository>,
    ): JrwiPhoneLibrary = JrwiPhoneLibrary(downloads, progressStore) { repository.get() }

    @Singleton
    @Provides
    fun provideJrwiLibrary(jrwiApi: JrwiApi, phone: JrwiPhoneLibrary): JrwiLibrary =
        JrwiLibrary(jrwiApi, phone)

    @Singleton
    @Provides
    fun provideJrwiDetailsKeeper(
        jrwiApi: JrwiApi,
        downloads: JrwiDownloads,
    ): JrwiDetailsKeeper = JrwiDetailsKeeper(jrwiApi, downloads)

    @Singleton
    @Provides
    fun provideJrwiShowNext(
        jrwiApi: JrwiApi,
        jrwiProgress: JrwiProgressSync,
        downloads: JrwiDownloads,
        taApi: TaApi,
        taJellyfinLookup: TaJellyfinLookup,
        taOfflineStore: TaOfflineStore,
        appPreferences: AppPreferences,
    ): JrwiShowNext =
        JrwiShowNext(
            jrwiApi,
            jrwiProgress,
            downloads,
            taApi,
            taJellyfinLookup,
            taOfflineStore,
            appPreferences,
        )

    @Singleton
    @Provides
    fun provideJrwiTranscripts(jrwiApi: JrwiApi, downloads: JrwiDownloads): JrwiTranscripts =
        JrwiTranscripts(jrwiApi, downloads)

    @Singleton
    @Provides
    fun provideJrwiOnPhone(
        downloads: JrwiDownloads,
        // Online or offline, as it is at the time
        repository: Provider<JellyfinRepository>,
    ): JrwiOnPhone = JrwiOnPhone(downloads) { repository.get() }

    @Singleton
    @Provides
    fun provideJrwiDownloader(
        @ApplicationContext application: Context,
        downloads: JrwiDownloads,
    ): JrwiDownloader = JrwiDownloaderImpl(application, downloads)

    @Singleton
    @Provides
    fun provideTaOfflineStore(
        @ApplicationContext application: Context,
        taApi: TaApi,
        taJellyfinLookup: TaJellyfinLookup,
        database: ServerDatabaseDao,
        progressSync: CoordinatorProgressSync,
    ): TaOfflineStore = TaOfflineStore(application, taApi, taJellyfinLookup, database, progressSync)

    @Singleton
    @Provides
    fun provideTaWatchedMarks(
        taApi: TaApi,
        taJellyfinLookup: TaJellyfinLookup,
        taOfflineStore: TaOfflineStore,
        progressSync: CoordinatorProgressSync,
        jrwiProgress: JrwiProgressSync,
        jrwiDownloads: JrwiDownloads,
        // Online or offline, as it is at the time
        repository: Provider<JellyfinRepository>,
    ): TaWatchedMarks =
        TaWatchedMarks(
            taApi,
            taJellyfinLookup,
            taOfflineStore,
            progressSync,
            jrwiProgress,
            jrwiDownloads,
            repository::get,
        )

    @Singleton
    @Provides
    fun provideTaChannelVideos(
        taApi: TaApi,
        library: TaLibrary,
        coordinatorApi: CoordinatorApi,
        seenVideos: TaSeenVideos,
    ): TaChannelVideos = TaChannelVideos(taApi, library, coordinatorApi, seenVideos)

    // What to watch next on a channel, for both players
    @Singleton
    @Provides
    fun provideTaChannelNext(
        library: TaLibrary,
        phone: TaPhoneLibrary,
        seenVideos: TaSeenVideos,
        episodes: TaEpisodeFinder,
    ): TaChannelNext = TaChannelNext(library, phone, seenVideos, episodes)

    @Singleton
    @Provides
    fun provideConnection(@ApplicationContext application: Context): Connection =
        Connection(application)

    // Phase 3: saves to the coordinator, who writes progress, and the comparison
    @Singleton
    @Provides
    fun provideDownloadMarks(
        coordinatorApi: CoordinatorApi,
        progressSync: CoordinatorProgressSync,
        taApi: TaApi,
        taOfflineStore: TaOfflineStore,
        jrwiApi: JrwiApi,
        jrwiDownloads: JrwiDownloads,
        jrwiProgress: JrwiProgressStore,
        // Online or offline, as it is at the time
        repository: Provider<JellyfinRepository>,
    ): DownloadMarks =
        DownloadMarks(
            coordinatorApi,
            progressSync,
            taApi,
            taOfflineStore,
            jrwiApi,
            jrwiDownloads,
            jrwiProgress,
            repository::get,
        )

    @Singleton
    @Provides
    fun provideCoordinatorProgressSync(coordinatorApi: CoordinatorApi): CoordinatorProgressSync =
        CoordinatorProgressSync(coordinatorApi)

    @Singleton
    @Provides
    fun provideTaSeenVideos(
        @ApplicationContext application: Context,
        coordinatorApi: CoordinatorApi,
        streams: ServerStreams,
    ): TaSeenVideos = TaSeenVideos(application, coordinatorApi, streams)

    @Singleton
    @Provides
    fun provideTaMarkedSegments(
        @ApplicationContext application: Context,
        coordinatorApi: CoordinatorApi,
        taOfflineStore: TaOfflineStore,
        streams: ServerStreams,
    ): TaMarkedSegments = TaMarkedSegments(application, coordinatorApi, taOfflineStore, streams)

    @Singleton
    @Provides
    fun provideTaSubscriberCounts(
        @ApplicationContext application: Context,
        coordinatorApi: CoordinatorApi,
        appPreferences: AppPreferences,
    ): TaSubscriberCounts = TaSubscriberCounts(application, coordinatorApi, appPreferences)

    @Singleton
    @Provides
    fun provideTaTopics(
        @ApplicationContext application: Context,
        coordinatorApi: CoordinatorApi,
        streams: ServerStreams,
        appPreferences: AppPreferences,
    ): TaTopics = TaTopics(application, coordinatorApi, streams, appPreferences)

    @Singleton
    @Provides
    fun provideTaPlaylistSessions(
        @ApplicationContext application: Context,
        jellyfinApi: JellyfinApi,
        coordinatorApi: CoordinatorApi,
        appPreferences: AppPreferences,
    ): TaPlaylistSessions =
        TaPlaylistSessions(
            application,
            // The coordinator's list when it has one (phase 5), else Jellyfin's as before
            CoordinatorPlaylistSessionStore(
                coordinatorApi,
                JellyfinPlaylistSessionStore(jellyfinApi) {
                    !appPreferences.getValue(appPreferences.offlineMode)
                },
            ),
        )

    // Phase 5: the shared settings and the playlists being watched
    @Singleton
    @Provides
    fun provideCoordinatorAccount(
        @ApplicationContext application: Context,
        appPreferences: AppPreferences,
        coordinatorApi: CoordinatorApi,
        streams: ServerStreams,
        playlistSessions: TaPlaylistSessions,
        playlists: TaPlaylistRepository,
    ): CoordinatorAccount =
        CoordinatorAccount(
            application,
            appPreferences,
            coordinatorApi,
            streams,
            playlistSessions,
            playlists,
        )

    @Singleton
    @Provides
    fun provideConfigBackup(
        @ApplicationContext application: Context,
        appPreferences: AppPreferences,
        coordinatorApi: CoordinatorApi,
        account: CoordinatorAccount,
        playlists: TaPlaylistRepository,
        database: ServerDatabaseDao,
    ): ConfigBackup =
        ConfigBackup(application, appPreferences, coordinatorApi, account, playlists, database)

    @Singleton
    @Provides
    fun provideTaPlaylistCache(
        @ApplicationContext application: Context,
        taApi: TaApi,
    ): TaPlaylistCache = TaPlaylistCache(application, taApi)

    // What's on the phone of TubeArchivist's library, and the one place the pages read it from,
    // the server's or in offline mode the phone's
    @Singleton
    @Provides
    fun provideTaPhoneLibrary(
        @ApplicationContext application: Context,
        taOfflineStore: TaOfflineStore,
        cache: TaPlaylistCache,
        // Online or offline, as it is at the time
        repository: Provider<JellyfinRepository>,
    ): TaPhoneLibrary = TaPhoneLibrary(application, taOfflineStore, cache) { repository.get() }

    @Singleton
    @Provides
    fun provideTaLibrary(taApi: TaApi, phone: TaPhoneLibrary): TaLibrary = TaLibrary(taApi, phone)

    @Singleton
    @Provides
    fun provideTaSearch(
        taApi: TaApi,
        coordinatorApi: CoordinatorApi,
        phone: TaPhoneLibrary,
        cache: TaPlaylistCache,
    ): TaSearch = TaSearch(taApi, coordinatorApi, phone, cache)

    // The one place playlists are read and changed through
    @Singleton
    @Provides
    fun provideTaPlaylistRepository(
        @ApplicationContext application: Context,
        taApi: TaApi,
        cache: TaPlaylistCache,
        taOfflineStore: TaOfflineStore,
        phone: TaPhoneLibrary,
        sessions: TaPlaylistSessions,
        lists: CoordinatorLists,
        coordinatorApi: CoordinatorApi,
        appPreferences: AppPreferences,
    ): TaPlaylistRepository =
        TaPlaylistRepository(
            application,
            taApi,
            cache,
            taOfflineStore,
            phone,
            sessions,
            lists,
            CoordinatorPlaylists(coordinatorApi),
            appPreferences,
        )

    @Singleton
    @Provides
    fun provideTaEpisodeFinder(
        taApi: TaApi,
        taJellyfinLookup: TaJellyfinLookup,
        taOfflineStore: TaOfflineStore,
    ): TaEpisodeFinder = TaEpisodeFinder(taApi, taJellyfinLookup, taOfflineStore)

    @Singleton
    @Provides
    fun providePlayQueueStore(@ApplicationContext application: Context): PlayQueueStore =
        PlayQueueStore(application)
}
