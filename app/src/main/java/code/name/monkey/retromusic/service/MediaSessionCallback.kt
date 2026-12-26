/*
 * Copyright (c) 2019 Hemanth Savarala.
 *
 * Licensed under the GNU General Public License v3
 *
 * This is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License as published by
 *  the Free Software Foundation either version 3 of the License, or (at your option) any later version.
 *
 * This software is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY;
 * without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.
 * See the GNU General Public License for more details.
 */

package code.name.monkey.retromusic.service

import android.app.SearchManager
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.support.v4.media.session.MediaSessionCompat
import code.name.monkey.retromusic.R
import code.name.monkey.retromusic.auto.AutoMediaIDHelper
import code.name.monkey.retromusic.db.toSongs
import code.name.monkey.retromusic.helper.SearchQueryHelper
import code.name.monkey.retromusic.helper.ShuffleHelper.makeShuffleList
import code.name.monkey.retromusic.model.Song
import code.name.monkey.retromusic.repository.AlbumRepository
import code.name.monkey.retromusic.repository.ArtistRepository
import code.name.monkey.retromusic.repository.GenreRepository
import code.name.monkey.retromusic.repository.PlaylistRepository
import code.name.monkey.retromusic.repository.Repository
import code.name.monkey.retromusic.repository.SongRepository
import code.name.monkey.retromusic.repository.TopPlayedRepository
import code.name.monkey.retromusic.service.MusicService.Companion.CYCLE_REPEAT
import code.name.monkey.retromusic.service.MusicService.Companion.TOGGLE_FAVORITE
import code.name.monkey.retromusic.service.MusicService.Companion.TOGGLE_SHUFFLE
import code.name.monkey.retromusic.util.MusicUtil
import code.name.monkey.retromusic.util.logD
import code.name.monkey.retromusic.util.logE
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/**
 * Created by hemanths on 2019-08-01.
 */

