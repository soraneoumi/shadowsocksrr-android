package com.github.shadowsocks.database

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert

@Dao
interface ProfileDao {
    @Query("SELECT * FROM profiles ORDER BY userOrder ASC, id ASC")
    suspend fun getAll(): List<ProfileRecord>

    @Upsert
    suspend fun upsert(profile: ProfileRecord)

    @Upsert
    suspend fun upsertAll(profiles: List<ProfileRecord>)

    @Query("DELETE FROM profiles WHERE urlGroup = :group")
    suspend fun deleteByUrlGroup(group: String)

    @Query("DELETE FROM profiles WHERE id = :id")
    suspend fun deleteById(id: Int)
}
