package com.zapp.tv.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [Playlist::class, Category::class, Channel::class, Programme::class, Favorite::class, RecentChannel::class, StagedProgramme::class,
        Addon::class, WatchProgress::class, LibraryItem::class, Profile::class, LivePref::class, GuideMap::class, GuideChannel::class, TidyChannel::class],
    version = 14,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun playlistDao(): PlaylistDao
    abstract fun categoryDao(): CategoryDao
    abstract fun channelDao(): ChannelDao
    abstract fun programmeDao(): ProgrammeDao
    abstract fun favoriteDao(): FavoriteDao
    abstract fun recentDao(): RecentDao
    abstract fun mediaDao(): MediaDao
    abstract fun profileDao(): ProfileDao
    abstract fun livePrefDao(): LivePrefDao
    abstract fun guideMapDao(): GuideMapDao
    abstract fun tidyDao(): TidyDao

    companion object {
        /** Phase 1 -> Phase 2: keeps existing playlists, adds the guide and favourites. */
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `playlists` ADD COLUMN `epgUpdated` INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `programmes` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`playlistId` INTEGER NOT NULL, `channelEpgId` TEXT NOT NULL, `start` INTEGER NOT NULL, " +
                        "`stop` INTEGER NOT NULL, `title` TEXT NOT NULL, `description` TEXT)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_programmes_playlistId_channelEpgId_start` " +
                        "ON `programmes` (`playlistId`, `channelEpgId`, `start`)",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `favorites` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`playlistId` INTEGER NOT NULL, `streamUrl` TEXT NOT NULL, `name` TEXT NOT NULL, " +
                        "`addedAt` INTEGER NOT NULL)",
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_favorites_playlistId_streamUrl` " +
                        "ON `favorites` (`playlistId`, `streamUrl`)",
                )
            }
        }

        /** 0.2 -> 0.3: adds recently watched channels. */
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `recent_channels` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`playlistId` INTEGER NOT NULL, `streamUrl` TEXT NOT NULL, `name` TEXT NOT NULL, " +
                        "`logo` TEXT, `watchedAt` INTEGER NOT NULL)",
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_recent_channels_playlistId_streamUrl` " +
                        "ON `recent_channels` (`playlistId`, `streamUrl`)",
                )
            }
        }

        /** 0.3 -> 0.4: programme artwork. */
        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `programmes` ADD COLUMN `icon` TEXT")
            }
        }

        /** 0.4.0 -> 0.4.1: separate table for guide downloads; clears leftovers of the old method. */
        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `programmes_staging` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`playlistId` INTEGER NOT NULL, `channelEpgId` TEXT NOT NULL, `start` INTEGER NOT NULL, " +
                        "`stop` INTEGER NOT NULL, `title` TEXT NOT NULL, `description` TEXT, `icon` TEXT)",
                )
                db.execSQL("DELETE FROM `programmes` WHERE `playlistId` < 0")
            }
        }

        /** 0.5 -> 0.6: add-ons, watch progress and library. */
        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `addons` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`manifestUrl` TEXT NOT NULL, `addonId` TEXT NOT NULL, `name` TEXT NOT NULL, `version` TEXT NOT NULL, " +
                        "`description` TEXT, `logo` TEXT, `manifestJson` TEXT NOT NULL, `enabled` INTEGER NOT NULL, " +
                        "`sortOrder` INTEGER NOT NULL, `addedAt` INTEGER NOT NULL)",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `watch_progress` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`videoId` TEXT NOT NULL, `metaId` TEXT NOT NULL, `type` TEXT NOT NULL, `name` TEXT NOT NULL, " +
                        "`episodeLabel` TEXT, `poster` TEXT, `background` TEXT, `position` INTEGER NOT NULL, " +
                        "`duration` INTEGER NOT NULL, `watched` INTEGER NOT NULL, `hidden` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL)",
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_watch_progress_videoId` ON `watch_progress` (`videoId`)")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `library` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`metaId` TEXT NOT NULL, `type` TEXT NOT NULL, `name` TEXT NOT NULL, `poster` TEXT, `addedAt` INTEGER NOT NULL)",
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_library_metaId` ON `library` (`metaId`)")
            }
        }

        /** 0.6 -> 0.7: progress synced from Simkl can be a percentage only. */
        private val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `watch_progress` ADD COLUMN `percent` REAL")
            }
        }

        /** Profiles: everything watched so far belongs to the first profile. */
        private val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `profiles` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, " +
                        "`color` INTEGER NOT NULL, `kids` INTEGER NOT NULL, `pin` TEXT, `sortOrder` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL)",
                )
                db.execSQL("INSERT INTO `profiles` (`id`, `name`, `color`, `kids`, `pin`, `sortOrder`, `createdAt`) VALUES (1, 'Me', 0, 0, NULL, 0, ${System.currentTimeMillis()})")
                db.execSQL("ALTER TABLE `watch_progress` ADD COLUMN `profileId` INTEGER NOT NULL DEFAULT 1")
                db.execSQL("DROP INDEX IF EXISTS `index_watch_progress_videoId`")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_watch_progress_profileId_videoId` ON `watch_progress` (`profileId`, `videoId`)")
                db.execSQL("ALTER TABLE `library` ADD COLUMN `profileId` INTEGER NOT NULL DEFAULT 1")
                db.execSQL("DROP INDEX IF EXISTS `index_library_metaId`")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_library_profileId_metaId` ON `library` (`profileId`, `metaId`)")
            }
        }

        /** Catch-up: how many days back a channel can replay, and the M3U link template. */
        private val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `channels` ADD COLUMN `catchupDays` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `channels` ADD COLUMN `catchupSource` TEXT")
            }
        }

        /** Hidden and moved categories and channels, kept per playlist. */
        private val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `live_prefs` (`playlistId` INTEGER NOT NULL, `kind` TEXT NOT NULL, " +
                        "`ref` TEXT NOT NULL, `hidden` INTEGER NOT NULL, `position` REAL, PRIMARY KEY(`playlistId`, `kind`, `ref`))",
                )
            }
        }

        /** What each channel is (country, subject, picture), for the Country filter and smart categories. */
        private val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `channels` ADD COLUMN `tagCountry` TEXT")
                db.execSQL("ALTER TABLE `channels` ADD COLUMN `tagGenre` TEXT")
                db.execSQL("ALTER TABLE `channels` ADD COLUMN `tagQuality` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `channels` ADD COLUMN `tagVersion` INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** Profile pictures: each profile can pick a drawn picture (0 keeps the letter). */
        private val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `profiles` ADD COLUMN `avatar` INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** Backup guides: which guide channel each channel uses, and the channels there are to choose from. */
        internal val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `channels` ADD COLUMN `ownEpgId` TEXT")
                db.execSQL("UPDATE `channels` SET `ownEpgId` = `epgId`")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `guide_map` (`playlistId` INTEGER NOT NULL, `streamUrl` TEXT NOT NULL, `source` TEXT NOT NULL, " +
                        "`guideId` TEXT NOT NULL, `shift` INTEGER NOT NULL, `byHand` INTEGER NOT NULL, PRIMARY KEY(`playlistId`, `streamUrl`))",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `guide_channels` (`source` TEXT NOT NULL, `guideId` TEXT NOT NULL, `name` TEXT NOT NULL, " +
                        "`look` TEXT NOT NULL, PRIMARY KEY(`source`, `guideId`))",
                )
            }
        }

        /** The Tidy channel list (made from the channels, so it starts empty). */
        private val MIGRATION_13_14 = object : Migration(13, 14) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `tidy_channels` (`channelId` INTEGER NOT NULL, `playlistId` INTEGER NOT NULL, `country` TEXT NOT NULL, " +
                        "`category` INTEGER NOT NULL, `place` INTEGER NOT NULL, `name` TEXT NOT NULL, `logo` TEXT, `look` TEXT NOT NULL, " +
                        "`spot` INTEGER NOT NULL, `spotAll` INTEGER NOT NULL, PRIMARY KEY(`channelId`))",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_tidy_channels_country_category_place` ON `tidy_channels` (`country`, `category`, `place`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_tidy_channels_look` ON `tidy_channels` (`look`)")
            }
        }

        fun build(context: Context): AppDatabase =
            Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "zapp.db")
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12, MIGRATION_12_13, MIGRATION_13_14)
                .fallbackToDestructiveMigrationOnDowngrade()
                // Reading while something else writes (a guide or playlist update): in the other mode (Room
                // picks it on devices it calls low-memory, which includes some TV boxes) every write holds
                // the lists up until it's done.
                .setJournalMode(androidx.room.RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING)
                .build()
    }
}
