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
package code.name.monkey.retromusic.adapter.song

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.ColorStateList
import android.content.res.Resources
import android.graphics.Typeface
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.core.os.bundleOf
import androidx.core.view.isGone
import androidx.core.view.isVisible
import androidx.fragment.app.FragmentActivity
import androidx.localbroadcastmanager.content.LocalBroadcastManager
import androidx.navigation.findNavController
import androidx.recyclerview.widget.RecyclerView
import code.name.monkey.retromusic.EXTRA_ALBUM_ID
import code.name.monkey.retromusic.R
import code.name.monkey.retromusic.adapter.base.AbsMultiSelectAdapter
import code.name.monkey.retromusic.adapter.base.MediaEntryViewHolder
import code.name.monkey.retromusic.extensions.accentColor
import code.name.monkey.retromusic.glide.RetroGlideExtension
import code.name.monkey.retromusic.glide.RetroGlideExtension.asBitmapPalette
import code.name.monkey.retromusic.glide.RetroGlideExtension.songCoverOptions
import code.name.monkey.retromusic.glide.RetroMusicColoredTarget
import code.name.monkey.retromusic.helper.MusicPlayerRemote
import code.name.monkey.retromusic.helper.SortOrder
import code.name.monkey.retromusic.helper.menu.SongMenuHelper
import code.name.monkey.retromusic.helper.menu.SongsMenuHelper
import code.name.monkey.retromusic.model.Song
import code.name.monkey.retromusic.service.MusicService.Companion.META_CHANGED
import code.name.monkey.retromusic.service.MusicService.Companion.PLAY_STATE_CHANGED
import code.name.monkey.retromusic.service.MusicService.Companion.QUEUE_CHANGED
import code.name.monkey.retromusic.util.ArtistSeparator
import code.name.monkey.retromusic.util.MusicUtil
import code.name.monkey.retromusic.util.PreferenceUtil
import code.name.monkey.retromusic.util.RetroUtil
import code.name.monkey.retromusic.util.color.MediaNotificationProcessor
import com.bumptech.glide.Glide
import me.zhanghai.android.fastscroll.PopupTextProvider

/**
 * Created by hemanths on 13/08/17.
 */

