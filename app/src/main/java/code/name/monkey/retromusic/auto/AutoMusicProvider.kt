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
package code.name.monkey.retromusic.auto

import android.content.Context
import android.content.res.Resources
import android.os.Bundle
import android.support.v4.media.MediaBrowserCompat
import code.name.monkey.retromusic.R
import code.name.monkey.retromusic.db.toSongs
import code.name.monkey.retromusic.helper.FuzzySearchMatcher
import code.name.monkey.retromusic.helper.SearchQueryHelper
import code.name.monkey.retromusic.helper.VoiceSearchLocales
import code.name.monkey.retromusic.model.CategoryInfo
import code.name.monkey.retromusic.model.Song
import code.name.monkey.retromusic.repository.*
import code.name.monkey.retromusic.service.MusicService
import code.name.monkey.retromusic.util.MusicUtil
import code.name.monkey.retromusic.util.PreferenceUtil
import java.lang.ref.WeakReference


/**
 * Created by Beesham Sarendranauth (Beesham)
 */
class AutoMusicProvider(
    private val mContext: Context,
    private val songsRepository: SongRepository,
    private val albumsRepository: AlbumRepository,
    private val artistsRepository: ArtistRepository,
    private val genresRepository: GenreRepository,
    private val playlistsRepository: PlaylistRepository,
    private val topPlayedRepository: TopPlayedRepository,
    private val repository: Repository
) {
    private var mMusicService: WeakReference<MusicService>? = null

    fun setMusicService(service: MusicService) {
        mMusicService = WeakReference(service)
    }

    suspend fun getChildren(mediaId: String?, resources: Resources): List<MediaBrowserCompat.MediaItem> {
        val mediaItems: MutableList<MediaBrowserCompat.MediaItem> = ArrayList()
        when (mediaId) {
            AutoMediaIDHelper.MEDIA_ID_ROOT -> {
                mediaItems.addAll(getRootChildren(resources))
            }
            AutoMediaIDHelper.MEDIA_ID_MUSICS_BY_PLAYLIST -> {
                val roomPlaylists = repository.fetchPlaylistWithSongs()
                if (roomPlaylists.isNotEmpty()) {
                    for (playlist in roomPlaylists) {
                        mediaItems.add(
                            AutoMediaItem.with(mContext)
                                .path(
                                    AutoMediaIDHelper.MEDIA_ID_MUSICS_BY_PLAYLIST,
                                    playlist.playlistEntity.playListId
                                )
                                .icon(R.drawable.ic_playlist_play)
                                .title(playlist.playlistEntity.playlistName)
                                .subTitle(
                                    MusicUtil.getPlaylistInfoString(
                                        mContext,
                                        playlist.songs.toSongs()
                                    )
                                )
                                .asPlayable()
                                .build()
                        )
                    }
                } else {
                    for (playlist in playlistsRepository.playlists()) {
                        mediaItems.add(
                            AutoMediaItem.with(mContext)
                                .path(AutoMediaIDHelper.MEDIA_ID_MUSICS_BY_PLAYLIST, playlist.id)
                                .icon(R.drawable.ic_playlist_play)
                                .title(playlist.name)
                                .subTitle(playlist.getInfoString(mContext))
                                .asPlayable()
                                .build()
                        )
                    }
                }
            }
            AutoMediaIDHelper.MEDIA_ID_MUSICS_BY_ALBUM -> for (album in albumsRepository.albums()) {
                mediaItems.add(
                    AutoMediaItem.with(mContext)
                        .path(mediaId, album.id)
                        .title(album.title)
                        .subTitle(album.albumArtist ?: album.artistName)
                        .icon(MusicUtil.getMediaStoreAlbumCoverUri(album.id))
                        .asPlayable()
                        .build()
                )
            }
            AutoMediaIDHelper.MEDIA_ID_MUSICS_BY_ARTIST -> for (artist in artistsRepository.artists()) {
                mediaItems.add(
                    AutoMediaItem.with(mContext)
                        .asPlayable()
                        .path(mediaId, artist.id)
                        .title(artist.name)
                        .build()
                )
            }
            AutoMediaIDHelper.MEDIA_ID_MUSICS_BY_ALBUM_ARTIST -> for (artist in artistsRepository.albumArtists()) {
                mediaItems.add(
                    AutoMediaItem.with(mContext)
                        .asPlayable()
                        // we just pass album id here as we don't have album artist id's
                        .path(mediaId, artist.safeGetFirstAlbum().id)
                        .title(artist.name)
                        .build()
                )
            }
            AutoMediaIDHelper.MEDIA_ID_MUSICS_BY_GENRE -> for (genre in genresRepository.genres()) {
                mediaItems.add(
                    AutoMediaItem.with(mContext)
                        .asPlayable()
                        .path(mediaId, genre.id)
                        .title(genre.name)
                        .build()
                )
            }
            AutoMediaIDHelper.MEDIA_ID_MUSICS_BY_QUEUE ->
                mMusicService?.get()?.playingQueue
                    ?.let {
                        for (song in ArrayList(it)) {
                            mediaItems.add(
                                AutoMediaItem.with(mContext)
                                    .asPlayable()
                                    .path(mediaId, song.id)
                                    .title(song.title)
                                    .subTitle(song.artistName)
                                    .icon(MusicUtil.getMediaStoreAlbumCoverUri(song.albumId))
                                    .build()
                            )
                        }
                    }
            else -> {
                getPlaylistChildren(mediaId, mediaItems)
            }
        }
        return mediaItems
    }

    suspend fun search(
        query: String,
        extras: Bundle?,
        resources: Resources
    ): List<MediaBrowserCompat.MediaItem> {
        val mediaItems = ArrayList<MediaBrowserCompat.MediaItem>()
        val trimmedQuery = query.trim()

        val songsTitle = resources.getString(R.string.songs)
        SearchQueryHelper.getSongs(trimmedQuery, extras).take(25).forEach { song ->
            mediaItems.add(
                AutoMediaItem.with(mContext)
                    .asPlayable()
                    .path(AutoMediaIDHelper.MEDIA_ID_MUSICS_BY_SONGS, song.id)
                    .title(song.title)
                    .subTitle(song.artistName)
                    .icon(MusicUtil.getMediaStoreAlbumCoverUri(song.albumId))
                    .groupTitle(songsTitle)
                    .build()
            )
        }

        if (trimmedQuery.isNotEmpty()) {
            val rules = VoiceSearchLocales.rulesFor(mContext)
            val prepared = FuzzySearchMatcher.prepare(trimmedQuery, rules)
            val threshold = FuzzySearchMatcher.DEFAULT_THRESHOLD

            val artistsTitle = resources.getString(R.string.artists)
            artistsRepository.artists()
                .mapNotNull { artist ->
                    val score = FuzzySearchMatcher.scoreTextMatch(prepared, artist.name)
                    if (score >= threshold) artist to score else null
                }
                .sortedByDescending { it.second }
                .take(10)
                .forEach { (artist, _) ->
                    mediaItems.add(
                        AutoMediaItem.with(mContext)
                            .asPlayable()
                            .path(AutoMediaIDHelper.MEDIA_ID_MUSICS_BY_ARTIST, artist.id)
                            .title(artist.name)
                            .groupTitle(artistsTitle)
                            .build()
                    )
                }

            val albumsTitle = resources.getString(R.string.albums)
            albumsRepository.albums()
                .mapNotNull { album ->
                    val score = FuzzySearchMatcher.scoreTextMatch(prepared, album.title)
                    if (score >= threshold) album to score else null
                }
                .sortedByDescending { it.second }
                .take(10)
                .forEach { (album, _) ->
                    mediaItems.add(
                        AutoMediaItem.with(mContext)
                            .asPlayable()
                            .path(AutoMediaIDHelper.MEDIA_ID_MUSICS_BY_ALBUM, album.id)
                            .title(album.title)
                            .subTitle(album.albumArtist ?: album.artistName)
                            .icon(MusicUtil.getMediaStoreAlbumCoverUri(album.id))
                            .groupTitle(albumsTitle)
                            .build()
                    )
                }

            val playlistsTitle = resources.getString(R.string.playlists)
            repository.fetchPlaylistWithSongs()
                .mapNotNull { playlist ->
                    val score = FuzzySearchMatcher.scoreTextMatch(
                        prepared,
                        playlist.playlistEntity.playlistName
                    )
                    if (score >= threshold) playlist to score else null
                }
                .sortedByDescending { it.second }
                .take(10)
                .forEach { (playlist, _) ->
                    mediaItems.add(
                        AutoMediaItem.with(mContext)
                            .asPlayable()
                            .path(
                                AutoMediaIDHelper.MEDIA_ID_MUSICS_BY_PLAYLIST,
                                playlist.playlistEntity.playListId
                            )
                            .icon(R.drawable.ic_playlist_play)
                            .title(playlist.playlistEntity.playlistName)
                            .subTitle(
                                MusicUtil.getPlaylistInfoString(
                                    mContext,
                                    playlist.songs.toSongs()
                                )
                            )
                            .groupTitle(playlistsTitle)
                            .build()
                    )
                }

            val genresTitle = resources.getString(R.string.genres)
            genresRepository.genres()
                .mapNotNull { genre ->
                    val score = FuzzySearchMatcher.scoreTextMatch(prepared, genre.name)
                    if (score >= threshold) genre to score else null
                }
                .sortedByDescending { it.second }
                .take(10)
                .forEach { (genre, _) ->
                    mediaItems.add(
                        AutoMediaItem.with(mContext)
                            .asPlayable()
                            .path(AutoMediaIDHelper.MEDIA_ID_MUSICS_BY_GENRE, genre.id)
                            .title(genre.name)
                            .groupTitle(genresTitle)
                            .build()
                    )
                }
        }

        return mediaItems
    }

    private fun getPlaylistChildren(
        mediaId: String?,
        mediaItems: MutableList<MediaBrowserCompat.MediaItem>
    ) {
        val songs = when (mediaId) {
            AutoMediaIDHelper.MEDIA_ID_MUSICS_BY_TOP_TRACKS -> {
                topPlayedRepository.topTracks()
            }
            AutoMediaIDHelper.MEDIA_ID_MUSICS_BY_HISTORY -> {
                topPlayedRepository.recentlyPlayedTracks()
            }
            AutoMediaIDHelper.MEDIA_ID_MUSICS_BY_SUGGESTIONS -> {
                topPlayedRepository.notRecentlyPlayedTracks().take(8)
            }
            else -> {
                emptyList()
            }
        }
        songs.forEach { song ->
            mediaItems.add(
                getPlayableSong(mediaId, song)
            )
        }
    }

    private fun getRootChildren(resources: Resources): List<MediaBrowserCompat.MediaItem> {
        val mediaItems: MutableList<MediaBrowserCompat.MediaItem> = ArrayList()
        val libraryCategories = PreferenceUtil.libraryCategory
        libraryCategories.forEach {
            if (it.visible) {
                when (it.category) {
                    CategoryInfo.Category.Albums -> {
                        mediaItems.add(
                            AutoMediaItem.with(mContext)
                                .asBrowsable()
                                .path(AutoMediaIDHelper.MEDIA_ID_MUSICS_BY_ALBUM)
                                .gridLayout(true)
                                .icon(R.drawable.ic_album)
                                .title(resources.getString(R.string.albums)).build()
                        )
                    }
                    CategoryInfo.Category.Artists -> {
                        if (PreferenceUtil.albumArtistsOnly) {
                            mediaItems.add(
                                AutoMediaItem.with(mContext)
                                    .asBrowsable()
                                    .path(AutoMediaIDHelper.MEDIA_ID_MUSICS_BY_ALBUM_ARTIST)
                                    .icon(R.drawable.ic_album_artist)
                                    .title(resources.getString(R.string.album_artist)).build()
                            )
                        } else {
                            mediaItems.add(
                                AutoMediaItem.with(mContext)
                                    .asBrowsable()
                                    .path(AutoMediaIDHelper.MEDIA_ID_MUSICS_BY_ARTIST)
                                    .icon(R.drawable.ic_artist)
                                    .title(resources.getString(R.string.artists)).build()
                            )
                        }
                    }
                    CategoryInfo.Category.Genres -> {
                        mediaItems.add(
                            AutoMediaItem.with(mContext)
                                .asBrowsable()
                                .path(AutoMediaIDHelper.MEDIA_ID_MUSICS_BY_GENRE)
                                .icon(R.drawable.ic_guitar)
                                .title(resources.getString(R.string.genres)).build()
                        )
                    }
                    CategoryInfo.Category.Playlists -> {
                        mediaItems.add(
                            AutoMediaItem.with(mContext)
                                .asBrowsable()
                                .path(AutoMediaIDHelper.MEDIA_ID_MUSICS_BY_PLAYLIST)
                                .icon(R.drawable.ic_playlist_play)
                                .title(resources.getString(R.string.playlists)).build()
                        )
                    }
                    else -> {
                    }
                }
            }
        }
        mediaItems.add(
            AutoMediaItem.with(mContext)
                .asPlayable()
                .path(AutoMediaIDHelper.MEDIA_ID_MUSICS_BY_SHUFFLE)
                .icon(R.drawable.ic_shuffle)
                .title(resources.getString(R.string.action_shuffle_all))
                .subTitle(MusicUtil.getPlaylistInfoString(mContext, songsRepository.songs()))
                .build()
        )
        val currentQueue = mMusicService?.get()?.playingQueue?.let { ArrayList(it) } ?: emptyList()
        mediaItems.add(
            AutoMediaItem.with(mContext)
                .asBrowsable()
                .path(AutoMediaIDHelper.MEDIA_ID_MUSICS_BY_QUEUE)
                .icon(R.drawable.ic_queue_music)
                .title(resources.getString(R.string.queue))
                .subTitle(MusicUtil.getPlaylistInfoString(mContext, currentQueue))
                .asBrowsable().build()
        )
        mediaItems.add(
            AutoMediaItem.with(mContext)
                .asBrowsable()
                .path(AutoMediaIDHelper.MEDIA_ID_MUSICS_BY_TOP_TRACKS)
                .icon(R.drawable.ic_trending_up)
                .title(resources.getString(R.string.my_top_tracks))
                .subTitle(
                    MusicUtil.getPlaylistInfoString(
                        mContext,
                        topPlayedRepository.topTracks()
                    )
                )
                .asBrowsable().build()
        )
        mediaItems.add(
            AutoMediaItem.with(mContext)
                .asBrowsable()
                .path(AutoMediaIDHelper.MEDIA_ID_MUSICS_BY_SUGGESTIONS)
                .icon(R.drawable.ic_face)
                .title(resources.getString(R.string.suggestion_songs))
                .subTitle(
                    MusicUtil.getPlaylistInfoString(
                        mContext,
                        topPlayedRepository.notRecentlyPlayedTracks().takeIf {
                            it.size > 9
                        } ?: emptyList()
                    )
                )
                .asBrowsable().build()
        )
        mediaItems.add(
            AutoMediaItem.with(mContext)
                .asBrowsable()
                .path(AutoMediaIDHelper.MEDIA_ID_MUSICS_BY_HISTORY)
                .icon(R.drawable.ic_history)
                .title(resources.getString(R.string.history))
                .subTitle(
                    MusicUtil.getPlaylistInfoString(
                        mContext,
                        topPlayedRepository.recentlyPlayedTracks()
                    )
                )
                .asBrowsable().build()
        )
        return mediaItems
    }

    private fun getPlayableSong(mediaId: String?, song: Song): MediaBrowserCompat.MediaItem {
        return AutoMediaItem.with(mContext)
            .asPlayable()
            .path(mediaId, song.id)
            .title(song.title)
            .subTitle(song.artistName)
            .icon(MusicUtil.getMediaStoreAlbumCoverUri(song.albumId))
            .build()
    }
}
