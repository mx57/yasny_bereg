package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import java.io.File

@Database(
    entities = [
        WellnessDiaryEntity::class,
        PhysiologicalReadingEntity::class,
        MotivationalBookmarkEntity::class,
        CommunityPostEntity::class
    ],
    version = 2,
    exportSchema = true
)
abstract class SobrietyDatabase : RoomDatabase() {
    abstract fun sobrietyDao(): SobrietyDao

    companion object {
        private const val DATABASE_NAME = "yasny_bereg.db"
        private const val LEGACY_DATABASE_NAME = "yasny_bereg_encrypted.db"

        @Volatile
        private var INSTANCE: SobrietyDatabase? = null

        /**
         * Версия 2 добавляет индексы по timestampMillis для дневника, замеров и
         * ленты — сортировка и выборки по дате раньше шли по полному скану таблиц
         * (аудит, этап 0). Имена индексов обязаны совпадать с генерацией Room.
         */
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_wellness_diary_entries_timestampMillis` " +
                        "ON `wellness_diary_entries` (`timestampMillis`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_physiological_readings_timestampMillis` " +
                        "ON `physiological_readings` (`timestampMillis`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_community_support_posts_timestampMillis` " +
                        "ON `community_support_posts` (`timestampMillis`)"
                )
            }
        }

        fun getInstance(context: Context): SobrietyDatabase {
            return INSTANCE ?: synchronized(this) {
                // Никакого fallbackToDestructiveMigration: тихая пересборка схемы
                // стирала бы дневник пользователя. Пропущенная миграция теперь
                // падает явно и чинится релизом с миграцией, а не потерей данных.
                migrateLegacyDatabaseName(context.applicationContext)
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    SobrietyDatabase::class.java,
                    DATABASE_NAME
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                INSTANCE = instance
                instance
            }
        }

        /**
         * Историческое имя файла «yasny_bereg_encrypted.db» вводило в заблуждение:
         * Room-файл не шифруется целиком (шифруются поля через CryptoVault).
         * Новые установки получают честное имя; существующие данные переносятся
         * переименованием файла вместе с -wal/-shm перед открытием (аудит, этап 3).
         */
        private fun migrateLegacyDatabaseName(appContext: Context) {
            runCatching {
                val legacyDir = appContext.getDatabasePath(LEGACY_DATABASE_NAME).parentFile
                    ?: return@runCatching
                val target = File(legacyDir, DATABASE_NAME)
                if (target.exists()) return@runCatching
                val legacyDb = File(legacyDir, LEGACY_DATABASE_NAME)
                if (legacyDb.exists()) {
                    listOf("", "-wal", "-shm").forEach { suffix ->
                        val from = File(legacyDir, LEGACY_DATABASE_NAME + suffix)
                        if (from.exists()) {
                            from.renameTo(File(legacyDir, DATABASE_NAME + suffix))
                        }
                    }
                }
            }
        }
    }
}
