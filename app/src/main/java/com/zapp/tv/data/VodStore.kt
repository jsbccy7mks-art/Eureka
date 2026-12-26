package com.zapp.tv.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RawQuery
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import androidx.sqlite.db.SupportSQLiteQuery

/** One film or series file list as the provider has it: a version of a [VodTitle]. */
@Entity(tableName = "vod_items", primaryKeys = ["playlistId", "series", "remoteId"], indices = [Index(value = ["titleId"])])
data class VodItem(
    val playlistId: Long,
    val series: Boolean,
    val remoteId: Long,
    val titleId: Long,
    /** The provider's own name for it. */
    val name: String,
    val ext: String,
    /** A place in [VodNames.LANGUAGES]. */
    val language: Int,
    val quality: Int,
    val cam: Boolean,
    val added: Long,
    /** Changes when the provider changes anything about it. */
    val stamp: Int,
)

/** A film or series, once, however many versions there are. */
@Entity(
    tableName = "vod_titles",
    indices = [Index(value = ["series", "adult", "added"]), Index(value = ["series", "adult", "popularity"]), Index(value = ["series", "adult", "rating"]), Index(value = ["tmdbId"]), Index(value = ["imdbId"])],
)
data class VodTitle(
    @PrimaryKey val id: Long,
    val series: Boolean,
    val adult: Boolean,
    val name: String,
    val year: Int,
    val tmdbId: Long = 0,
    val imdbId: String? = null,
    val poster: String? = null,
    val backdrop: String? = null,
    val overview: String? = null,
    val rating: Double = 0.0,
    val votes: Int = 0,
    val popularity: Double = 0.0,
    /** [VodNames.Genre] bits. */
    val genres: Int = 0,
    /** Languages it comes in, one bit for each place in [VodNames.LANGUAGES]; [uhd] the ones it's in 4K in. */
    val languages: Long = 0,
    val uhd: Long = 0,
    val added: Long = 0,
    val versions: Int = 0,
    /** [VodStore.WAITING], [VodStore.FOUND] on TMDB, or [VodStore.UNKNOWN] there. */
    val state: Int = 0,
    val askedAt: Long = 0,
)

/** A title that turned out to be another one under a different name. */
@Entity(tableName = "vod_alias")
data class VodAlias(@PrimaryKey val old: Long, val now: Long)

/** A franchise you have some of: its films' TMDB ids in order, separated by commas. */
@Entity(tableName = "vod_collections")
data class VodCollection(@PrimaryKey val id: Long, val name: String, val parts: String, val checkedAt: Long)

@Entity(tableName = "vod_state")
data class VodState(@PrimaryKey val name: String, val value: String)

data class VodMark(val remoteId: Long, val stamp: Int)

/** What a title's versions come to, beside what it says now. */
data class VodSum(
    val titleId: Long, val versions: Int, val languages: Long, val uhd: Long, val added: Long,
    val oldVersions: Int, val oldLanguages: Long, val oldUhd: Long, val oldAdded: Long,
) {
    val changed: Boolean get() = versions != oldVersions || languages != oldLanguages || uhd != oldUhd || added != oldAdded
}

data class VodCount(val genres: Int, val languages: Long, val uhd: Long, val adult: Boolean, val waiting: Boolean, val total: Int)

private const val SUMS = "SELECT i.titleId AS titleId, COUNT(*) AS versions, SUM(DISTINCT (1 << i.language)) AS languages, " +
    "SUM(DISTINCT CASE WHEN i.quality >= 4 THEN (1 << i.language) ELSE 0 END) AS uhd, COALESCE(MIN(NULLIF(i.added, 0)), 0) AS added, " +
    "t.versions AS oldVersions, t.languages AS oldLanguages, t.uhd AS oldUhd, t.added AS oldAdded " +
    "FROM vod_items i JOIN vod_titles t ON t.id = i.titleId "

