/*
 * Copyright (c) 2020 Hemanth Savarla.
 *
 * Licensed under the GNU General Public License v3
 *
 * This is free software: you can redistribute it and/or modify it
 * under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or (at your option) any later version.
 *
 * This software is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY;
 * without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.
 * See the GNU General Public License for more details.
 *
 */
package code.name.monkey.retromusic.helper

import android.app.SearchManager
import android.os.Bundle
import android.provider.MediaStore
import code.name.monkey.retromusic.App
import code.name.monkey.retromusic.R
import code.name.monkey.retromusic.db.PlaylistWithSongs
import code.name.monkey.retromusic.db.toSongs
import code.name.monkey.retromusic.model.Song
import code.name.monkey.retromusic.repository.AlbumRepository
import code.name.monkey.retromusic.repository.ArtistRepository
import code.name.monkey.retromusic.repository.GenreRepository
import code.name.monkey.retromusic.repository.PlaylistRepository
import code.name.monkey.retromusic.repository.Repository
import code.name.monkey.retromusic.repository.SongRepository
import kotlinx.coroutines.runBlocking
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

object SearchQueryHelper : KoinComponent {
    private val songRepository by inject<SongRepository>()
    private val albumRepository by inject<AlbumRepository>()
    private val artistRepository by inject<ArtistRepository>()
    private val genreRepository by inject<GenreRepository>()
    private val playlistRepository by inject<PlaylistRepository>()
    private val repository by inject<Repository>()

    private val connectorWords = setOf("von", "by", "from", "feat", "ft", "und", "and", "the")
    private val tokenSplitRegex = Regex("[^\\p{L}\\p{Nd}]+")

    var songs = ArrayList<Song>()

    @JvmStatic
    fun getSongs(extras: Bundle?): List<Song> = runBlocking {
        getSongs(extras?.getString(SearchManager.QUERY), extras)
    }

