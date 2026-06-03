package com.github.shadowsocks.database

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert

@Dao
interface SubscriptionDao {
    @Query("SELECT * FROM subscriptions ORDER BY user_order ASC, id ASC")
    suspend fun getAll(): List<SubscriptionRecord>

    @Upsert
    suspend fun upsert(subscription: SubscriptionRecord)

    @Upsert
    suspend fun upsertAll(subscriptions: List<SubscriptionRecord>)

    @Query("DELETE FROM subscriptions WHERE url_group = :group")
    suspend fun deleteByUrlGroup(group: String)
}