open class SongAdapter(
    override val activity: FragmentActivity,
    var dataSet: MutableList<Song>,
    protected var itemLayoutRes: Int,
    showSectionName: Boolean = true
) : AbsMultiSelectAdapter<SongAdapter.ViewHolder, Song>(
    activity,
    R.menu.menu_media_selection
), PopupTextProvider {

    private var showSectionName = true
    private val attachedRecyclerViews = mutableSetOf<RecyclerView>()
    private val windowAttachedRecyclerViews = mutableSetOf<RecyclerView>()
    private var metaReceiverRegistered = false
    private var lastPlayingSongId: Long = MusicPlayerRemote.currentSong.id

    private val playingMetaReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == META_CHANGED ||
                intent.action == PLAY_STATE_CHANGED ||
                intent.action == QUEUE_CHANGED
            ) {
                updatePlayingSongHighlight()
            }
        }
    }

    private val recyclerViewAttachListener = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(view: View) {
            (view as? RecyclerView)?.let {
                windowAttachedRecyclerViews.add(it)
                updatePlayingMetaRegistration()
                updatePlayingSongHighlight()
            }
        }

        override fun onViewDetachedFromWindow(view: View) {
            (view as? RecyclerView)?.let {
                windowAttachedRecyclerViews.remove(it)
                updatePlayingMetaRegistration()
            }
        }
    }

    init {
        this.showSectionName = showSectionName
        this.setHasStableIds(true)
    }

    override fun onAttachedToRecyclerView(recyclerView: RecyclerView) {
        super.onAttachedToRecyclerView(recyclerView)
        if (attachedRecyclerViews.add(recyclerView)) {
            recyclerView.addOnAttachStateChangeListener(recyclerViewAttachListener)
            if (recyclerView.isAttachedToWindow) {
                windowAttachedRecyclerViews.add(recyclerView)
            }
            updatePlayingMetaRegistration()
            if (recyclerView.isAttachedToWindow) {
                updatePlayingSongHighlight()
            }
        }
    }

    override fun onDetachedFromRecyclerView(recyclerView: RecyclerView) {
        if (attachedRecyclerViews.remove(recyclerView)) {
            recyclerView.removeOnAttachStateChangeListener(recyclerViewAttachListener)
            windowAttachedRecyclerViews.remove(recyclerView)
            updatePlayingMetaRegistration()
        }
        super.onDetachedFromRecyclerView(recyclerView)
    }

    private fun updatePlayingMetaRegistration() {
        val shouldRegister = windowAttachedRecyclerViews.isNotEmpty()
        if (shouldRegister == metaReceiverRegistered) return

        val broadcastManager = LocalBroadcastManager.getInstance(activity)
        if (shouldRegister) {
            val filter = IntentFilter().apply {
                addAction(META_CHANGED)
                addAction(PLAY_STATE_CHANGED)
                addAction(QUEUE_CHANGED)
            }
            broadcastManager.registerReceiver(playingMetaReceiver, filter)
        } else {
            broadcastManager.unregisterReceiver(playingMetaReceiver)
        }
        metaReceiverRegistered = shouldRegister
    }

    private fun updatePlayingSongHighlight() {
        val currentPlayingSongId = MusicPlayerRemote.currentSong.id
        if (currentPlayingSongId == lastPlayingSongId) return

        val previousPlayingSongId = lastPlayingSongId
        lastPlayingSongId = currentPlayingSongId

        if (!shouldRefreshPlayingSong()) return

        dataSet.forEachIndexed { index, song ->
            if (song.id == previousPlayingSongId || song.id == currentPlayingSongId) {
                notifyItemChanged(getAdapterPositionForSong(index))
            }
        }
    }

    protected open fun shouldRefreshPlayingSong(): Boolean = true

    protected open fun getAdapterPositionForSong(position: Int): Int = position

    open fun swapDataSet(dataSet: List<Song>) {
        this.dataSet = ArrayList(dataSet)
        notifyDataSetChanged()
    }

    override fun getItemId(position: Int): Long {
        return dataSet[position].id
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view =
            try {
                LayoutInflater.from(activity).inflate(itemLayoutRes, parent, false)
            } catch (e: Resources.NotFoundException) {
                LayoutInflater.from(activity).inflate(R.layout.item_list, parent, false)
            }
        return createViewHolder(view)
    }

    protected open fun createViewHolder(view: View): ViewHolder {
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val song = dataSet[position]
        val isChecked = isChecked(song)
        holder.itemView.isActivated = isChecked
        holder.menu?.isGone = isChecked
        holder.title?.text = getSongTitle(song)
        
        // Format artist names using ArtistSeparator
        val formattedArtistName = ArtistSeparator.split(getSongText(song)).joinToString(", ")
        holder.text?.text = formattedArtistName
        holder.text2?.text = formattedArtistName

        if (MusicPlayerRemote.currentSong.id == song.id) {
            val context = holder.title?.context
            val textcolor = context?.accentColor()
            textcolor?.toInt()?.toInt()?.let { holder.title?.setTextColor(it) }
            textcolor?.let { holder.text?.setTextColor(it) }
            holder.title?.setTypeface(null, Typeface.BOLD)
            holder.text?.setTypeface(null, Typeface.BOLD)

        } else {
            val outValue = TypedValue()
            activity.theme.resolveAttribute(android.R.attr.textColorPrimary, outValue, true)
            val normalColor = if (outValue.resourceId != 0) {
                ContextCompat.getColor(activity, outValue.resourceId)
            } else {
                outValue.data
            }
            holder.title?.setTextColor(normalColor)
            holder.text?.setTextColor(normalColor)
            holder.title?.setTypeface(null, Typeface.NORMAL)
            holder.text?.setTypeface(null, Typeface.NORMAL)
        }
        loadAlbumCover(song, holder)
        val landscape = RetroUtil.isLandscape
        if ((PreferenceUtil.songGridSize > 2 && !landscape) || (PreferenceUtil.songGridSizeLand > 5 && landscape)) {
            holder.menu?.isVisible = false
        }
    }

    private fun setColors(color: MediaNotificationProcessor, holder: ViewHolder) {
        if (holder.paletteColorContainer != null) {
            holder.title?.setTextColor(color.primaryTextColor)
            holder.text?.setTextColor(color.secondaryTextColor)
            holder.paletteColorContainer?.setBackgroundColor(color.backgroundColor)
            holder.menu?.imageTintList = ColorStateList.valueOf(color.primaryTextColor)
        }
        holder.mask?.backgroundTintList = ColorStateList.valueOf(color.primaryTextColor)
    }

    protected open fun loadAlbumCover(song: Song, holder: ViewHolder) {
        if (holder.image == null) {
            return
        }
        Glide.with(activity)
            .asBitmapPalette()
            .songCoverOptions(song)
            .load(RetroGlideExtension.getSongModel(song))
            .into(object : RetroMusicColoredTarget(holder.image!!) {
                override fun onColorReady(colors: MediaNotificationProcessor) {
                    setColors(colors, holder)
                }
            })
    }

    private fun getSongTitle(song: Song): String {
        return song.title
    }

    private fun getSongText(song: Song): String {
        return song.artistName
    }

    private fun getSongText2(song: Song): String {
        return song.albumName
    }

    override fun getItemCount(): Int {
        return dataSet.size
    }

    override fun getIdentifier(position: Int): Song? {
        return dataSet[position]
    }

    override fun getName(model: Song): String {
        return model.title
    }

    override fun onMultipleItemAction(menuItem: MenuItem, selection: List<Song>) {
        SongsMenuHelper.handleMenuClick(activity, selection, menuItem.itemId)
    }

    override fun getPopupText(position: Int): String {
        val sectionName: String? = when (PreferenceUtil.songSortOrder) {
            SortOrder.SongSortOrder.SONG_DEFAULT -> return MusicUtil.getSectionName(
                dataSet[position].title,
                true
            )

            SortOrder.SongSortOrder.SONG_A_Z, SortOrder.SongSortOrder.SONG_Z_A -> dataSet[position].title
            SortOrder.SongSortOrder.SONG_ALBUM -> dataSet[position].albumName
            SortOrder.SongSortOrder.SONG_ARTIST -> dataSet[position].artistName
            SortOrder.SongSortOrder.SONG_YEAR -> return MusicUtil.getYearString(dataSet[position].year)
            SortOrder.SongSortOrder.COMPOSER -> dataSet[position].composer
            SortOrder.SongSortOrder.SONG_ALBUM_ARTIST -> dataSet[position].albumArtist
            else -> {
                return ""
            }
        }
        return MusicUtil.getSectionName(sectionName)
    }

    open inner class ViewHolder(itemView: View) : MediaEntryViewHolder(itemView) {
        protected open var songMenuRes = SongMenuHelper.MENU_RES
        protected open val song: Song
            get() = dataSet[layoutPosition]

        init {
            menu?.setOnClickListener(object : SongMenuHelper.OnClickSongMenu(activity) {
                override val song: Song
                    get() = this@ViewHolder.song

                override val menuRes: Int
                    get() = songMenuRes

                override fun onMenuItemClick(item: MenuItem): Boolean {
                    return onSongMenuItemClick(item) || super.onMenuItemClick(item)
                }
            })
        }

        protected open fun onSongMenuItemClick(item: MenuItem): Boolean {
            if (image != null && image!!.isVisible) {
                when (item.itemId) {
                    R.id.action_go_to_album -> {
                        activity.findNavController(R.id.fragment_container)
                            .navigate(
                                R.id.albumDetailsFragment,
                                bundleOf(EXTRA_ALBUM_ID to song.albumId)
                            )
                        return true
                    }
                }
            }
            return false
        }

        override fun onClick(v: View?) {
            if (isInQuickSelectMode) {
                toggleChecked(layoutPosition)
            } else {
                MusicPlayerRemote.openQueueKeepShuffleMode(dataSet, layoutPosition, true)
            }
        }

        override fun onLongClick(v: View?): Boolean {
            println("Long click")
            return toggleChecked(layoutPosition)
        }
    }

    companion object {
        val TAG: String = SongAdapter::class.java.simpleName
    }
}