    suspend fun getSongs(query: String?, extras: Bundle?): List<Song> {
        val rawQuery = query?.trim()?.takeIf { it.isNotEmpty() }
            ?: extras?.getString(SearchManager.QUERY)?.trim()?.takeIf { it.isNotEmpty() }
        val mediaFocus = extras?.getString(MediaStore.EXTRA_MEDIA_FOCUS)
        val artistName = extras?.getString(MediaStore.EXTRA_MEDIA_ARTIST)?.trim()?.takeIf { it.isNotEmpty() }
        val albumName = extras?.getString(MediaStore.EXTRA_MEDIA_ALBUM)?.trim()?.takeIf { it.isNotEmpty() }
        val titleName = extras?.getString(MediaStore.EXTRA_MEDIA_TITLE)?.trim()?.takeIf { it.isNotEmpty() }
        val playlistName = extras?.getString(MediaStore.EXTRA_MEDIA_PLAYLIST)?.trim()?.takeIf { it.isNotEmpty() }
        val genreName = extras?.getString(MediaStore.EXTRA_MEDIA_GENRE)?.trim()?.takeIf { it.isNotEmpty() }

        if (rawQuery == null &&
            artistName == null &&
            albumName == null &&
            titleName == null &&
            playlistName == null &&
            genreName == null
        ) {
            return songRepository.songs()
        }

        // 1. Focused lookups
        val focusedResult = when {
            mediaFocus == MediaStore.Audio.Playlists.ENTRY_CONTENT_TYPE || playlistName != null -> {
                findPlaylistSongs((playlistName ?: rawQuery).orEmpty(), repository.fetchPlaylistWithSongs())
            }

            mediaFocus == MediaStore.Audio.Artists.ENTRY_CONTENT_TYPE -> {
                findArtistSongs((artistName ?: rawQuery).orEmpty())
            }

            mediaFocus == MediaStore.Audio.Albums.ENTRY_CONTENT_TYPE -> {
                findAlbumSongs((albumName ?: rawQuery).orEmpty(), artistName)
            }

            mediaFocus == MediaStore.Audio.Genres.ENTRY_CONTENT_TYPE || genreName != null -> {
                findGenreSongs((genreName ?: rawQuery).orEmpty())
            }

            mediaFocus == MediaStore.Audio.Media.ENTRY_CONTENT_TYPE ||
                titleName != null ||
                artistName != null ||
                albumName != null -> {
                findByStructuredFields(titleName, artistName, albumName)
            }

            else -> emptyList()
        }
        if (focusedResult.isNotEmpty()) {
            return focusedResult
        }

        // 2. Unstructured / fallback search
        if (rawQuery == null) return emptyList()

        val allSongs = songRepository.songs()
        val roomPlaylists = repository.fetchPlaylistWithSongs()

        // 2.1 Exact song title
        val exactTitleMatches = allSongs.filter { it.title.equals(rawQuery, ignoreCase = true) }
        if (exactTitleMatches.isNotEmpty()) {
            val contextPool = allSongs.filter { it.artistId == exactTitleMatches.first().artistId }
            return buildQueueAroundMatches(exactTitleMatches, contextPool)
        }

        // 2.2 Exact Room playlist name (or localized Favorites)
        val exactPlaylistMatches = findPlaylistSongs(rawQuery, roomPlaylists, exactOnly = true)
        if (exactPlaylistMatches.isNotEmpty()) {
            return exactPlaylistMatches
        }

        // 2.3 Exact artist / albumArtist
        val exactArtistMatches = allSongs.filter {
            it.artistName.equals(rawQuery, ignoreCase = true) ||
                it.albumArtist.equals(rawQuery, ignoreCase = true)
        }
        if (exactArtistMatches.isNotEmpty()) {
            return exactArtistMatches
        }

        // 2.4 Exact album
        val exactAlbumMatches = allSongs
            .filter { it.albumName.equals(rawQuery, ignoreCase = true) }
            .sortedBy { it.trackNumber }
        if (exactAlbumMatches.isNotEmpty()) {
            return exactAlbumMatches
        }

        // 2.5 Exact genre
        val exactGenre = genreRepository.genres().firstOrNull { it.name.equals(rawQuery, ignoreCase = true) }
        if (exactGenre != null) {
            val genreSongs = genreRepository.songs(exactGenre.id)
            if (genreSongs.isNotEmpty()) return genreSongs
        }

        // 2.6 Partial song title
        val partialTitleMatches = allSongs
            .filter { it.title.contains(rawQuery, ignoreCase = true) }
            .sortedByDescending { it.title.startsWith(rawQuery, ignoreCase = true) }
        if (partialTitleMatches.isNotEmpty()) {
            val contextPool = if (partialTitleMatches.size <= 3) {
                allSongs.filter { it.artistId == partialTitleMatches.first().artistId }
            } else {
                emptyList()
            }
            return buildQueueAroundMatches(partialTitleMatches, contextPool)
        }

        // 2.7 Partial Room playlist name
        val partialPlaylistMatches = findPlaylistSongs(rawQuery, roomPlaylists, exactOnly = false)
        if (partialPlaylistMatches.isNotEmpty()) {
            return partialPlaylistMatches
        }

        // 2.8 Partial artist / albumArtist
        val partialArtistMatches = allSongs.filter {
            it.artistName.contains(rawQuery, ignoreCase = true) ||
                it.albumArtist?.contains(rawQuery, ignoreCase = true) == true
        }
        if (partialArtistMatches.isNotEmpty()) {
            return partialArtistMatches
        }

        // 2.9 Partial album
        val partialAlbumMatches = allSongs
            .filter { it.albumName.contains(rawQuery, ignoreCase = true) }
            .sortedWith(compareBy({ it.albumName.lowercase() }, { it.trackNumber }))
        if (partialAlbumMatches.isNotEmpty()) {
            return partialAlbumMatches
        }

        // 2.10 Partial genre
        val partialGenreSongs = findGenreSongs(rawQuery)
        if (partialGenreSongs.isNotEmpty()) {
            return partialGenreSongs
        }

        // 2.11 Multi-word token match (e.g. "Numb Linkin Park", "Numb von Linkin Park")
        return findByTokens(rawQuery, allSongs)
    }

