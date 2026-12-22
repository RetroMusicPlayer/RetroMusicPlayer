package code.name.monkey.retromusic

import androidx.room.Room
import code.name.monkey.retromusic.auto.AutoMusicProvider
import code.name.monkey.retromusic.cast.RetroWebServer
import code.name.monkey.retromusic.db.MIGRATION_23_24
import code.name.monkey.retromusic.db.MIGRATION_24_25
import code.name.monkey.retromusic.db.MIGRATION_25_26
import code.name.monkey.retromusic.db.MIGRATION_26_27
import code.name.monkey.retromusic.db.DjAudioFeaturesDao
import code.name.monkey.retromusic.db.PlayEventDao
import code.name.monkey.retromusic.db.VaultItemDao
import code.name.monkey.retromusic.repository.StatsRepository
import code.name.monkey.retromusic.fragments.stats.StatsViewModel
import code.name.monkey.retromusic.fragments.stats.VaultRepository
import code.name.monkey.retromusic.db.RetroDatabase
import code.name.monkey.retromusic.service.PlayEventRecorder
import code.name.monkey.retromusic.service.DefaultPlaybackOrigin
import code.name.monkey.retromusic.service.PlaybackOrigin
import code.name.monkey.retromusic.service.VaultPlaybackOrigin
import code.name.monkey.retromusic.fragments.LibraryViewModel
import code.name.monkey.retromusic.fragments.albums.AlbumDetailsViewModel
import code.name.monkey.retromusic.fragments.artists.ArtistDetailsViewModel
import code.name.monkey.retromusic.fragments.genres.GenreDetailsViewModel
import code.name.monkey.retromusic.fragments.playlists.PlaylistDetailsViewModel
import code.name.monkey.retromusic.model.Genre
import code.name.monkey.retromusic.network.AcoustidService
import code.name.monkey.retromusic.network.CoverArtService
import code.name.monkey.retromusic.network.LastFmScrobbleService
import code.name.monkey.retromusic.network.ListenBrainzService
import code.name.monkey.retromusic.network.LrclibService
import code.name.monkey.retromusic.network.MusicBrainzSearchService
import code.name.monkey.retromusic.network.MusicBrainzService
import code.name.monkey.retromusic.network.provideDefaultCache
import code.name.monkey.retromusic.network.provideLastFmRest
import code.name.monkey.retromusic.network.provideLastFmRetrofit
import code.name.monkey.retromusic.network.provideOkHttp
import code.name.monkey.retromusic.repository.*
import code.name.monkey.retromusic.service.djia.LlmDjAdapter
import code.name.monkey.retromusic.service.djia.LlmPackManager
import code.name.monkey.retromusic.service.identify.AudioModelDownloader
import code.name.monkey.retromusic.service.identify.FingerprintService
import code.name.monkey.retromusic.util.IdentifyKeyProvider
import code.name.monkey.retromusic.util.ScrobbleKeyProvider
import org.koin.android.ext.koin.androidContext
import org.koin.androidx.viewmodel.dsl.viewModel
import org.koin.dsl.bind
import org.koin.dsl.module

val networkModule = module {

    factory {
        provideDefaultCache()
    }
    factory {
        provideOkHttp(get(), get())
    }
    single {
        provideLastFmRetrofit(get())
    }
    single {
        provideLastFmRest(get())
    }
    // C1 — identificación por huella (clientes propios: timeouts distintos a Last.fm).
    single { AcoustidService() }
    single { MusicBrainzService() }
    // A4/B3/A5 — metadatos online: clientes propios con timeouts distintos a Last.fm.
    single { LrclibService() }
    single { CoverArtService() }
    single { MusicBrainzSearchService() }
    single { IdentifyKeyProvider(androidContext()) }

    // E2/E3 — scrobbling. Clientes con timeouts propios y SIN logging de body:
    // las requests llevan el token de ListenBrainz y la session key de Last.fm.
    single { ListenBrainzService() }
    single { LastFmScrobbleService() }
    single { ScrobbleKeyProvider(androidContext()) }

    // DJ IA — Plan A: motor LLM local descargable (Pack DJ-LLM). El adaptador es un
    // singleton porque el modelo nativo no debe cargarse dos veces; la carga es lazy.
    single {
        LlmDjAdapter().also { it.init(androidContext()) }
    }
    // Singleton a propósito: el guard anti-descarga-duplicada vive dentro del manager,
    // así que dos instancias permitirían dos descargas concurrentes del mismo pack.
    single {
        LlmPackManager(androidContext())
    }

    // C2 — descarga del modelo YAMNet (~4 MB) para la clasificación de audio con IA.
    single {
        AudioModelDownloader(androidContext())
    }
}

