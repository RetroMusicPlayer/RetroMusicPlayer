package code.name.monkey.retromusic.auto

import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.support.v4.media.MediaBrowserCompat
import android.support.v4.media.MediaDescriptionCompat
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.drawable.toBitmap
import androidx.media.utils.MediaConstants


internal object AutoMediaItem {
    fun with(context: Context): Builder {
        return Builder(context)
    }

    internal class Builder(private val mContext: Context) {
        private var mBuilder: MediaDescriptionCompat.Builder?
        private var mExtras: Bundle? = null
        private var mFlags = 0

        fun path(fullPath: String): Builder {
            mBuilder?.setMediaId(fullPath)
            return this
        }

        fun path(path: String?, id: Long): Builder {
            return path(AutoMediaIDHelper.createMediaID(id.toString(), path))
        }

        fun title(title: String): Builder {
            mBuilder?.setTitle(title)
            return this
        }

        fun subTitle(subTitle: String): Builder {
            mBuilder?.setSubtitle(subTitle)
            return this
        }

        fun icon(uri: Uri?): Builder {
            mBuilder?.setIconUri(uri)
            return this
        }

        fun icon(iconDrawableId: Int): Builder {
            mBuilder?.setIconBitmap(
                ResourcesCompat.getDrawable(
                    mContext.resources,
                    iconDrawableId,
                    mContext.theme
                )?.toBitmap()
            )
            return this
        }

        fun gridLayout(isGrid: Boolean): Builder {
            val extras = mExtras ?: Bundle().also { mExtras = it }
            extras.putBoolean(CONTENT_STYLE_SUPPORTED, true)
            extras.putInt(
                CONTENT_STYLE_BROWSABLE_HINT,
                if (isGrid) CONTENT_STYLE_GRID_ITEM_HINT_VALUE
                else CONTENT_STYLE_LIST_ITEM_HINT_VALUE
            )
            extras.putInt(
                CONTENT_STYLE_PLAYABLE_HINT,
                if (isGrid) CONTENT_STYLE_GRID_ITEM_HINT_VALUE
                else CONTENT_STYLE_LIST_ITEM_HINT_VALUE
            )
            return this
        }

        fun groupTitle(groupTitle: String): Builder {
            val extras = mExtras ?: Bundle().also { mExtras = it }
            extras.putString(
                MediaConstants.DESCRIPTION_EXTRAS_KEY_CONTENT_STYLE_GROUP_TITLE,
                groupTitle
            )
            return this
        }

        fun asBrowsable(): Builder {
            mFlags = mFlags or MediaBrowserCompat.MediaItem.FLAG_BROWSABLE
            return this
        }

        fun asPlayable(): Builder {
            mFlags = mFlags or MediaBrowserCompat.MediaItem.FLAG_PLAYABLE
            return this
        }

        fun build(): MediaBrowserCompat.MediaItem {
            mExtras?.let { mBuilder?.setExtras(it) }
            val result = MediaBrowserCompat.MediaItem(mBuilder!!.build(), mFlags)
            mBuilder = null
            mExtras = null
            mFlags = 0
            return result
        }

        init {
            mBuilder = MediaDescriptionCompat.Builder()
        }

        companion object {
            // Hints - see https://developer.android.com/training/cars/media#default-content-style
            const val CONTENT_STYLE_SUPPORTED = "android.media.browse.CONTENT_STYLE_SUPPORTED"
            const val CONTENT_STYLE_BROWSABLE_HINT = "android.media.browse.CONTENT_STYLE_BROWSABLE_HINT"
            const val CONTENT_STYLE_PLAYABLE_HINT = "android.media.browse.CONTENT_STYLE_PLAYABLE_HINT"
            const val CONTENT_STYLE_LIST_ITEM_HINT_VALUE = 1
            const val CONTENT_STYLE_GRID_ITEM_HINT_VALUE = 2
        }
    }
}