    private suspend fun findPlaylistSongs(
        target: String,
        roomPlaylists: List<PlaylistWithSongs>,
        exactOnly: Boolean = false
    ): List<Song> {
        if (target.isBlank()) return emptyList()
        val normalizedTarget = target.trim().lowercase()
        val localizedFavorites = App.getContext().getString(R.string.favorites).lowercase()
        if (normalizedTarget == "favorites" ||
            normalizedTarget == "favourites" ||
            normalizedTarget == "favoriten" ||
            normalizedTarget == localizedFavorites
        ) {
            val favSongs = repository.favoritePlaylistSongs().toSongs()
            if (favSongs.isNotEmpty()) return favSongs
        }

        val exactRoom = roomPlaylists.firstOrNull {
            it.playlistEntity.playlistName.equals(target, ignoreCase = true)
        }
        if (exactRoom != null && exactRoom.songs.isNotEmpty()) {
            return exactRoom.songs.toSongs()
        }

        if (!exactOnly) {
            val partialRoom = roomPlaylists
                .filter { it.playlistEntity.playlistName.contains(target, ignoreCase = true) }
                .sortedByDescending { it.playlistEntity.playlistName.startsWith(target, ignoreCase = true) }
                .firstOrNull { it.songs.isNotEmpty() }
            if (partialRoom != null) {
                return partialRoom.songs.toSongs()
            }

            val legacyMatch = playlistRepository.playlists().firstOrNull {
                it.name.equals(target, ignoreCase = true) ||
                    it.name.contains(target, ignoreCase = true)
            }
            if (legacyMatch != null) {
                val legacySongs = legacyMatch.getSongs()
                if (legacySongs.isNotEmpty()) return legacySongs
            }
        }
        return emptyList()
    }

    private fun findArtistSongs(target: String): List<Song> {
        if (target.isBlank()) return emptyList()
        val combined = LinkedHashMap<Long, Song>()
        val candidates = (artistRepository.artists(target) + artistRepository.albumArtists(target))
            .sortedByDescending { it.name.equals(target, ignoreCase = true) }
        candidates.forEach { artist ->
            artist.songs.forEach { song ->
                combined.putIfAbsent(song.id, song)
            }
        }
        return combined.values.toList()
    }

    private fun findAlbumSongs(target: String, artistName: String?): List<Song> {
        if (target.isBlank()) return emptyList()
        var albums = albumRepository.albums(target)
        if (albums.isEmpty()) return emptyList()

        if (!artistName.isNullOrBlank()) {
            val filteredByArtist = albums.filter { album ->
                album.artistName.contains(artistName, ignoreCase = true) ||
                    album.albumArtist?.contains(artistName, ignoreCase = true) == true
            }
            if (filteredByArtist.isNotEmpty()) {
                albums = filteredByArtist
            }
        }

        val sorted = albums.sortedByDescending { it.title.equals(target, ignoreCase = true) }
        val exactAlbums = sorted.filter { it.title.equals(target, ignoreCase = true) }
        val targetAlbums = exactAlbums.ifEmpty { sorted }
        val combined = LinkedHashMap<Long, Song>()
        targetAlbums.forEach { album ->
            albumRepository.album(album.id).songs.forEach { song ->
                combined.putIfAbsent(song.id, song)
            }
        }
        return combined.values.toList()
    }

    private fun findGenreSongs(target: String): List<Song> {
        if (target.isBlank()) return emptyList()
        val genres = genreRepository.genres()
        val match = genres.firstOrNull { it.name.equals(target, ignoreCase = true) }
            ?: genres.firstOrNull { it.name.contains(target, ignoreCase = true) }
        return match?.let { genreRepository.songs(it.id) } ?: emptyList()
    }

