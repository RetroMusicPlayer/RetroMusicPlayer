/*
 * Copyright (c) 2026 RetroMusicPlayer contributors.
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

package code.name.monkey.retromusic.adapter.rename

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import code.name.monkey.retromusic.R
import code.name.monkey.retromusic.databinding.ItemRenamePreviewBinding
import code.name.monkey.retromusic.repository.RenamePreview
import code.name.monkey.retromusic.repository.RenameStatus

/**
 * Adaptador de la tabla de preview de renombrado.
 * Muestra una fila por canción: nombre actual → nombre propuesto + estado.
 * Las filas no son seleccionables: el usuario confirma en masa con el botón Aplicar.
 */
class RenamePreviewAdapter :
    ListAdapter<RenamePreview, RenamePreviewAdapter.ViewHolder>(RenameDiffCallback()) {

    class ViewHolder(val binding: ItemRenamePreviewBinding) :
        RecyclerView.ViewHolder(binding.root) {
        fun bind(preview: RenamePreview) {
            binding.currentName.text = preview.currentFileName
            binding.proposedName.text = preview.newFileName
            binding.statusText.text = when (preview.status) {
                is RenameStatus.Ok -> preview.itemContext.getString(R.string.rename_status_ok)
                is RenameStatus.SkipSameName -> preview.itemContext.getString(R.string.rename_status_same)
                is RenameStatus.SkipCollision -> preview.itemContext.getString(
                    R.string.rename_status_collision,
                    preview.status.reason
                )
                is RenameStatus.SkipVault -> preview.itemContext.getString(R.string.rename_status_vault)
                is RenameStatus.SkipReadonly -> preview.itemContext.getString(R.string.rename_status_readonly)
                is RenameStatus.Error -> preview.itemContext.getString(
                    R.string.rename_status_error,
                    preview.status.reason
                )
            }
            // Colorea el nombre propuesto según el estado.
            val context = binding.root.context
            val color = when (preview.status) {
                is RenameStatus.Ok -> android.R.attr.textColorPrimary
                else -> android.R.attr.textColorSecondary
            }
            binding.proposedName.setTextColor(
                context.resources.getColor(color, context.theme)
            )
            binding.executePendingBindings()
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemRenamePreviewBinding.inflate(
            LayoutInflater.from(parent.context), parent, false
        )
        return ViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    private object RenameDiffCallback : DiffUtil.ItemCallback<RenamePreview>() {
        override fun areItemsTheSame(oldItem: RenamePreview, newItem: RenamePreview): Boolean =
            oldItem.song.id == newItem.song.id

        override fun areContentsTheSame(oldItem: RenamePreview, newItem: RenamePreview): Boolean =
            oldItem == newItem
    }
}
