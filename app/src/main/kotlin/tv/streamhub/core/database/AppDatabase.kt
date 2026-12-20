package tv.streamhub.core.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        LiveCategoryEntity::class,
        LiveChannelEntity::class,
        VodCategoryEntity::class,
        VodItemEntity::class,
        SeriesCategoryEntity::class,
        SeriesEntity::class,
        WatchHistoryEntity::class,
        FavoriteChannelEntity::class,
        ChannelVariantPrefEntity::class,
        SyncTombstoneEntity::class,
        MediaFavoriteEntity::class,
        ReminderEntity::class,
        ListPrefEntity::class,
        EpgProgramEntity::class,
        ExternalPlotEntity::class,
    ],
    version = 16,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun liveTvDao(): LiveTvDao
    abstract fun vodDao(): VodDao
    abstract fun seriesDao(): SeriesDao
    abstract fun watchHistoryDao(): WatchHistoryDao
    abstract fun syncDao(): SyncDao
    abstract fun mediaFavoriteDao(): MediaFavoriteDao
    abstract fun reminderDao(): ReminderDao
    abstract fun listPrefDao(): ListPrefDao
    abstract fun epgDao(): EpgDao
    abstract fun externalPlotDao(): ExternalPlotDao

    companion object {
        /**
         * v3 → v4: Backdrop/Untertitel im Verlauf, "hinzugefügt"-Zeitstempel im Katalog. Alle
         * Spalten nullable ohne DEFAULT - genau das Schema, das Room aus den Entities erwartet.
         * exportSchema=false heißt: kein Compile-Check, ein Tippfehler hier wirft erst beim ersten
         * DB-Zugriff ("Migration didn't properly handle …") - deshalb als Update-Installation testen.
         */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE watch_history ADD COLUMN backdropUrl TEXT")
                db.execSQL("ALTER TABLE watch_history ADD COLUMN subtitle TEXT")
                db.execSQL("ALTER TABLE vod_items ADD COLUMN addedAt INTEGER")
                db.execSQL("ALTER TABLE series ADD COLUMN lastModifiedAt INTEGER")
            }
        }

        /** v4 → v5: Favoriten-Tabelle. Spaltendefinition exakt so, wie Room sie aus der Entity erwartet. */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `favorite_channels` " +
                        "(`streamId` INTEGER NOT NULL, `addedAt` INTEGER NOT NULL, PRIMARY KEY(`streamId`))",
                )
            }
        }

        /** v5 → v6: vom Nutzer gewählte Qualitätsvariante je Sender. */
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `channel_variant_prefs` " +
                        "(`groupKey` TEXT NOT NULL, `streamId` INTEGER NOT NULL, PRIMARY KEY(`groupKey`))",
                )
            }
        }

        /**
         * v6 → v7: Geräteabgleich. Grabsteine für gelöschte Favoriten (sonst kämen sie vom anderen
         * Gerät zurück) und ein Zeitstempel an den Qualitätsvarianten, damit beim Zusammenführen
         * die jüngere Wahl gewinnt. DEFAULT 0 für bestehende Zeilen: die verlieren dann gegen jede
         * spätere Wahl, was genau richtig ist.
         */
        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `sync_tombstones` (`kind` TEXT NOT NULL, " +
                        "`key` TEXT NOT NULL, `deletedAt` INTEGER NOT NULL, PRIMARY KEY(`kind`, `key`))",
                )
                db.execSQL("ALTER TABLE channel_variant_prefs ADD COLUMN updatedAt INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** v7 → v8: Catch-up-Angaben am Sender. Werden beim nächsten Katalog-Abgleich gefüllt. */
        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE live_channels ADD COLUMN hasArchive INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE live_channels ADD COLUMN archiveDays INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** v8 → v9: Favoriten für Filme, Serien und Emby-Titel. */
        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `media_favorites` (`key` TEXT NOT NULL, `kind` TEXT NOT NULL, " +
                        "`refId` TEXT NOT NULL, `title` TEXT NOT NULL, `imageUrl` TEXT, `embyType` TEXT, " +
                        "`addedAt` INTEGER NOT NULL, PRIMARY KEY(`key`))",
                )
            }
        }

        /** v9 → v10: vorgemerkte Sendungen (Erinnerungen). */
        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `reminders` (`key` TEXT NOT NULL, `streamId` INTEGER NOT NULL, " +
                        "`channelName` TEXT NOT NULL, `title` TEXT NOT NULL, `startMillis` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`key`))",
                )
            }
        }

        /** v10 → v11: Kategorien/Sender ausblenden, Kategorien anheften. */
        val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `list_prefs` (`key` TEXT NOT NULL, `hidden` INTEGER NOT NULL, " +
                        "`pinned` INTEGER NOT NULL, `label` TEXT NOT NULL, `updatedAt` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`key`))",
                )
            }
        }

        /**
         * v11 → v12: komplett vorgeladenes Programm (XMLTV) und die Kennung, über die ein Sender
         * dazu findet. Die Kennung füllt der nächste Abgleich der Senderliste.
         */
        val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE live_channels ADD COLUMN epgChannelId TEXT")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `epg_programs` (`epgChannelId` TEXT NOT NULL, " +
                        "`startMillis` INTEGER NOT NULL, `endMillis` INTEGER NOT NULL, `title` TEXT NOT NULL, " +
                        "`subtitle` TEXT, `description` TEXT, `importedAt` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`epgChannelId`, `startMillis`))",
                )
            }
        }

        /** v12 → v13: Sender aus einer M3U-Liste bringen ihre Adresse selbst mit. */
        val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE live_channels ADD COLUMN streamUrl TEXT")
            }
        }

        /**
         * v13 → v14: Indizes für die Spalten, nach denen Listen gefiltert und sortiert werden. Namen
         * genau so, wie Room sie aus `@Entity(indices = …)` bildet (index_<Tabelle>_<Spalte>) -
         * sonst scheitert die Schema-Prüfung beim Öffnen.
         */
        val MIGRATION_13_14 = object : Migration(13, 14) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_live_channels_categoryId` ON `live_channels` (`categoryId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_live_channels_epgChannelId` ON `live_channels` (`epgChannelId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_vod_items_categoryId` ON `vod_items` (`categoryId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_vod_items_addedAt` ON `vod_items` (`addedAt`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_series_categoryId` ON `series` (`categoryId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_series_lastModifiedAt` ON `series` (`lastModifiedAt`)")
            }
        }

        /** v14 → v15: Beschreibungen aus fremden Quellen, für Titel ohne Text vom Anbieter. */
        val MIGRATION_14_15 = object : Migration(14, 15) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `external_plots` (`key` TEXT NOT NULL, `plot` TEXT, " +
                        "`fetchedAt` INTEGER NOT NULL, PRIMARY KEY(`key`))",
                )
            }
        }

        /** v15 → v16: zu jeder Beschreibung die Fundstelle, weil die Quelle genannt werden muss. */
        val MIGRATION_15_16 = object : Migration(15, 16) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `external_plots` ADD COLUMN `source` TEXT")
            }
        }

        fun build(context: Context): AppDatabase =
            Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "streamhub.db")
                // Seit M6.6 enthält watch_history echten Wiedergabefortschritt - ab jetzt echte
                // Migrationen statt destruktivem Fallback. Nur ein Downgrade (älteres APK zurück-
                // spielen) darf die DB noch verwerfen; ein vergessener Migrationspfad crasht laut,
                // statt den Verlauf stillschweigend zu löschen.
                .addMigrations(MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12, MIGRATION_12_13, MIGRATION_13_14, MIGRATION_14_15, MIGRATION_15_16)
                .fallbackToDestructiveMigrationOnDowngrade()
                .build()
    }
}