    private fun findByStructuredFields(
        titleName: String?,
        artistName: String?,
        albumName: String?
    ): List<Song> {
        val allSongs = songRepository.songs()
        val exactMatches = allSongs.filter { song ->
            (titleName == null || song.title.equals(titleName, ignoreCase = true)) &&
                (artistName == null ||
                    song.artistName.equals(artistName, ignoreCase = true) ||
                    song.albumArtist.equals(artistName, ignoreCase = true)) &&
                (albumName == null || song.albumName.equals(albumName, ignoreCase = true))
        }
        val matches = exactMatches.ifEmpty {
            allSongs.filter { song ->
                (titleName == null || song.title.contains(titleName, ignoreCase = true)) &&
                    (artistName == null ||
                        song.artistName.contains(artistName, ignoreCase = true) ||
                        song.albumArtist?.contains(artistName, ignoreCase = true) == true) &&
                    (albumName == null || song.albumName.contains(albumName, ignoreCase = true))
            }
        }
        if (matches.isEmpty()) return emptyList()

        val first = matches.first()
        val contextPool = when {
            albumName != null -> allSongs.filter { it.albumId == first.albumId }.sortedBy { it.trackNumber }
            else -> allSongs.filter { it.artistId == first.artistId }
        }
        return buildQueueAroundMatches(matches, contextPool)
    }

    private fun findByTokens(rawQuery: String, allSongs: List<Song>): List<Song> {
        val rawTokens = rawQuery.lowercase()
            .split(tokenSplitRegex)
            .filter { it.isNotBlank() }
        if (rawTokens.isEmpty()) return emptyList()

        val stripped = rawTokens.filterNot { it in connectorWords }
        val tokens = if (stripped.size >= 2) stripped else rawTokens

        fun scoreSong(song: Song): Triple<Int, Int, Boolean> {
            val title = song.title.lowercase()
            val artist = song.artistName.lowercase()
            val albumArtist = song.albumArtist.orEmpty().lowercase()
            val album = song.albumName.lowercase()
            var matchedTokens = 0
            var score = 0
            var matchedTitle = false
            var matchedArtist = false
            for (token in tokens) {
                val inTitle = title.contains(token)
                val inArtist = artist.contains(token) || albumArtist.contains(token)
                val inAlbum = album.contains(token)
                if (inTitle || inArtist || inAlbum) {
                    matchedTokens++
                    if (inTitle) {
                        score += 3
                        matchedTitle = true
                    }
                    if (inArtist) {
                        score += 2
                        matchedArtist = true
                    }
                    if (inAlbum) {
                        score += 1
                    }
                }
            }
            return Triple(matchedTokens, score, matchedTitle && matchedArtist)
        }

        val scored = allSongs.mapNotNull { song ->
            val (matchedCount, score, _) = scoreSong(song)
            if (matchedCount == tokens.size && score > 0) {
                song to score
            } else {
                null
            }
        }
        if (scored.isNotEmpty()) {
            val sorted = scored.sortedByDescending { it.second }.map { it.first }
            return buildQueueAroundMatches(sorted, allSongs.filter { it.artistId == sorted.first().artistId })
        }

        if (tokens.size >= 3) {
            val relaxed = allSongs.mapNotNull { song ->
                val (matchedCount, score, titleAndArtist) = scoreSong(song)
                if (matchedCount >= tokens.size - 1 && titleAndArtist) {
                    song to score
                } else {
                    null
                }
            }.sortedByDescending { it.second }.map { it.first }
            if (relaxed.isNotEmpty()) {
                return buildQueueAroundMatches(relaxed, allSongs.filter { it.artistId == relaxed.first().artistId })
            }
        }

        return emptyList()
    }

    private fun buildQueueAroundMatches(
        matched: List<Song>,
        contextPool: List<Song> = emptyList()
    ): List<Song> {
        if (matched.isEmpty()) return emptyList()
        val combined = LinkedHashMap<Long, Song>(matched.size + contextPool.size)
        matched.forEach { combined.putIfAbsent(it.id, it) }
        contextPool.forEach { combined.putIfAbsent(it.id, it) }
        return combined.values.toList()
    }
}
