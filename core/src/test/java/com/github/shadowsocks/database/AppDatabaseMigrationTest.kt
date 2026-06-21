package com.github.shadowsocks.database

import android.app.Application
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AppDatabaseMigrationTest {
    @Test
    fun `migration preserves legacy subscriptions`() {
        runBlocking {
            val application = ApplicationProvider.getApplicationContext<Application>()
            val databaseName = "migration-subscriptions-test.db"
            val databaseFile = application.getDatabasePath(databaseName)
            databaseFile.parentFile?.mkdirs()
            if (databaseFile.exists()) databaseFile.delete()

            SQLiteDatabase.openOrCreateDatabase(databaseFile, null).use { db ->
                db.execSQL(
                    """
                    CREATE TABLE profiles (
                        id INTEGER NOT NULL PRIMARY KEY,
                        name TEXT NOT NULL,
                        host TEXT NOT NULL,
                        localPort INTEGER NOT NULL,
                        remotePort INTEGER NOT NULL,
                        password TEXT NOT NULL,
                        protocol TEXT NOT NULL,
                        protocolParam TEXT NOT NULL,
                        obfs TEXT NOT NULL,
                        obfsParam TEXT NOT NULL,
                        method TEXT NOT NULL,
                        route TEXT NOT NULL,
                        proxyApps INTEGER NOT NULL,
                        bypass INTEGER NOT NULL,
                        udpdns INTEGER NOT NULL,
                        urlGroup TEXT NOT NULL,
                        dns TEXT NOT NULL,
                        chinaDns TEXT NOT NULL,
                        ipv6 INTEGER NOT NULL,
                        individual TEXT NOT NULL,
                        tx INTEGER NOT NULL,
                        rx INTEGER NOT NULL,
                        elapsed INTEGER NOT NULL,
                        date TEXT,
                        userOrder INTEGER NOT NULL,
                        auth INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE TABLE subscriptions (
                        id INTEGER PRIMARY KEY,
                        url TEXT,
                        url_group TEXT,
                        enabled INTEGER,
                        datetime INTEGER,
                        userOrder INTEGER
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    INSERT INTO subscriptions (id, url, url_group, enabled, datetime, userOrder)
                    VALUES (3, 'https://sub.example/list', 'legacy-group', 1, 1234, 9)
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    INSERT INTO profiles (
                        id, name, host, localPort, remotePort, password, protocol, protocolParam,
                        obfs, obfsParam, method, route, proxyApps, bypass, udpdns, urlGroup, dns,
                        chinaDns, ipv6, individual, tx, rx, elapsed, date, userOrder, auth
                    ) VALUES (
                        1, 'legacy', 'example.com', 1080, 8388, 'pw', 'auth_chain_d', '',
                        'tls1.2_ticket_auth', '', 'none', 'all_proxy', 0, 0, 1, '', '8.8.8.8:53',
                        '223.5.5.5:53', 0, '', 0, 0, 0, NULL, 0, 0
                    )
                    """.trimIndent(),
                )
                db.version = 1
            }

            val database = Room.databaseBuilder(application, AppDatabase::class.java, databaseName)
                .allowMainThreadQueries()
                .addMigrations(
                    AppDatabase.MIGRATION_1_2,
                    AppDatabase.MIGRATION_2_3,
                    AppDatabase.MIGRATION_3_4,
                )
                .build()
            try {
                val subscriptions = database.subscriptionDao().getAll()
                assertEquals(1, subscriptions.size)
                assertEquals("https://sub.example/list", subscriptions.single().url)
                assertEquals("legacy-group", subscriptions.single().urlGroup)
                assertEquals(1234L, subscriptions.single().lastUpdated)
                val profiles = database.profileDao().getAll()
                assertEquals(1, profiles.size)
                assertEquals(false, profiles.single().udp0Rtt)
            } finally {
                database.close()
            }
        }
    }
}