/** All plain (not suspending) calls: they're made from background threads, many of them in the middle of reading a list. */
@Dao
interface VodDao {
    @Query("SELECT remoteId, stamp FROM vod_items WHERE playlistId = :playlistId AND series = :series ORDER BY remoteId")
    fun marks(playlistId: Long, series: Boolean): List<VodMark>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun putItems(items: List<VodItem>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun addTitles(titles: List<VodTitle>)

    @Update
    fun updateTitle(title: VodTitle)

    @Query("DELETE FROM vod_items WHERE playlistId = :playlistId AND series = :series AND remoteId IN (:ids)")
    fun removeItems(playlistId: Long, series: Boolean, ids: List<Long>)

    @Query("DELETE FROM vod_items WHERE playlistId NOT IN (:keep)")
    fun keepPlaylists(keep: List<Long>): Int

    @Query("DELETE FROM vod_titles WHERE id NOT IN (SELECT titleId FROM vod_items)")
    fun removeEmpty()

    @Query(SUMS + "WHERE i.titleId > :after GROUP BY i.titleId ORDER BY i.titleId LIMIT :n")
    fun sums(after: Long, n: Int): List<VodSum>

    @Query(SUMS + "WHERE i.titleId IN (:ids) GROUP BY i.titleId")
    fun sumsOf(ids: List<Long>): List<VodSum>

    @Query("UPDATE vod_titles SET versions = :versions, languages = :languages, uhd = :uhd, added = :added WHERE id = :id")
    fun setSums(id: Long, versions: Int, languages: Long, uhd: Long, added: Long)

    @Query("SELECT * FROM vod_titles WHERE id IN (:ids)")
    fun titles(ids: List<Long>): List<VodTitle>

    @Query("SELECT * FROM vod_titles WHERE tmdbId IN (:ids) AND series = :series AND adult = 0")
    fun byTmdb(series: Boolean, ids: List<Long>): List<VodTitle>

    @Query("SELECT * FROM vod_titles WHERE imdbId = :imdb LIMIT 1")
    fun byImdb(imdb: String): VodTitle?

    @Query("SELECT imdbId FROM vod_titles WHERE imdbId IN (:ids) AND series = :series")
    fun whichImdb(series: Boolean, ids: List<String>): List<String>

    @Query("SELECT * FROM vod_titles WHERE series = :series AND adult = 0 AND state = 0 AND (languages & :mask) != 0 ORDER BY added DESC LIMIT :n")
    fun waiting(series: Boolean, mask: Long, n: Int): List<VodTitle>

    @Query("SELECT COUNT(*) FROM vod_titles WHERE adult = 0 AND state = 0 AND (languages & :mask) != 0")
    fun waitingCount(mask: Long): Int

    @Query("UPDATE vod_titles SET state = 0 WHERE state = 2 AND askedAt < :before")
    fun askAgain(before: Long)

    /** Those that couldn't be placed, and those TMDB had but in a category Axon didn't have. */
    @Query("UPDATE vod_titles SET state = 0 WHERE state = 2 OR (state = 1 AND genres = 0)")
    fun askAllAgain()

    @RawQuery
    fun list(query: SupportSQLiteQuery): List<VodTitle>

    @Query("SELECT genres, languages, uhd, adult, (state = 0) AS waiting, COUNT(*) AS total FROM vod_titles WHERE series = :series AND versions > 0 GROUP BY genres, languages, uhd, adult, (state = 0)")
    fun counts(series: Boolean): List<VodCount>

    @Query("SELECT COUNT(*) FROM vod_titles")
    fun size(): Int

    @Query("SELECT * FROM vod_items WHERE titleId = :titleId")
    fun items(titleId: Long): List<VodItem>

    @Query("UPDATE vod_items SET titleId = :now WHERE titleId = :old")
    fun moveItems(old: Long, now: Long)

    @Query("DELETE FROM vod_titles WHERE id = :id")
    fun removeTitle(id: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun putAlias(alias: VodAlias)

    @Query("UPDATE vod_alias SET now = :now WHERE now = :old")
    fun moveAliases(old: Long, now: Long)

    @Query("SELECT * FROM vod_alias")
    fun aliases(): List<VodAlias>

    @Query("SELECT now FROM vod_alias WHERE old = :old")
    fun alias(old: Long): Long?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun putCollection(c: VodCollection)

    @Query("SELECT * FROM vod_collections")
    fun collections(): List<VodCollection>

    @Query("SELECT value FROM vod_state WHERE name = :name")
    fun state(name: String): String?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun putState(s: VodState)
}

/**
 * The provider's films and series, in a file of their own: it can all be fetched again, so nothing of yours is in here
 * and a new version of it simply starts afresh.
 */
@Database(entities = [VodItem::class, VodTitle::class, VodAlias::class, VodCollection::class, VodState::class], version = 1, exportSchema = false)
abstract class VodStore : RoomDatabase() {
    abstract fun dao(): VodDao

    companion object {
        const val WAITING = 0
        const val FOUND = 1
        const val UNKNOWN = 2

        fun build(context: Context): VodStore =
            Room.databaseBuilder(context.applicationContext, VodStore::class.java, "vod.db")
                .fallbackToDestructiveMigration(dropAllTables = true)
                .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                .build()
    }
}