class MediaSessionCallback(
    private val musicService: MusicService,
) : MediaSessionCompat.Callback(), KoinComponent {

    private val songRepository by inject<SongRepository>()
    private val albumRepository by inject<AlbumRepository>()
    private val artistRepository by inject<ArtistRepository>()
    private val genreRepository by inject<GenreRepository>()
    private val playlistRepository by inject<PlaylistRepository>()
    private val topPlayedRepository by inject<TopPlayedRepository>()
    private val repository by inject<Repository>()

    override fun onPlayFromMediaId(mediaId: String?, extras: Bundle?) {
        super.onPlayFromMediaId(mediaId, extras)
        handlePlayFromMediaId(mediaId, playWhenReady = true)
    }

    override fun onPrepareFromMediaId(mediaId: String?, extras: Bundle?) {
        super.onPrepareFromMediaId(mediaId, extras)
        handlePlayFromMediaId(mediaId, playWhenReady = false)
    }

    override fun onPlayFromSearch(query: String?, extras: Bundle?) {
        super.onPlayFromSearch(query, extras)
        handlePlayFromSearch(query, extras, playWhenReady = true)
    }

    override fun onPrepareFromSearch(query: String?, extras: Bundle?) {
        super.onPrepareFromSearch(query, extras)
        handlePlayFromSearch(query, extras, playWhenReady = false)
    }

    override fun onPlayFromUri(uri: Uri?, extras: Bundle?) {
        super.onPlayFromUri(uri, extras)
        if (uri != null) {
            musicService.playFromUri(uri, startPlaying = true)
        }
    }

    override fun onPrepareFromUri(uri: Uri?, extras: Bundle?) {
        super.onPrepareFromUri(uri, extras)
        if (uri != null) {
            musicService.playFromUri(uri, startPlaying = false)
        }
    }

    override fun onSkipToQueueItem(id: Long) {
        super.onSkipToQueueItem(id)
        if (id >= 0 && id < musicService.playingQueue.size) {
            musicService.playSongAt(id.toInt())
        }
    }

    override fun onPrepare() {
        super.onPrepare()
        musicService.restoreState()
    }

    override fun onPlay() {
        super.onPlay()
        musicService.serviceScope.launch {
            musicService.restoreQueuesAndPositionIfNecessary()
            if (musicService.currentSong != Song.emptySong) {
                musicService.play()
            } else {
                val allSongs = withContext(Dispatchers.IO) { songRepository.songs() }
                if (allSongs.isNotEmpty()) {
                    musicService.openQueue(allSongs, 0, true)
                }
            }
        }
    }

    override fun onPause() {
        super.onPause()
        musicService.pause()
    }

    override fun onSkipToNext() {
        super.onSkipToNext()
        musicService.playNextSong(true)
    }

    override fun onSkipToPrevious() {
        super.onSkipToPrevious()
        musicService.playPreviousSong(true)
    }

    override fun onStop() {
        super.onStop()
        musicService.quit()
    }

    override fun onSeekTo(pos: Long) {
        super.onSeekTo(pos)
        musicService.seek(pos.toInt())
    }

    override fun onCustomAction(action: String, extras: Bundle?) {
        when (action) {
            CYCLE_REPEAT -> {
                musicService.cycleRepeatMode()
                musicService.updateMediaSessionPlaybackState()
            }

            TOGGLE_SHUFFLE -> {
                musicService.toggleShuffle()
                musicService.updateMediaSessionPlaybackState()
            }

            TOGGLE_FAVORITE -> {
                musicService.toggleFavorite()
            }

            else -> {
                logE("Unsupported action: $action")
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun handlePlayFromSearch(query: String?, extras: Bundle?, playWhenReady: Boolean) {
        musicService.serviceScope.launch {
            if (playWhenReady) {
                musicService.setMediaSessionConnecting()
            }
            musicService.restoreQueuesAndPositionIfNecessary()

            val hasSearchTerms = !query.isNullOrBlank() ||
                !extras?.getString(SearchManager.QUERY).isNullOrBlank() ||
                !extras?.getString(MediaStore.EXTRA_MEDIA_ARTIST).isNullOrBlank() ||
                !extras?.getString(MediaStore.EXTRA_MEDIA_ALBUM).isNullOrBlank() ||
                !extras?.getString(MediaStore.EXTRA_MEDIA_TITLE).isNullOrBlank() ||
                !extras?.getString(MediaStore.EXTRA_MEDIA_PLAYLIST).isNullOrBlank() ||
                !extras?.getString(MediaStore.EXTRA_MEDIA_GENRE).isNullOrBlank()

            if (!hasSearchTerms &&
                musicService.playingQueue.isNotEmpty() &&
                musicService.currentSong != Song.emptySong
            ) {
                if (playWhenReady) {
                    musicService.play()
                } else {
                    musicService.updateMediaSessionPlaybackState()
                }
                return@launch
            }

            val songs = withContext(Dispatchers.IO) {
                SearchQueryHelper.getSongs(query, extras)
            }
            if (songs.isNotEmpty()) {
                musicService.openQueue(songs, 0, playWhenReady)
            } else {
                musicService.setMediaSessionError(musicService.getString(R.string.no_results))
            }
        }
    }

    private fun handlePlayFromMediaId(mediaId: String?, playWhenReady: Boolean) {
        if (mediaId.isNullOrEmpty()) return
        musicService.serviceScope.launch {
            val (songs, startIndex) = withContext(Dispatchers.IO) {
                val musicId = AutoMediaIDHelper.extractMusicID(mediaId)
                logD("Music Id $musicId")
                val itemId = musicId?.toLongOrNull() ?: mediaId.toLongOrNull() ?: -1L
                when (AutoMediaIDHelper.extractCategory(mediaId)) {
                    AutoMediaIDHelper.MEDIA_ID_MUSICS_BY_ALBUM -> {
                        albumRepository.album(itemId).songs to 0
                    }

                    AutoMediaIDHelper.MEDIA_ID_MUSICS_BY_ARTIST -> {
                        artistRepository.artist(itemId).songs to 0
                    }

                    AutoMediaIDHelper.MEDIA_ID_MUSICS_BY_ALBUM_ARTIST -> {
                        val albumArtist = albumRepository.album(itemId).albumArtist
                        val artistSongs = if (!albumArtist.isNullOrEmpty()) {
                            artistRepository.albumArtist(albumArtist).songs
                        } else {
                            emptyList()
                        }
                        artistSongs to 0
                    }

                    AutoMediaIDHelper.MEDIA_ID_MUSICS_BY_PLAYLIST -> {
                        val roomPlaylist = repository.fetchPlaylistWithSongs()
                            .firstOrNull { it.playlistEntity.playListId == itemId }
                        val playlistSongs = roomPlaylist?.songs?.toSongs()
                            ?: playlistRepository.playlist(itemId).getSongs()
                        playlistSongs to 0
                    }

                    AutoMediaIDHelper.MEDIA_ID_MUSICS_BY_GENRE -> {
                        genreRepository.songs(itemId) to 0
                    }

                    AutoMediaIDHelper.MEDIA_ID_MUSICS_BY_SHUFFLE -> {
                        val allSongs = songRepository.songs().toMutableList()
                        makeShuffleList(allSongs, -1)
                        allSongs to 0
                    }

                    AutoMediaIDHelper.MEDIA_ID_MUSICS_BY_TOP_TRACKS -> {
                        val tracks = topPlayedRepository.topTracks()
                        val index = MusicUtil.indexOfSongInList(tracks, itemId).coerceAtLeast(0)
                        tracks to index
                    }

                    AutoMediaIDHelper.MEDIA_ID_MUSICS_BY_SUGGESTIONS -> {
                        val tracks = topPlayedRepository.notRecentlyPlayedTracks()
                        val index = MusicUtil.indexOfSongInList(tracks, itemId).coerceAtLeast(0)
                        tracks to index
                    }

                    AutoMediaIDHelper.MEDIA_ID_MUSICS_BY_HISTORY -> {
                        val tracks = topPlayedRepository.recentlyPlayedTracks()
                        val index = MusicUtil.indexOfSongInList(tracks, itemId).coerceAtLeast(0)
                        tracks to index
                    }

                    AutoMediaIDHelper.MEDIA_ID_MUSICS_BY_QUEUE -> {
                        val tracks = ArrayList(musicService.playingQueue)
                        val index = MusicUtil.indexOfSongInList(tracks, itemId).coerceAtLeast(0)
                        tracks to index
                    }

                    AutoMediaIDHelper.MEDIA_ID_MUSICS_BY_SONGS -> {
                        resolveSongQueue(itemId)
                    }

                    else -> {
                        if (itemId != -1L) resolveSongQueue(itemId) else emptyList<Song>() to 0
                    }
                }
            }
            if (songs.isNotEmpty()) {
                musicService.openQueue(songs, startIndex, playWhenReady)
            }
        }
    }

    private fun resolveSongQueue(itemId: Long): Pair<List<Song>, Int> {
        val allSongs = songRepository.songs()
        val indexInAll = MusicUtil.indexOfSongInList(allSongs, itemId)
        if (indexInAll >= 0) {
            return allSongs to indexInAll
        }
        val song = songRepository.song(itemId)
        return if (song != Song.emptySong) {
            listOf(song) to 0
        } else {
            emptyList<Song>() to 0
        }
    }
}
