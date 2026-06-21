package com.github.shadowsocks.database

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        ProfileRecord::class,
        SubscriptionRecord::class,
    ],
    version = 4,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun profileDao(): ProfileDao
    abstract fun subscriptionDao(): SubscriptionDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                migrateSubscriptions(db)
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                migrateSubscriptions(db)
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE profiles ADD COLUMN udp0Rtt INTEGER NOT NULL DEFAULT 0")
            }
        }
    }
}

private fun migrateSubscriptions(db: SupportSQLiteDatabase) {
    val legacyTable = "subscriptions_legacy"
    if (db.hasTable("subscriptions")) {
        db.execSQL("ALTER TABLE subscriptions RENAME TO $legacyTable")
    }
    createSubscriptionsTable(db)
    if (db.hasTable(legacyTable)) {
        copyLegacySubscriptions(db, legacyTable)
        db.execSQL("DROP TABLE $legacyTable")
    }
}

private fun createSubscriptionsTable(db: SupportSQLiteDatabase) {
    db.execSQL(
        """
        CREATE TABLE IF NOT EXISTS `subscriptions` (
            `id` INTEGER NOT NULL,
            `url` TEXT NOT NULL,
            `url_group` TEXT NOT NULL,
            `enabled` INTEGER NOT NULL,
            `last_updated` INTEGER NOT NULL,
            `user_order` INTEGER NOT NULL,
            PRIMARY KEY(`id`)
        )
        """.trimIndent(),
    )
}

private fun copyLegacySubscriptions(db: SupportSQLiteDatabase, legacyTable: String) {
    val columns = db.columns(legacyTable)
    val urlExpr = columns.firstColumn("url", "link", "address") ?: return
    val idExpr = columns.firstColumn("id", "_id") ?: "rowid"
    val groupExpr = columns.firstColumn("url_group", "urlGroup", "group", "group_name") ?: "''"
    val enabledExpr = columns.firstColumn("enabled", "enable", "is_enabled") ?: "1"
    val updatedExpr = columns.firstColumn("last_updated", "lastUpdated", "updated_at", "datetime") ?: "0"
    val orderExpr = columns.firstColumn("user_order", "userOrder", "order", "id") ?: "rowid"
    db.execSQL(
        """
        INSERT OR REPLACE INTO `subscriptions` (`id`, `url`, `url_group`, `enabled`, `last_updated`, `user_order`)
        SELECT
            CAST($idExpr AS INTEGER),
            COALESCE(CAST($urlExpr AS TEXT), ''),
            COALESCE(CAST($groupExpr AS TEXT), ''),
            CASE WHEN $enabledExpr THEN 1 ELSE 0 END,
            COALESCE(CAST($updatedExpr AS INTEGER), 0),
            COALESCE(CAST($orderExpr AS INTEGER), 0)
        FROM `$legacyTable`
        WHERE COALESCE(CAST($urlExpr AS TEXT), '') <> ''
        """.trimIndent(),
    )
}

private fun SupportSQLiteDatabase.hasTable(name: String): Boolean {
    return query(
        "SELECT name FROM sqlite_master WHERE type='table' AND name=?",
        arrayOf(name),
    ).use { cursor -> cursor.moveToFirst() }
}

private fun SupportSQLiteDatabase.columns(table: String): Set<String> {
    return query("PRAGMA table_info(`$table`)").use { cursor ->
        buildSet {
            val nameIndex = cursor.getColumnIndex("name")
            while (cursor.moveToNext()) {
                add(cursor.getString(nameIndex))
            }
        }
    }
}

private fun Set<String>.firstColumn(vararg candidates: String): String? {
    val name = candidates.firstOrNull { it in this } ?: return null
    return "`$name`"
}
