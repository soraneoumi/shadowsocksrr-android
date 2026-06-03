package com.github.shadowsocks.database

import android.app.Application
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import com.github.shadowsocks.core.data.entity.ProfileEntity
import java.io.File

data class LegacyMigrationResult(
    val profiles: List<ProfileEntity>,
    val selectedProfileId: Int?,
)

object LegacyProfileMigrator {
    private const val LEGACY_DB_NAME = "profile.db"
    private val legacyPreferenceNames = listOf(
        "in.zhaoj.shadowsocksrr_preferences",
        "com.github.shadowsocks_preferences",
    )

    fun import(application: Application): LegacyMigrationResult {
        val databaseFile = application.getDatabasePath(LEGACY_DB_NAME)
        if (!databaseFile.exists()) {
            return LegacyMigrationResult(emptyList(), null)
        }

        val database = SQLiteDatabase.openDatabase(databaseFile.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
        database.use { sqlite ->
            val profiles = if (sqlite.hasTable("profile")) sqlite.readProfiles() else emptyList()
            val selectedProfileId = readSelectedProfileId(application)
            return LegacyMigrationResult(profiles, selectedProfileId)
        }
    }

    private fun readSelectedProfileId(context: Context): Int? {
        for (name in legacyPreferenceNames) {
            val preferences = context.getSharedPreferences(name, Context.MODE_PRIVATE)
            if (preferences.contains("profileId")) {
                val value = preferences.getInt("profileId", -1)
                if (value > 0) return value
            }
        }
        return null
    }

    private fun SQLiteDatabase.readProfiles(): List<ProfileEntity> {
        val query = """
            SELECT * FROM profile
            ORDER BY CASE WHEN userOrder IS NULL THEN id ELSE userOrder END ASC, id ASC
        """.trimIndent()
        return rawQuery(query, null).useCursor { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add(
                        ProfileEntity(
                            id = cursor.int("id", 0),
                            name = cursor.string("name", "Untitled"),
                            host = cursor.string("host", ""),
                            localPort = cursor.int("localPort", 1080),
                            remotePort = cursor.int("remotePort", 8388),
                            password = cursor.string("password", ""),
                            protocol = cursor.string("protocol", "auth_chain_d"),
                            protocolParam = cursor.string("protocol_param", ""),
                            obfs = cursor.string("obfs", "tls1.2_ticket_auth"),
                            obfsParam = cursor.string("obfs_param", ""),
                            method = cursor.string("method", "none"),
                            route = cursor.string("route", "all_proxy"),
                            proxyApps = cursor.boolean("proxyApps", false),
                            bypass = cursor.boolean("bypass", false),
                            udpdns = cursor.boolean("udpdns", true),
                            urlGroup = cursor.string("url_group", ""),
                            dns = cursor.string("dns", "8.8.8.8:53"),
                            chinaDns = cursor.string("china_dns", "223.5.5.5:53"),
                            ipv6 = cursor.boolean("ipv6", false),
                            individual = cursor.string("individual", ""),
                            tx = cursor.long("tx", 0L),
                            rx = cursor.long("rx", 0L),
                            elapsed = cursor.long("elapsed", 0L),
                            date = cursor.stringOrNull("date"),
                            userOrder = cursor.long("userOrder", 0L),
                            auth = cursor.boolean("auth", false),
                        ),
                    )
                }
            }
        }
    }

    private fun SQLiteDatabase.hasTable(name: String): Boolean {
        return rawQuery(
            "SELECT name FROM sqlite_master WHERE type='table' AND name=?",
            arrayOf(name),
        ).useCursor { it.moveToFirst() }
    }
}

private inline fun <T> Cursor.useCursor(block: (Cursor) -> T): T {
    return use { block(it) }
}

private fun Cursor.index(name: String): Int = getColumnIndex(name)

private fun Cursor.string(name: String, defaultValue: String): String {
    val index = index(name)
    if (index < 0 || isNull(index)) return defaultValue
    return getString(index) ?: defaultValue
}

private fun Cursor.stringOrNull(name: String): String? {
    val index = index(name)
    if (index < 0 || isNull(index)) return null
    return getString(index)
}

private fun Cursor.int(name: String, defaultValue: Int): Int {
    val index = index(name)
    if (index < 0 || isNull(index)) return defaultValue
    return getInt(index)
}

private fun Cursor.long(name: String, defaultValue: Long): Long {
    val index = index(name)
    if (index < 0 || isNull(index)) return defaultValue
    return getLong(index)
}

private fun Cursor.boolean(name: String, defaultValue: Boolean): Boolean {
    val index = index(name)
    if (index < 0 || isNull(index)) return defaultValue
    return getInt(index) != 0
}
