package com.github.shadowsocks.database

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "subscriptions")
data class SubscriptionRecord(
    @PrimaryKey
    val id: Int,
    val url: String,
    @ColumnInfo(name = "url_group")
    val urlGroup: String,
    val enabled: Boolean,
    @ColumnInfo(name = "last_updated")
    val lastUpdated: Long,
    @ColumnInfo(name = "user_order")
    val userOrder: Long,
)
