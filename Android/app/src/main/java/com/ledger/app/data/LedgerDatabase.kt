package com.ledger.app.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

/**
 * The on-phone database.
 *
 * Room stores a real SQLite file at
 * `/data/data/com.ledger.app/databases/ledger.db` on the Galaxy S21 FE —
 * app-private storage that needs no permission, no server and no network,
 * and survives reboots and app updates. It is removed only if the app is
 * uninstalled/cleared, which is why the app also offers JSON backup/restore.
 */
@Database(
    entities = [AccountEntity::class, LedgerEntryEntity::class],
    version = 1,
    exportSchema = false
)
abstract class LedgerDatabase : RoomDatabase() {
    abstract fun ledgerDao(): LedgerDao

    companion object {
        @Volatile
        private var instance: LedgerDatabase? = null

        fun getInstance(context: Context): LedgerDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    LedgerDatabase::class.java,
                    "ledger.db"
                ).build().also { instance = it }
            }
    }
}
