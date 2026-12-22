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
package code.name.monkey.retromusic.fragments.stats

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.core.app.ShareCompat
import androidx.core.content.FileProvider
import androidx.fragment.app.FragmentActivity
import code.name.monkey.retromusic.R
import java.io.File
import java.io.FileOutputStream

/**
 * Exporta una vista (tarjeta de estadísticas) como imagen PNG y la comparte.
 *
 * Usa [FileProvider] con la autoridad `${applicationId}` ya declarada en
 * `AndroidManifest.xml` + `res/xml/provider_paths.xml`.
 */
object StatsCardExporter {

    private const val FILE_NAME = "stats_card.png"

    /**
     * Dibuja [root] en un bitmap, lo guarda en el caché de la app y abre el selector de compartir.
     *
     * [context] debe ser una Activity para lanzar el intent de compartir.
     */
    fun exportAndShare(context: Context, root: View) {
        val bitmap = drawViewToBitmap(root)
        val file = saveBitmapToCache(context, bitmap)
        val uri = FileProvider.getUriForFile(context, context.packageName, file)

        // ShareCompat.IntentBuilder no expone addFlags: se aplica sobre el Intent ya construido.
        val intent = ShareCompat.IntentBuilder.from(context as FragmentActivity)
            .setType("image/png")
            .setStream(uri)
            .setSubject(context.getString(R.string.stats_share_subject))
            .intent
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)

        context.startActivity(
            Intent.createChooser(intent, context.getString(R.string.stats_share))
        )
    }

    private fun drawViewToBitmap(view: View): Bitmap {
        view.measure(
            View.MeasureSpec.makeMeasureSpec(view.width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(view.height, View.MeasureSpec.EXACTLY)
        )
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
        val bitmap = Bitmap.createBitmap(view.measuredWidth, view.measuredHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        view.draw(canvas)
        return bitmap
    }

    private fun saveBitmapToCache(context: Context, bitmap: Bitmap): File {
        val cacheDir = context.cacheDir
        val file = File(cacheDir, FILE_NAME)
        FileOutputStream(file).use { stream ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 90, stream)
        }
        return file
    }
}
