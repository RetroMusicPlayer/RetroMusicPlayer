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
import android.content.Context
import android.os.Bundle
import android.provider.MediaStore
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
    private val context by inject<Context>()
    private val songRepository by inject<SongRepository>()
    private val albumRepository by inject<AlbumRepository>()
    private val artistRepository by inject<ArtistRepository>()
    private val genreRepository by inject<GenreRepository>()
    private val playlistRepository by inject<PlaylistRepository>()
    private val repository by inject<Repository>()

    var songs = ArrayList<Song>()

    @JvmStatic
    fun getSongs(extras: Bundle?): List<Song> = runBlocking {
        getSongs(extras?.getString(SearchManager.QUERY), extras)
    }

    @Suppress("DEPRECATION")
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

        val rules = VoiceSearchLocales.rulesFor(context)

        // 1. Focused lookups with partial + fuzzy matching
        val focusedResult = when {
            mediaFocus == MediaStore.Audio.Playlists.ENTRY_CONTENT_TYPE || playlistName != null -> {
                findPlaylistSongs(
                    (playlistName ?: rawQuery).orEmpty(),
                    repository.fetchPlaylistWithSongs(),
                    rules
                )
            }

            mediaFocus == MediaStore.Audio.Artists.ENTRY_CONTENT_TYPE -> {
                findArtistSongs((artistName ?: rawQuery).orEmpty(), rules)
            }

            mediaFocus == MediaStore.Audio.Albums.ENTRY_CONTENT_TYPE -> {
                findAlbumSongs((albumName ?: rawQuery).orEmpty(), artistName, rules)
            }

            mediaFocus == MediaStore.Audio.Genres.ENTRY_CONTENT_TYPE || genreName != null -> {
                findGenreSongs((genreName ?: rawQuery).orEmpty(), rules)
            }

            mediaFocus == MediaStore.Audio.Media.ENTRY_CONTENT_TYPE ||
                titleName != null ||
                artistName != null ||
                albumName != null -> {
                findByStructuredFields(titleName, artistName, albumName, rules)
            }

            else -> emptyList()
        }
        if (focusedResult.isNotEmpty()) {
            return focusedResult
        }

        // 2. Unstructured / fallback search across songs, playlists, artists, albums, and genres
        val fallbackQuery = rawQuery
            ?: listOfNotNull(titleName, artistName, albumName, playlistName, genreName)
                .joinToString(" ")
                .takeIf { it.isNotBlank() }
            ?: return emptyList()

        val prepared = FuzzySearchMatcher.prepare(fallbackQuery, rules)
        if (prepared.isEmpty) return emptyList()

        val allSongs = songRepository.songs()
        val roomPlaylists = repository.fetchPlaylistWithSongs()

        val bestSongMatch = findBestSongMatch(prepared, allSongs)
        if (bestSongMatch != null && bestSongMatch.score >= 0.96) {
            return bestSongMatch.songs
        }

        val bestPlaylistMatch = findBestPlaylistMatch(prepared, roomPlaylists)
        val bestArtistMatch = findBestArtistMatchFromSongs(prepared, allSongs)
        val bestAlbumMatch = findBestAlbumMatchFromSongs(prepared, allSongs)
        val bestGenreMatch = findBestGenreMatch(prepared)

        val candidates = listOfNotNull(
            bestSongMatch?.let { ScoredCategory(it.score, priority = 5, songs = it.songs) },
            bestPlaylistMatch?.let { ScoredCategory(it.score, priority = 4, songs = it.songs) },
            bestArtistMatch?.let { ScoredCategory(it.score, priority = 3, songs = it.songs) },
            bestAlbumMatch?.let { ScoredCategory(it.score, priority = 2, songs = it.songs) },
            bestGenreMatch?.let { ScoredCategory(it.score, priority = 1, songs = it.songs) }
        )

        val winner = candidates
            .filter { it.score >= FuzzySearchMatcher.DEFAULT_THRESHOLD }
            .maxWithOrNull { a, b ->
                val diff = a.score - b.score
                when {
                    diff > 0.03 -> 1
                    diff < -0.03 -> -1
                    else -> a.priority.compareTo(b.priority)
                }
            }

        return winner?.songs ?: emptyList()
    }

    private data class ScoredSongs(val score: Double, val songs: List<Song>)
    private data class ScoredCategory(val score: Double, val priority: Int, val songs: List<Song>)

    private fun findBestSongMatch(
        prepared: FuzzySearchMatcher.PreparedQuery,
        allSongs: List<Song>
    ): ScoredSongs? {
        val scored = allSongs.mapNotNull { song ->
            val score = FuzzySearchMatcher.scoreSongAcrossFields(
                query = prepared,
                title = song.title,
                artist = song.artistName,
                albumArtist = song.albumArtist,
                album = song.albumName
            )
            if (score >= FuzzySearchMatcher.DEFAULT_THRESHOLD) song to score else null
        }.sortedByDescending { it.second }

        if (scored.isEmpty()) return null

        val topScore = scored.first().second
        val closeMatches = scored
            .takeWhile { it.second >= topScore - 0.05 }
            .take(15)
            .map { it.first }
        val first = closeMatches.first()
        val contextPool = allSongs.filter { it.artistId == first.artistId }
        return ScoredSongs(topScore, buildQueueAroundMatches(closeMatches, contextPool))
    }

    private suspend fun findBestPlaylistMatch(
        prepared: FuzzySearchMatcher.PreparedQuery,
        roomPlaylists: List<PlaylistWithSongs>
    ): ScoredSongs? {
        var bestScore = 0.0
        var bestSongs: List<Song> = emptyList()

        val favScore = prepared.rules.favoriteAliases.maxOfOrNull { alias ->
            FuzzySearchMatcher.scoreTextMatch(prepared, alias)
        } ?: 0.0
        if (favScore >= 0.80) {
            val favSongs = repository.favoritePlaylistSongs().toSongs()
            if (favSongs.isNotEmpty()) {
                bestScore = favScore
                bestSongs = favSongs
            }
        }

        for (playlist in roomPlaylists) {
            if (playlist.songs.isEmpty()) continue
            val score = FuzzySearchMatcher.scoreTextMatch(prepared, playlist.playlistEntity.playlistName)
            if (score > bestScore && score >= FuzzySearchMatcher.DEFAULT_THRESHOLD) {
                bestScore = score
                bestSongs = playlist.songs.toSongs()
            }
        }

        if (bestSongs.isEmpty()) {
            val legacyMatch = playlistRepository.playlists()
                .map { it to FuzzySearchMatcher.scoreTextMatch(prepared, it.name) }
                .filter { it.second >= FuzzySearchMatcher.DEFAULT_THRESHOLD }
                .maxByOrNull { it.second }
            if (legacyMatch != null) {
                val legacySongs = legacyMatch.first.getSongs()
                if (legacySongs.isNotEmpty()) {
                    bestScore = legacyMatch.second
                    bestSongs = legacySongs
                }
            }
        }

        return if (bestSongs.isNotEmpty()) ScoredSongs(bestScore, bestSongs) else null
    }

    private fun findBestArtistMatchFromSongs(
        prepared: FuzzySearchMatcher.PreparedQuery,
        allSongs: List<Song>
    ): ScoredSongs? {
        val byArtistName = LinkedHashMap<String, MutableList<Song>>()
        for (song in allSongs) {
            if (song.artistName.isNotBlank()) {
                byArtistName.getOrPut(song.artistName) { ArrayList() }.add(song)
            }
            val albumArtist = song.albumArtist
            if (!albumArtist.isNullOrBlank() && !albumArtist.equals(song.artistName, ignoreCase = true)) {
                byArtistName.getOrPut(albumArtist) { ArrayList() }.add(song)
            }
        }

        val scoredArtists = byArtistName.entries.mapNotNull { (name, songs) ->
            val score = FuzzySearchMatcher.scoreTextMatch(prepared, name)
            if (score >= FuzzySearchMatcher.DEFAULT_THRESHOLD) Triple(name, score, songs) else null
        }.sortedByDescending { it.second }

        if (scoredArtists.isEmpty()) return null
        val topScore = scoredArtists.first().second
        val combined = LinkedHashMap<Long, Song>()
        scoredArtists
            .takeWhile { it.second >= topScore - 0.06 }
            .forEach { (_, _, artistSongs) ->
                artistSongs.forEach { combined.putIfAbsent(it.id, it) }
            }
        return ScoredSongs(topScore, combined.values.toList())
    }

    private fun findBestAlbumMatchFromSongs(
        prepared: FuzzySearchMatcher.PreparedQuery,
        allSongs: List<Song>
    ): ScoredSongs? {
        val byAlbumId = allSongs.groupBy { it.albumId }
        val scoredAlbums = byAlbumId.values.mapNotNull { albumSongs ->
            val albumName = albumSongs.firstOrNull()?.albumName ?: return@mapNotNull null
            val score = FuzzySearchMatcher.scoreTextMatch(prepared, albumName)
            if (score >= FuzzySearchMatcher.DEFAULT_THRESHOLD) {
                score to albumSongs.sortedBy { it.trackNumber }
            } else {
                null
            }
        }.sortedByDescending { it.first }

        if (scoredAlbums.isEmpty()) return null
        val topScore = scoredAlbums.first().first
        val combined = LinkedHashMap<Long, Song>()
        scoredAlbums
            .takeWhile { it.first >= topScore - 0.05 }
            .forEach { (_, albumSongs) ->
                albumSongs.forEach { combined.putIfAbsent(it.id, it) }
            }
        return ScoredSongs(topScore, combined.values.toList())
    }

    private fun findBestGenreMatch(prepared: FuzzySearchMatcher.PreparedQuery): ScoredSongs? {
        val bestGenre = genreRepository.genres()
            .map { it to FuzzySearchMatcher.scoreTextMatch(prepared, it.name) }
            .filter { it.second >= 0.65 }
            .maxByOrNull { it.second }
            ?: return null
        val genreSongs = genreRepository.songs(bestGenre.first.id)
        return if (genreSongs.isNotEmpty()) ScoredSongs(bestGenre.second, genreSongs) else null
    }

    private suspend fun findPlaylistSongs(
        target: String,
        roomPlaylists: List<PlaylistWithSongs>,
        rules: VoiceSearchLocales.LocaleRules
    ): List<Song> {
        if (target.isBlank()) return emptyList()
        val prepared = FuzzySearchMatcher.prepare(target, rules)
        return findBestPlaylistMatch(prepared, roomPlaylists)?.songs ?: emptyList()
    }

    private fun findArtistSongs(
        target: String,
        rules: VoiceSearchLocales.LocaleRules
    ): List<Song> {
        if (target.isBlank()) return emptyList()
        val prepared = FuzzySearchMatcher.prepare(target, rules)
        if (prepared.isEmpty) return emptyList()

        val allArtists = artistRepository.artists() + artistRepository.albumArtists()
        val scored = allArtists.mapNotNull { artist ->
            val score = FuzzySearchMatcher.scoreTextMatch(prepared, artist.name)
            if (score >= FuzzySearchMatcher.DEFAULT_THRESHOLD) artist to score else null
        }.sortedByDescending { it.second }

        if (scored.isEmpty()) return emptyList()
        val topScore = scored.first().second
        val combined = LinkedHashMap<Long, Song>()
        scored
            .takeWhile { it.second >= topScore - 0.06 }
            .forEach { (artist, _) ->
                artist.songs.forEach { combined.putIfAbsent(it.id, it) }
            }
        return combined.values.toList()
    }

    private fun findAlbumSongs(
        target: String,
        artistName: String?,
        rules: VoiceSearchLocales.LocaleRules
    ): List<Song> {
        if (target.isBlank()) return emptyList()
        val preparedAlbum = FuzzySearchMatcher.prepare(target, rules)
        if (preparedAlbum.isEmpty) return emptyList()
        val preparedArtist = artistName?.let { FuzzySearchMatcher.prepare(it, rules) }
            ?.takeUnless { it.isEmpty }

        val scored = albumRepository.albums().mapNotNull { album ->
            val albumScore = FuzzySearchMatcher.scoreTextMatch(preparedAlbum, album.title)
            if (albumScore < FuzzySearchMatcher.DEFAULT_THRESHOLD) return@mapNotNull null

            val totalScore = if (preparedArtist != null) {
                val artistScore = maxOf(
                    FuzzySearchMatcher.scoreTextMatch(preparedArtist, album.artistName),
                    FuzzySearchMatcher.scoreTextMatch(preparedArtist, album.albumArtist.orEmpty())
                )
                if (artistScore >= FuzzySearchMatcher.DEFAULT_THRESHOLD) {
                    albumScore * 0.70 + artistScore * 0.30 + 0.05
                } else {
                    albumScore * 0.80
                }
            } else {
                albumScore
            }
            album to totalScore
        }.sortedByDescending { it.second }

        if (scored.isEmpty()) return emptyList()
        val topScore = scored.first().second
        val combined = LinkedHashMap<Long, Song>()
        scored
            .takeWhile { it.second >= topScore - 0.05 }
            .forEach { (album, _) ->
                albumRepository.album(album.id).songs.forEach { combined.putIfAbsent(it.id, it) }
            }
        return combined.values.toList()
    }

    private fun findGenreSongs(
        target: String,
        rules: VoiceSearchLocales.LocaleRules
    ): List<Song> {
        if (target.isBlank()) return emptyList()
        val prepared = FuzzySearchMatcher.prepare(target, rules)
        return findBestGenreMatch(prepared)?.songs ?: emptyList()
    }

    private fun findByStructuredFields(
        titleName: String?,
        artistName: String?,
        albumName: String?,
        rules: VoiceSearchLocales.LocaleRules
    ): List<Song> {
        val allSongs = songRepository.songs()
        val preparedTitle = titleName?.let { FuzzySearchMatcher.prepare(it, rules) }
            ?.takeUnless { it.isEmpty }
        val preparedArtist = artistName?.let { FuzzySearchMatcher.prepare(it, rules) }
            ?.takeUnless { it.isEmpty }
        val preparedAlbum = albumName?.let { FuzzySearchMatcher.prepare(it, rules) }
            ?.takeUnless { it.isEmpty }

        if (preparedTitle == null && preparedArtist == null && preparedAlbum == null) {
            return emptyList()
        }

        val scored = allSongs.mapNotNull { song ->
            var weightedSum = 0.0
            var weightTotal = 0.0

            if (preparedTitle != null) {
                val titleScore = FuzzySearchMatcher.scoreTextMatch(preparedTitle, song.title)
                if (titleScore < FuzzySearchMatcher.DEFAULT_THRESHOLD) return@mapNotNull null
                weightedSum += titleScore * 0.55
                weightTotal += 0.55
            }

            if (preparedArtist != null) {
                val artistScore = maxOf(
                    FuzzySearchMatcher.scoreTextMatch(preparedArtist, song.artistName),
                    FuzzySearchMatcher.scoreTextMatch(preparedArtist, song.albumArtist.orEmpty())
                )
                if (artistScore < FuzzySearchMatcher.DEFAULT_THRESHOLD) return@mapNotNull null
                weightedSum += artistScore * 0.30
                weightTotal += 0.30
            }

            if (preparedAlbum != null) {
                val albumScore = FuzzySearchMatcher.scoreTextMatch(preparedAlbum, song.albumName)
                if (albumScore < FuzzySearchMatcher.DEFAULT_THRESHOLD) return@mapNotNull null
                weightedSum += albumScore * 0.15
                weightTotal += 0.15
            }

            song to (weightedSum / weightTotal)
        }.sortedByDescending { it.second }

        if (scored.isEmpty()) {
            if (preparedTitle != null && (preparedArtist != null || preparedAlbum != null)) {
                val titleOnly = allSongs.mapNotNull { song ->
                    val score = FuzzySearchMatcher.scoreTextMatch(preparedTitle, song.title)
                    if (score >= 0.72) song to score else null
                }.sortedByDescending { it.second }
                if (titleOnly.isNotEmpty()) {
                    val topScore = titleOnly.first().second
                    val matches = titleOnly
                        .takeWhile { it.second >= topScore - 0.05 }
                        .take(15)
                        .map { it.first }
                    val first = matches.first()
                    return buildQueueAroundMatches(matches, allSongs.filter { it.artistId == first.artistId })
                }
            }
            return emptyList()
        }

        val topScore = scored.first().second
        val matches = scored
            .takeWhile { it.second >= topScore - 0.05 }
            .take(15)
            .map { it.first }
        val first = matches.first()
        val contextPool = when {
            preparedAlbum != null -> allSongs.filter { it.albumId == first.albumId }.sortedBy { it.trackNumber }
            else -> allSongs.filter { it.artistId == first.artistId }
        }
        return buildQueueAroundMatches(matches, contextPool)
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
