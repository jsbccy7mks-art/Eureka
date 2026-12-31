package com.zapp.tv.data

import androidx.paging.PagingSource
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * The Tidy list: every version of every channel, with which channel it is ([look]) and where that belongs (see [Tidy]).
 * [spot] 0 is the version the list shows and plays; [spotAll] the same with every playlist put together.
 */
@Entity(
    tableName = "tidy_channels",
    indices = [Index(value = ["country", "category", "place"]), Index(value = ["look"])],
)
data class TidyChannel(
    @PrimaryKey val channelId: Long,
    val playlistId: Long,
    /** "UK", or empty when the channel doesn't say. */
    val country: String,
    /** A [Tidy.Genre]'s place in the list of them. */
    val category: Int,
    /** Its place in the country, and the number it's shown with. */
    val place: Int,
    val name: String,
    val logo: String?,
    val look: String,
    val spot: Int,
    val spotAll: Int,
)

/** A channel as the Tidy list needs it: what it's called, and your choices for it. */
data class TidySource(
    val id: Long,
    val playlistId: Long,
    val name: String,
    val logo: String?,
    val streamUrl: String,
    val number: Int,
    val country: String?,
    val groupName: String?,
    val hidden: Boolean,
    val picked: Boolean,
    val height: Double?,
)

/** One version of a channel, with what decides which one is used. */
data class TidyVersionRow(
    val channelId: Long,
    val playlistId: Long,
    val name: String,
    val streamUrl: String,
    val groupName: String?,
    val country: String?,
    val picked: Boolean,
    val height: Double?,
    val spot: Int,
    val spotAll: Int,
)

data class TidyCount(val country: String, val category: Int, val total: Int)

data class TidyOrder(val id: Long, val look: String)

/** Which channel a version is ([look]), and its place among that channel's versions. */
data class TidyLook(val id: Long, val look: String, val spot: Int)

private const val TIDY_PREFS =
    "LEFT JOIN categories k ON k.id = c.categoryId " +
        "LEFT JOIN live_prefs o ON o.playlistId = c.playlistId AND o.kind = 'ch' AND o.ref = c.streamUrl " +
        "LEFT JOIN live_prefs h ON h.playlistId = c.playlistId AND h.kind = 'cat' AND h.ref = k.remoteId " +
        "LEFT JOIN live_prefs v ON v.playlistId = c.playlistId AND v.kind = 'pick' AND v.ref = c.streamUrl " +
        "LEFT JOIN live_prefs s ON s.playlistId = c.playlistId AND s.kind = 'seen' AND s.ref = c.streamUrl "

private const val TIDY_BEST = "(CASE WHEN :fromPlaylist = :toPlaylist THEN t.spot ELSE t.spotAll END) = 0 "

private const val TIDY_SCOPE =
    "t.playlistId BETWEEN :fromPlaylist AND :toPlaylist AND t.country = :country AND (:category IS NULL OR t.category = :category) AND " + TIDY_BEST

private const val TIDY_ORDER = "ORDER BY (CASE WHEN :sort = 1 THEN t.name ELSE '' END) COLLATE NOCASE, t.place, c.id"

@Dao
interface TidyDao {
    @Query(
        "SELECT c.id AS id, c.playlistId AS playlistId, c.name AS name, c.logo AS logo, c.streamUrl AS streamUrl, c.number AS number, c.tagCountry AS country, k.name AS groupName, " +
            "(COALESCE(o.hidden, 0) OR COALESCE(h.hidden, 0)) AS hidden, (v.ref IS NOT NULL) AS picked, s.position AS height " +
            "FROM channels c " + TIDY_PREFS + "ORDER BY c.playlistId, c.number, c.id",
    )
    suspend fun sources(): List<TidySource>

    /** The best version of a channel that has catch-up, in any playlist. */
    @Query("SELECT c.* FROM tidy_channels t INNER JOIN channels c ON c.id = t.channelId WHERE t.look = :look AND c.catchupDays > 0 ORDER BY t.spotAll LIMIT 1")
    suspend fun withCatchup(look: String): Channel?

    @Query("SELECT channelId AS id, look, spot FROM tidy_channels WHERE playlistId = :playlistId ORDER BY spot")
    suspend fun looks(playlistId: Long): List<TidyLook>

