package com.github.shadowsocks.database

import android.app.Application
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class LegacyProfileMigratorTest {
    @Test
    fun `imports legacy profile database and selected profile id`() {
        val application = ApplicationProvider.getApplicationContext<Application>()
        val databaseFile = application.getDatabasePath("profile.db")
        databaseFile.parentFile?.mkdirs()
        if (databaseFile.exists()) databaseFile.delete()

        SQLiteDatabase.openOrCreateDatabase(databaseFile, null).use { db ->
            db.execSQL(
                """
                CREATE TABLE profile (
                    id INTEGER PRIMARY KEY,
                    name TEXT,
                    host TEXT,
                    localPort INTEGER,
                    remotePort INTEGER,
                    password TEXT,
                    protocol TEXT,
                    protocol_param TEXT,
                    obfs TEXT,
                    obfs_param TEXT,
                    method TEXT,
                    route TEXT,
                    proxyApps INTEGER,
                    bypass INTEGER,
                    udpdns INTEGER,
                    url_group TEXT,
                    dns TEXT,
                    china_dns TEXT,
                    ipv6 INTEGER,
                    individual TEXT,
                    tx INTEGER,
                    rx INTEGER,
                    elapsed INTEGER,
                    date TEXT,
                    userOrder INTEGER,
                    auth INTEGER
                )
                """.trimIndent(),
            )
            db.execSQL(
                """
                INSERT INTO profile (
                    id, name, host, localPort, remotePort, password, protocol, protocol_param,
                    obfs, obfs_param, method, route, proxyApps, bypass, udpdns, url_group,
                    dns, china_dns, ipv6, individual, tx, rx, elapsed, date, userOrder, auth
                ) VALUES (
                    7, 'Migrated', 'edge.example.com', 1081, 8388, 'secret', 'auth_chain_d', '64',
                    'tls1.2_ticket_auth', '', 'none', 'all_proxy', 1, 0, 1, 'legacy-group',
                    '8.8.8.8:53', '223.5.5.5:53', 0, 'com.example.app', 11, 22, 33, 'today', 9, 0
                )
                """.trimIndent(),
            )
        }

        application.getSharedPreferences("in.zhaoj.shadowsocksrr_preferences", Application.MODE_PRIVATE)
            .edit()
            .putInt("profileId", 7)
            .apply()

        val result = LegacyProfileMigrator.import(application)

        assertEquals(1, result.profiles.size)
        assertEquals("Migrated", result.profiles.single().name)
        assertEquals("edge.example.com", result.profiles.single().host)
        assertEquals("legacy-group", result.profiles.single().urlGroup)
        assertTrue(result.profiles.single().proxyApps)
        assertEquals("8.8.8.8:53", result.profiles.single().dns)
        assertEquals("223.5.5.5:53", result.profiles.single().chinaDns)
        assertEquals(7, result.selectedProfileId)

        databaseFile.delete()
    }
}