private val roomModule = module {

    single {
        Room.databaseBuilder(androidContext(), RetroDatabase::class.java, "playlist.db")
            .addMigrations(MIGRATION_23_24, MIGRATION_24_25, MIGRATION_25_26, MIGRATION_26_27)
            .build()
    }

    factory {
        get<RetroDatabase>().playlistDao()
    }

    factory {
        get<RetroDatabase>().playCountDao()
    }

    factory {
        get<RetroDatabase>().historyDao()
    }

    factory {
        get<RetroDatabase>().playEventDao()
    }

    factory {
        get<RetroDatabase>().vaultItemDao()
    } bind VaultItemDao::class

    factory {
        get<RetroDatabase>().djAudioFeaturesDao()
    } bind DjAudioFeaturesDao::class

    single {
        // El 3er parámetro es el push del scrobbler (E2/E3/E4): al completarse una
        // pista, se encola el envío. Es opcional, así que la estadística nunca depende
        // de que el scrobbler esté configurado.
        PlayEventRecorder(
            get<RetroDatabase>().playEventDao(),
            DefaultPlaybackOrigin,
            get()
        )
    } bind PlayEventRecorder::class

    single {
        DefaultPlaybackOrigin
    } bind PlaybackOrigin::class

    factory {
        VaultPlaybackOrigin()
    } bind VaultPlaybackOrigin::class

    single {
        RealRoomRepository(get(), get(), get())
    } bind RoomRepository::class
}
private val autoModule = module {
    single {
        AutoMusicProvider(
            androidContext(),
            get(),
            get(),
            get(),
            get(),
            get(),
            get()
        )
    }
}
private val mainModule = module {
    single {
        androidContext().contentResolver
    }
    single {
        RetroWebServer(get())
    }
}
private val dataModule = module {
    single {
        RealRepository(
            get(),
            get(),
            get(),
            get(),
            get(),
            get(),
            get(),
            get(),
            get(),
            get(),
            get(),
            get(),
        )
    } bind Repository::class

    single {
        MetadataRepository(get(), get(), get(), get())
    }

    single {
        RealSongRepository(get())
    } bind SongRepository::class

    single {
        RealGenreRepository(get(), get())
    } bind GenreRepository::class

    single {
        RealAlbumRepository(get())
    } bind AlbumRepository::class

    single {
        RealArtistRepository(get(), get())
    } bind ArtistRepository::class

    single {
        RealPlaylistRepository(get())
    } bind PlaylistRepository::class

    single {
        RealTopPlayedRepository(get(), get(), get(), get())
    } bind TopPlayedRepository::class

    single {
        RealLastAddedRepository(
            get(),
            get(),
            get()
        )
    } bind LastAddedRepository::class

    single {
        RealSearchRepository(
            get(),
            get(),
            get(),
            get(),
            get()
        )
    }
    single {
        RealLocalDataRepository(get())
    } bind LocalDataRepository::class

    single {
        StatsRepository(get<PlayEventDao>())
    }

    single {
        IdentifyRepository(get(), get(), get())
    }

    // C4 — deduplicación por huella acústica (Hamming).
    single {
        DuplicateScanRepository(
            androidContext(),
            get<SongRepository>(),
            FingerprintService
        )
    }

    // H3 — renombrado de archivos por patrón.
    single {
        RealRenameService(androidContext())
    } bind RenameService::class

    // E2/E3/E4 — scrobbling: filtro de eventos, cola offline persistente y orquestador.
    // La cola vive en un JSON de filesDir (no en Room) a propósito: es chica y efímera,
    // así no se toca el esquema de la DB.
    single {
        ScrobbleRepository()
    }

    single {
        ScrobbleQueueRepository(androidContext())
    }

    single {
        // Orden del constructor: (queue, scrobbleRepository, keys, listenBrainz, lastFm,
        // playEventDao). Koin resuelve cada get() por tipo, no por posición.
        ScrobbleDispatcher(get(), get(), get(), get(), get(), get<PlayEventDao>())
    }
}

private val viewModules = module {

    viewModel {
        LibraryViewModel(get())
    }

    viewModel {
        StatsViewModel(get())
    }

    single {
        VaultRepository(get(), get<VaultItemDao>())
    }

    viewModel { (albumId: Long) ->
        AlbumDetailsViewModel(
            get(),
            albumId
        )
    }

    viewModel { (artistId: Long?, artistName: String?) ->
        ArtistDetailsViewModel(
            get(),
            artistId,
            artistName
        )
    }

    viewModel { (playlistId: Long) ->
        PlaylistDetailsViewModel(
            get(),
            playlistId
        )
    }

    viewModel { (genre: Genre) ->
        GenreDetailsViewModel(
            get(),
            genre
        )
    }
}

val appModules = listOf(mainModule, dataModule, autoModule, viewModules, networkModule, roomModule)