    /** Changes whenever the channels are loaded again (they get new ids). */
    @Query("SELECT COALESCE(MAX(id), 0) + COUNT(*) FROM channels")
    suspend fun channelsStamp(): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<TidyChannel>)

    @Query("DELETE FROM tidy_channels")
    suspend fun clear()

    @Query("DELETE FROM tidy_channels WHERE look = :look")
    suspend fun remove(look: String)

    @Query("SELECT COUNT(*) FROM tidy_channels")
    suspend fun count(): Int

    @Query("UPDATE tidy_channels SET spot = :spot, spotAll = :spotAll WHERE channelId = :id")
    suspend fun setRank(id: Long, spot: Int, spotAll: Int)

    /** The list: each channel once, by its best version, with its tidy name and number. */
    @Query(
        "SELECT c.id AS id, c.playlistId AS playlistId, c.categoryId AS categoryId, t.place AS number, t.name AS name, t.logo AS logo, c.streamUrl AS streamUrl, c.epgId AS epgId, " +
            "c.catchupDays AS catchupDays, c.catchupSource AS catchupSource, c.tagCountry AS tagCountry, c.tagGenre AS tagGenre, c.tagQuality AS tagQuality, c.tagVersion AS tagVersion, " +
            "c.ownEpgId AS ownEpgId, " + NOW_COLUMNS + ", " +
            "EXISTS(SELECT 1 FROM favorites f WHERE f.playlistId = c.playlistId AND f.streamUrl = c.streamUrl) AS isFavorite " +
            "FROM tidy_channels t INNER JOIN channels c ON c.id = t.channelId WHERE " + TIDY_SCOPE +
            "AND (:onNow = 0 OR EXISTS(SELECT 1 FROM programmes p WHERE p.playlistId = c.playlistId AND p.channelEpgId = c.epgId AND p.start <= :now AND p.stop > :now)) " + TIDY_ORDER,
    )
    fun paged(fromPlaylist: Long, toPlaylist: Long, country: String, category: Int?, now: Long, sort: Int, onNow: Int): PagingSource<Int, ChannelRow>

    /**
     * The same in the list's own order, straight from its index: only the channels asked for are looked up in the guide.
     * (Sorted by name, all of them have to be, before the first can be shown.)
     */
    @Query(
        "SELECT c.id AS id, c.playlistId AS playlistId, c.categoryId AS categoryId, t.place AS number, t.name AS name, t.logo AS logo, c.streamUrl AS streamUrl, c.epgId AS epgId, " +
            "c.catchupDays AS catchupDays, c.catchupSource AS catchupSource, c.tagCountry AS tagCountry, c.tagGenre AS tagGenre, c.tagQuality AS tagQuality, c.tagVersion AS tagVersion, " +
            "c.ownEpgId AS ownEpgId, " + NOW_COLUMNS + ", " +
            "EXISTS(SELECT 1 FROM favorites f WHERE f.playlistId = c.playlistId AND f.streamUrl = c.streamUrl) AS isFavorite " +
            "FROM tidy_channels t INNER JOIN channels c ON c.id = t.channelId WHERE " + TIDY_SCOPE +
            "AND (:onNow = 0 OR EXISTS(SELECT 1 FROM programmes p WHERE p.playlistId = c.playlistId AND p.channelEpgId = c.epgId AND p.start <= :now AND p.stop > :now)) ORDER BY t.category, t.place, c.id",
    )
    fun pagedInOrder(fromPlaylist: Long, toPlaylist: Long, country: String, category: Int?, now: Long, onNow: Int): PagingSource<Int, ChannelRow>

    @Query("SELECT c.id AS id, t.look AS look FROM tidy_channels t INNER JOIN channels c ON c.id = t.channelId WHERE " + TIDY_SCOPE + TIDY_ORDER)
    suspend fun order(fromPlaylist: Long, toPlaylist: Long, country: String, category: Int?, sort: Int): List<TidyOrder>

    @Query("SELECT t.country AS country, t.category AS category, COUNT(*) AS total FROM tidy_channels t WHERE t.playlistId BETWEEN :fromPlaylist AND :toPlaylist AND " + TIDY_BEST + "GROUP BY t.country, t.category")
    fun observeCounts(fromPlaylist: Long, toPlaylist: Long): Flow<List<TidyCount>>

    @Query("SELECT t.* FROM tidy_channels t INNER JOIN channels c ON c.id = t.channelId WHERE c.playlistId = :playlistId AND c.streamUrl = :streamUrl LIMIT 1")
    suspend fun of(playlistId: Long, streamUrl: String): TidyChannel?

    @Query("SELECT * FROM tidy_channels WHERE channelId = :id")
    suspend fun byId(id: Long): TidyChannel?

    @Query(
        "SELECT t.channelId AS channelId, t.playlistId AS playlistId, c.name AS name, c.streamUrl AS streamUrl, k.name AS groupName, c.tagCountry AS country, " +
            "(v.ref IS NOT NULL) AS picked, s.position AS height, t.spot AS spot, t.spotAll AS spotAll " +
            "FROM tidy_channels t INNER JOIN channels c ON c.id = t.channelId " + TIDY_PREFS + "WHERE t.look = :look ORDER BY t.spotAll",
    )
    suspend fun versions(look: String): List<TidyVersionRow>

    /** By the name the list gives a channel. */
    @Query("SELECT c.* FROM tidy_channels t INNER JOIN channels c ON c.id = t.channelId WHERE t.playlistId = :playlistId AND t.name = :name AND t.spot = 0 LIMIT 1")
    suspend fun named(playlistId: Long, name: String): Channel?

    @Query(
        "SELECT c.* FROM live_prefs h INNER JOIN channels c ON c.playlistId = h.playlistId AND c.streamUrl = h.ref " +
            "WHERE h.playlistId = :playlistId AND h.kind = 'ch' AND h.hidden = 1 GROUP BY h.ref",
    )
    suspend fun hidden(playlistId: Long): List<Channel>
}
