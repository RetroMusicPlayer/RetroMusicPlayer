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
package code.name.monkey.retromusic.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

/**
 * DAO for [VaultItemEntity].
 *
 * Vault rows are deliberately decoupled from [PlayEventEntity]: statistics never need the
 * vault table, and the vault never needs the statistics tables. Anything that needs both
 * joins them in the repository layer.
 *
 * [insert] ignores conflicts so re-adding the same content (same [VaultItemEntity.sha256])
 * is a no-op instead of an error. A negative return value means "already present".
 */
@Dao
interface VaultItemDao {

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(item: VaultItemEntity): Long

    @Query("SELECT * FROM vault_items ORDER BY added_at DESC")
    suspend fun listAll(): List<VaultItemEntity>

    @Query("SELECT * FROM vault_items WHERE sha256 = :sha256 LIMIT 1")
    suspend fun findBySha256(sha256: String): VaultItemEntity?

    @Query("SELECT * FROM vault_items WHERE id = :id LIMIT 1")
    suspend fun findById(id: Long): VaultItemEntity?

    @Query("SELECT * FROM vault_items WHERE id IN (:ids)")
    suspend fun listByIds(ids: List<Long>): List<VaultItemEntity>

    @Query("DELETE FROM vault_items WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM vault_items")
    suspend fun clearAll()
}
