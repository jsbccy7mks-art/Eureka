package com.zapp.tv.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/**
 * YouTube Music, built in: search songs, albums, artists and playlists the way music.youtube.com
 * does, open album, artist and playlist pages, and play a song's audio through Axon's YouTube
 * reader (the same one trailers use). Works without signing in.
 *
 * Signing in (optional) uses Google's TV sign-in with your own Google Cloud app, through YouTube's
 * official API, so Music can show your YouTube playlists and liked songs. It doesn't change how
 * songs play. Tokens are stored encrypted and never written to the log.
 */
class YouTubeMusic(private val http: OkHttpClient, private val settings: Settings, private val youtube: YouTube) {
    companion object {
        const val ID = "builtin.youtube-music"
        const val NAME = "YouTube Music"
        const val CLIENT_ID = "ytClientId"
        const val CLIENT_SECRET = "ytClientSecret"
        private const val REFRESH = "ytRefreshToken"
        private const val WEB_VERSION = "1.20250520.03.00"
        private const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

        // music.youtube.com's search filters.
        private const val SONGS = "EgWKAQIIAWoKEAkQBRAKEAMQBA%3D%3D"
        private const val ALBUMS = "EgWKAQIYAWoKEAkQAxAEEAkQBQ%3D%3D"
        private const val ARTISTS = "EgWKAQIgAWoKEAkQChAFEAMQBA%3D%3D"
        private const val PLAYLISTS = "EgeKAQQoAEABagoQAxAEEAoQCRAF"
    }

    val enabled: Boolean get() = settings.ytMusicOn

    // ---- asking music.youtube.com

    private fun ask(endpoint: String, body: JSONObject): JSONObject? {
        val context = JSONObject().put(
            "client",
            JSONObject().put("clientName", "WEB_REMIX").put("clientVersion", WEB_VERSION).put("hl", "en").put("gl", "GB"),
        )
        body.put("context", context)
        val req = Request.Builder()
            .url("https://music.youtube.com/youtubei/v1/$endpoint?prettyPrint=false")
            .header("User-Agent", UA)
            .header("Origin", "https://music.youtube.com")
            .header("Referer", "https://music.youtube.com/")
            .header("X-Youtube-Client-Name", "67")
            .header("X-Youtube-Client-Version", WEB_VERSION)
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        return runCatching {
            http.newCall(req).execute().use { r -> if (r.isSuccessful) JSONObject(r.body?.string().orEmpty()) else null }
        }.getOrNull()
    }

    /** Every object under [key] anywhere in [root] (YouTube's answers nest deeply and move about). */
    private fun find(root: Any?, key: String, out: MutableList<JSONObject> = ArrayList()): MutableList<JSONObject> {
        when (root) {
            is JSONObject -> root.keys().forEach { k ->
                val v = root.opt(k)
                if (k == key && v is JSONObject) out += v else find(v, key, out)
            }
            is JSONArray -> for (i in 0 until root.length()) find(root.opt(i), key, out)
        }
        return out
    }

    private fun runs(o: JSONObject?): List<JSONObject> {
        val a = o?.optJSONArray("runs") ?: return emptyList()
        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }
    }

    private fun text(o: JSONObject?): String = runs(o).joinToString("") { it.optString("text") }

    private fun bestThumb(o: JSONObject?): String? {
        val list = find(o, "thumbnail").flatMap { t ->
            val a = t.optJSONArray("thumbnails") ?: return@flatMap emptyList()
            (0 until a.length()).mapNotNull { a.optJSONObject(it) }
        }
        val u = list.maxByOrNull { it.optInt("width") }?.optString("url") ?: return null
        // Ask for a bigger square than the list's small one.
        return u.replace(Regex("=w\\d+-h\\d+"), "=w544-h544")
    }

    private fun browseId(o: JSONObject?) = o?.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")?.optString("browseId")?.takeIf { it.isNotBlank() }

    private fun flexRuns(r: JSONObject, i: Int): List<JSONObject> {
        val cols = r.optJSONArray("flexColumns") ?: return emptyList()
        return runs(cols.optJSONObject(i)?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")?.optJSONObject("text"))
    }

    private val clock = Regex("^\\d{1,2}:\\d{2}(:\\d{2})?$")

    private fun seconds(s: String): Int? {
        if (!clock.matches(s.trim())) return null
        return s.trim().split(':').map { it.toInt() }.fold(0) { acc, n -> acc * 60 + n }
    }

    /** A song row: its title, artists, album and length, wherever YouTube put them. */
    private fun song(r: JSONObject, albumArt: String? = null, albumTitle: String? = null, albumArtist: String? = null): MusicTrack? {
        val first = flexRuns(r, 0)
        val videoId = r.optJSONObject("playlistItemData")?.optString("videoId")?.takeIf { it.isNotBlank() }
            ?: first.firstNotNullOfOrNull { it.optJSONObject("navigationEndpoint")?.optJSONObject("watchEndpoint")?.optString("videoId")?.takeIf { v -> v.isNotBlank() } }
            ?: find(r.optJSONObject("overlay"), "watchEndpoint").firstOrNull()?.optString("videoId")?.takeIf { it.isNotBlank() }
            ?: return null
        val title = first.joinToString("") { it.optString("text") }.ifBlank { return null }
        val rest = (1 until (r.optJSONArray("flexColumns")?.length() ?: 1)).flatMap { flexRuns(r, it) }
        val artists = rest.filter { browseId(it)?.startsWith("UC") == true }.map { it.optString("text") }
        val album = rest.firstOrNull { browseId(it)?.startsWith("MPRE") == true }?.optString("text")
        val parts = rest.map { it.optString("text") }.filter { it.isNotBlank() && it != " • " && it != " & " && it != ", " }
        val fixed = r.optJSONArray("fixedColumns")?.optJSONObject(0)?.optJSONObject("musicResponsiveListItemFixedColumnRenderer")?.optJSONObject("text")
        val length = seconds(text(fixed)) ?: parts.firstNotNullOfOrNull { seconds(it) }
        val artist = artists.joinToString(" & ").ifBlank {
            parts.firstOrNull { seconds(it) == null && it != "Song" && it != "Video" && it != album } ?: albumArtist.orEmpty()
        }
        return MusicTrack(
            id = videoId,
            title = title,
            artist = artist,
            album = album ?: albumTitle,
            durationSec = length,
            artwork = bestThumb(r.optJSONObject("thumbnail")) ?: albumArt,
            isrc = null,
            streamUrl = null,
            addonId = ID,
        )
    }

    /** Just songs (for finding a song from elsewhere). */
    suspend fun searchSongs(q: String): List<MusicTrack> = if (enabled) searchSongsAny(q) else emptyList()

    /** The same search whether or not YouTube Music is switched on in Music (the video lookups use it). */
    private suspend fun searchSongsAny(q: String): List<MusicTrack> = withContext(Dispatchers.IO) {
        if (q.trim().length < 2) return@withContext emptyList()
        ask("search", JSONObject().put("query", q.trim()).put("params", java.net.URLDecoder.decode(SONGS, "UTF-8")))
            ?.let { find(it, "musicResponsiveListItemRenderer") }.orEmpty().mapNotNull { song(it) }.take(10)
    }

    suspend fun search(q: String): MusicResults = withContext(Dispatchers.IO) {
        if (!enabled || q.trim().length < 2) return@withContext MusicResults()
        fun items(filter: String) = ask("search", JSONObject().put("query", q.trim()).put("params", java.net.URLDecoder.decode(filter, "UTF-8")))
            ?.let { find(it, "musicResponsiveListItemRenderer") }.orEmpty()
        kotlinx.coroutines.coroutineScope {
            val songs = async { items(SONGS).mapNotNull { song(it) }.take(30) }
            val albums = async {
                items(ALBUMS).mapNotNull { r ->
                    val id = browseId(r)?.takeIf { it.startsWith("MPRE") } ?: return@mapNotNull null
                    val parts = flexRuns(r, 1).map { it.optString("text") }.filter { it.isNotBlank() && it != " • " }
                    MusicAlbum(id, text(r.optJSONArray("flexColumns")?.optJSONObject(0)?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")?.optJSONObject("text")),
                        parts.getOrNull(1), bestThumb(r.optJSONObject("thumbnail")), parts.lastOrNull { it.length == 4 && it.all(Char::isDigit) }, null, ID)
                }.take(20)
            }
            val artists = async {
                items(ARTISTS).mapNotNull { r ->
                    val id = browseId(r)?.takeIf { it.startsWith("UC") } ?: return@mapNotNull null
                    MusicArtist(id, flexRuns(r, 0).joinToString("") { it.optString("text") }, bestThumb(r.optJSONObject("thumbnail")), emptyList(), ID)
                }.take(20)
            }
            val playlists = async {
                items(PLAYLISTS).mapNotNull { r ->
                    val id = browseId(r)?.takeIf { it.startsWith("VL") } ?: return@mapNotNull null
                    val parts = flexRuns(r, 1).map { it.optString("text") }.filter { it.isNotBlank() && it != " • " }
                    MusicPlaylist(id, flexRuns(r, 0).joinToString("") { it.optString("text") }, parts.firstOrNull(), bestThumb(r.optJSONObject("thumbnail")), null, ID)
                }.take(20)
            }
            MusicResults(songs.await(), albums.await(), artists.await(), playlists.await())
        }
    }

    suspend fun album(a: MusicAlbum): MusicAlbumPage = withContext(Dispatchers.IO) {
        val o = ask("browse", JSONObject().put("browseId", a.id)) ?: throw MusicException("Couldn't open this album on YouTube Music.")
        val header = find(o, "musicResponsiveHeaderRenderer").firstOrNull() ?: find(o, "musicDetailHeaderRenderer").firstOrNull()
        val title = text(header?.optJSONObject("title")).ifBlank { a.title }
        val artist = text(header?.optJSONObject("straplineTextOne")).ifBlank { a.artist.orEmpty() }
        val art = bestThumb(header?.optJSONObject("thumbnail")) ?: a.artwork
        val year = text(header?.optJSONObject("subtitle")).split(" • ").lastOrNull { it.length == 4 && it.all(Char::isDigit) } ?: a.year
        val tracks = find(o, "musicResponsiveListItemRenderer").mapNotNull { song(it, art, title, artist) }
            .map { if (it.artist.isBlank()) it.copy(artist = artist) else it }
        if (tracks.isEmpty()) throw MusicException("YouTube Music had no songs for this album.")
        MusicAlbumPage(a.copy(title = title, artist = artist, artwork = art, year = year), null, tracks)
    }

    suspend fun artist(a: MusicArtist): MusicArtistPage = withContext(Dispatchers.IO) {
        val o = ask("browse", JSONObject().put("browseId", a.id)) ?: throw MusicException("Couldn't open this artist on YouTube Music.")
        val header = find(o, "musicImmersiveHeaderRenderer").firstOrNull() ?: find(o, "musicVisualHeaderRenderer").firstOrNull()
        val name = text(header?.optJSONObject("title")).ifBlank { a.name }
        val photo = bestThumb(header?.optJSONObject("thumbnail")) ?: a.artwork
        val bio = text(header?.optJSONObject("description")).ifBlank { null }
        val top = find(o, "musicShelfRenderer").firstOrNull()?.let { find(it, "musicResponsiveListItemRenderer") }.orEmpty()
            .mapNotNull { song(it) }.map { if (it.artist.isBlank()) it.copy(artist = name) else it }
        // The page's Albums and Singles & EPs are separate shelves: read each shelf's own title. (If no shelf
        // is named like that, say in another language, everything with an album link goes under Albums, and
        // a card that says Single or EP goes under Singles & EPs.)
        val albums = ArrayList<MusicAlbum>()
        val singles = ArrayList<MusicAlbum>()
        fun release(r: JSONObject, single: Boolean) {
            val id = browseId(r)?.takeIf { it.startsWith("MPRE") } ?: return
            val sub = text(r.optJSONObject("subtitle"))
            val kind = sub.split(" • ").firstOrNull()?.trim().orEmpty()
            val one = single || kind.equals("Single", true) || kind.equals("EP", true)
            val al = MusicAlbum(id, text(r.optJSONObject("title")), name, bestThumb(r.optJSONObject("thumbnailRenderer")), sub.split(" • ").lastOrNull { it.length == 4 && it.all(Char::isDigit) }, null, ID)
            (if (one) singles else albums).add(al)
        }
        var named = false
        for (shelf in find(o, "musicCarouselShelfRenderer")) {
            val title = text(find(shelf, "musicCarouselShelfBasicHeaderRenderer").firstOrNull()?.optJSONObject("title"))
            val isSingles = title.contains("single", true) || title.split(' ', '&', ',').any { it.equals("EP", true) || it.equals("EPs", true) }
            val isAlbums = !isSingles && title.contains("album", true)
            if (!isSingles && !isAlbums) continue
            named = true
            for (r in find(shelf, "musicTwoRowItemRenderer")) release(r, isSingles)
        }
        if (!named) for (r in find(o, "musicTwoRowItemRenderer")) release(r, false)
        val videos = videosIn(o, name)
        if (videos.isNotEmpty()) clipCache[name.split(" & ", ", ", " feat. ", " ft. ").first().trim().lowercase()] = videos
        MusicArtistPage(a.copy(name = name, artwork = photo), bio, top, albums.distinctBy { it.id }, videos, singles.distinctBy { it.id })
    }

    /**
     * Songs where [name] is a guest: credited on the song, or named in its title (feat. ...), but not its
     * lead artist. Found by searching YouTube Music for them, so it's best-effort: a few songs, in no
     * particular order.
     */
    suspend fun features(name: String): List<MusicTrack> = withContext(Dispatchers.IO) {
        if (!enabled || name.trim().length < 2) return@withContext emptyList()
        val me = name.trim().lowercase()
        val found = kotlinx.coroutines.coroutineScope {
            listOf("$name feat", "$name ft", "feat. $name", name).map { q -> async { runCatching { searchSongsAny(q) }.getOrDefault(emptyList()) } }.awaitAll().flatten()
        }
        found.distinctBy { it.id }.filter { t ->
            val a = t.artist.lowercase()
            val ti = t.title.lowercase()
            val inTitle = ti.contains(me) && (ti.contains("feat") || ti.contains("ft.") || ti.contains("with"))
            (a.contains(me) || inTitle) && !a.startsWith(me)
        }.take(12)
    }

    suspend fun playlist(p: MusicPlaylist): MusicPlaylistPage = withContext(Dispatchers.IO) {
        // Your own playlists (from signing in) come through YouTube's official API.
        if (!p.id.startsWith("VL") && signedIn) {
            val tracks = playlistItems(p.id)
            return@withContext MusicPlaylistPage(p, null, tracks)
        }
        val o = ask("browse", JSONObject().put("browseId", if (p.id.startsWith("VL")) p.id else "VL${p.id}"))
            ?: throw MusicException("Couldn't open this playlist on YouTube Music.")
        val tracks = find(o, "musicResponsiveListItemRenderer").mapNotNull { song(it) }
        MusicPlaylistPage(p, null, tracks)
    }

    /** One song of a "next up" list (YouTube Music's radio): title, artists and album in its byline. */
    private fun panelSong(r: JSONObject): MusicTrack? {
        val id = r.optString("videoId").takeIf { it.isNotBlank() } ?: return null
        val title = text(r.optJSONObject("title")).ifBlank { return null }
        val by = runs(r.optJSONObject("longBylineText"))
        val artists = by.filter { browseId(it)?.startsWith("UC") == true }.map { it.optString("text") }
        val album = by.firstOrNull { browseId(it)?.startsWith("MPRE") == true }?.optString("text")
        val artist = artists.joinToString(" & ").ifBlank { by.firstOrNull()?.optString("text").orEmpty() }
        return MusicTrack(id, title, artist, album, seconds(text(r.optJSONObject("lengthText"))), bestThumb(r), null, null, ID)
    }

    /** The question music.youtube.com asks for what comes with a song: its radio, and its video if it has one. */
    private fun nextBody(videoId: String, forVideo: Boolean = false) = JSONObject()
        .put("videoId", videoId)
        .put("playlistId", "RDAMVM$videoId")
        .put("isAudioOnly", true)
        .put("enablePersistentPlaylistPanel", true)
        .put("tunerSettingValue", "AUTOMIX_SETTING_NORMAL")
        .also {
            // Saying it's a song (as the web page does when you press play) is what makes YouTube
            // Music include the song's video, when it has one (the Song / Video switch).
            if (forVideo) it.put(
                "watchEndpointMusicSupportedConfigs",
                JSONObject().put(
                    "watchEndpointMusicConfig",
                    JSONObject().put("hasPersistentPlaylistPanel", true).put("musicVideoType", "MUSIC_VIDEO_TYPE_ATV"),
                ),
            )
        }

    /** What YouTube Music plays after the song [videoId] ("Start radio"). Empty when it can't be had. */
    suspend fun radio(videoId: String): List<MusicTrack> = withContext(Dispatchers.IO) {
        if (!enabled || videoId.isBlank()) return@withContext emptyList()
        fun ask1() = ask("next", nextBody(videoId))
        val o = ask1() ?: ask1() ?: return@withContext emptyList()
        find(o, "playlistPanelVideoRenderer").mapNotNull { panelSong(it) }.filter { it.id != videoId }.distinctBy { it.id }
    }

    /** The YouTube Music song that [t] is (looked for by name when it came from somewhere else). */
    private suspend fun songId(t: MusicTrack): String? {
        if (t.addonId == ID) return t.id
        val found = searchSongsAny("${t.title} ${t.artist}".trim())
        return (found.firstOrNull { it.title.equals(t.title, true) } ?: found.firstOrNull { it.title.contains(t.title, true) })?.id
    }

    /** A radio from [t]: its own YouTube Music one (finding the song there first, if it came from elsewhere). */
    suspend fun radioFor(t: MusicTrack): List<MusicTrack> {
        if (!enabled) return emptyList()
        val id = songId(t)
        return if (id.isNullOrBlank()) emptyList() else radio(id)
    }

    /** Music-video ids found already ("" = it has none), by track. */
    private val videoIds = java.util.concurrent.ConcurrentHashMap<String, String>()

    /**
     * The official music video for [t], when YouTube Music has one (what its Song / Video switch
     * shows), as a video id. A track that is itself a video is its own picture.
     */
    suspend fun videoOf(t: MusicTrack): String? = withContext(Dispatchers.IO) {
        val key = t.addonId + "|" + t.id
        videoIds[key]?.let { return@withContext it.ifEmpty { null } }
        val id = songId(t)?.takeIf { it.isNotBlank() } ?: return@withContext null
        val o = ask("next", nextBody(id, forVideo = true)) ?: return@withContext null
        val found = videoIn(o, id)
        videoIds[key] = found.orEmpty()
        found
    }

    /** The video for song [id] in a "next" answer: its counterpart video, or itself when it is a video. */
    private fun videoIn(o: JSONObject, id: String): String? {
        val counterpart = find(o, "playlistPanelVideoWrapperRenderer").firstOrNull()
            ?.optJSONArray("counterpart")?.optJSONObject(0)?.optJSONObject("counterpartRenderer")?.optJSONObject("playlistPanelVideoRenderer")
            ?.optString("videoId")?.takeIf { it.isNotBlank() }
        val type = find(o, "watchEndpointMusicConfig").firstOrNull()?.optString("musicVideoType").orEmpty()
        val own = id.takeIf { type == "MUSIC_VIDEO_TYPE_OMV" || type == "MUSIC_VIDEO_TYPE_UGC" || type == "MUSIC_VIDEO_TYPE_OFFICIAL_SOURCE_MUSIC" }
        return counterpart ?: own
    }

    /** A step-by-step check of the music-video lookups, for Settings (Test music videos). */
    suspend fun testVideos(): String = withContext(Dispatchers.IO) {
        val lines = ArrayList<String>()
        val song = searchSongsAny("Blinding Lights The Weeknd").firstOrNull()
        lines += if (song == null) "1. Song search: nothing came back from YouTube Music (offline, or YouTube changed its answer)."
        else "1. Song search: found \"${song.title}\" by ${song.artist}."
        var video: String? = null
        if (song != null) {
            val o = ask("next", nextBody(song.id, forVideo = true))
            if (o == null) {
                lines += "2. Video lookup: YouTube Music didn't answer."
            } else {
                video = videoIn(o, song.id)
                val items = find(o, "playlistPanelVideoRenderer").size
                val switches = find(o, "playlistPanelVideoWrapperRenderer").size
                val type = find(o, "watchEndpointMusicConfig").firstOrNull()?.optString("musicVideoType").orEmpty().ifBlank { "none given" }
                lines += "2. Video lookup: " + (video?.let { "found its video ($it)" } ?: "no video found") +
                    ". The answer had $items queue items, $switches with a video switch; this song's type: $type."
            }
        }
        val clips = artistClips("The Weeknd")
        lines += "3. Artist videos for The Weeknd (YouTube): " + if (clips.isEmpty()) "none found." else "${clips.size} found (first: \"${clips.first().title}\")."
        // The picture itself: the song's video, else an artist video, as the player would be given it.
        (video ?: clips.firstOrNull()?.id)?.let { v ->
            lines += "4. Picture of ${if (video != null) "the song's video" else "an artist video"} ($v), 1080p: " + youtube.explain(v, 1080)
        }
        lines += "YouTube Music in Music: " + if (enabled) "on." else "off (videos don't need it)."
        if (youtube.blocked || youtube.lastReport.contains("LOGIN_REQUIRED")) {
            lines += "So: YouTube is refusing Axon's video requests from this network right now (a \"confirm you're not a bot\" check). Apple's previews are used instead; the picture quality setting only matters when YouTube answers."
        }
        lines.joinToString("\n")
    }

    /**
     * The videos on an artist's page: those in its "Videos" shelf (each a "song" whose id is the
     * video's). Without such a shelf, only items YouTube marks as official music videos.
     */
    private fun videosIn(o: JSONObject, artist: String): List<MusicTrack> {
        val shelf = find(o, "musicCarouselShelfRenderer").firstOrNull { sh ->
            text(find(sh, "musicCarouselShelfBasicHeaderRenderer").firstOrNull()?.optJSONObject("title")).trim().equals("Videos", true)
        }
        fun type(r: JSONObject) = find(r, "watchEndpointMusicConfig").firstOrNull()?.optString("musicVideoType").orEmpty()
        val items = if (shelf != null) find(shelf, "musicTwoRowItemRenderer")
        else find(o, "musicTwoRowItemRenderer").filter { type(it) == "MUSIC_VIDEO_TYPE_OMV" }
        return items.mapNotNull { r ->
            val id = r.optJSONObject("navigationEndpoint")?.optJSONObject("watchEndpoint")?.optString("videoId")?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            val title = text(r.optJSONObject("title")).ifBlank { return@mapNotNull null }
            MusicTrack(id, title, artist, null, null, bestThumb(r.optJSONObject("thumbnailRenderer")), null, null, ID)
        }.distinctBy { it.id }
    }

    private val clipCache = java.util.concurrent.ConcurrentHashMap<String, List<MusicTrack>>()

    /** An artist's videos, from their YouTube Music page (found by name; nothing if the name doesn't match exactly). */
    suspend fun artistClips(name: String): List<MusicTrack> = withContext(Dispatchers.IO) {
        val first = name.split(" & ", ", ", " feat. ", " ft. ").first().trim()
        if (first.length < 2) return@withContext emptyList()
        val key = first.lowercase()
        clipCache[key]?.let { return@withContext it }
        val hit = ask("search", JSONObject().put("query", first).put("params", java.net.URLDecoder.decode(ARTISTS, "UTF-8")))
            ?.let { find(it, "musicResponsiveListItemRenderer") }.orEmpty()
            .firstNotNullOfOrNull { r ->
                browseId(r)?.takeIf { it.startsWith("UC") }?.let { id -> id to flexRuns(r, 0).joinToString("") { it.optString("text") } }
            }
        if (hit == null || !hit.second.equals(first, true)) return@withContext emptyList()
        val o = ask("browse", JSONObject().put("browseId", hit.first)) ?: return@withContext emptyList()
        videosIn(o, hit.second).also { if (it.isNotEmpty()) clipCache[key] = it }
    }

    /** Songs by [artist], from a YouTube Music search: the last resort for a radio, so it never comes up empty. */
    suspend fun songsBy(artist: String): List<MusicTrack> {
        val first = artist.split(" & ", ", ", " feat. ", " ft. ").first().trim()
        if (first.isBlank()) return emptyList()
        val all = searchSongs(first)
        return all.filter { it.artist.contains(first, true) }.ifEmpty { all }.shuffled()
    }

    /** A song's audio, through the same YouTube reader trailers use. */
    suspend fun stream(t: MusicTrack): MusicStream {
        val s = youtube.resolve(t.id, 0, audioOnly = true) ?: throw MusicException("YouTube didn't give a stream for this song.")
        val url = s.audio ?: s.video ?: throw MusicException("YouTube didn't give a stream for this song.")
        return MusicStream(
            url = url,
            manifest = if (s.hls) "hls" else null,
            encrypted = false,
            licenseUrl = null,
            licenseHeaders = emptyMap(),
            quality = null,
            via = NAME,
            expiresAt = s.expires / 1000,
        )
    }

    // ---- signing in (optional): your playlists and liked songs, through YouTube's official API

    val hasClient: Boolean get() = settings.secret(CLIENT_ID).isNotBlank() && settings.secret(CLIENT_SECRET).isNotBlank()
    val signedIn: Boolean get() = settings.secret(REFRESH).isNotBlank()

    data class SignIn(val deviceCode: String, val userCode: String, val url: String, val interval: Int, val expiresIn: Int)

    /** Starts Google's TV sign-in: a code to enter at google.com/device. */
    suspend fun startSignIn(): SignIn = withContext(Dispatchers.IO) {
        val form = FormBody.Builder()
            .add("client_id", settings.secret(CLIENT_ID))
            .add("scope", "https://www.googleapis.com/auth/youtube.readonly")
            .build()
        val body = runCatching {
            http.newCall(Request.Builder().url("https://oauth2.googleapis.com/device/code").post(form).build()).execute().use { it.body?.string().orEmpty() }
        }.getOrElse { throw MusicException("Couldn't reach Google.") }
        val o = runCatching { JSONObject(body) }.getOrNull() ?: throw MusicException("Google sent something unexpected.")
        if (o.has("error")) throw MusicException("Google refused: ${o.optString("error")}. Check the client ID is a \"TVs and Limited Input devices\" app.")
        SignIn(o.optString("device_code"), o.optString("user_code"), o.optString("verification_url").ifBlank { "https://www.google.com/device" }, o.optInt("interval", 5), o.optInt("expires_in", 900))
    }

    /** Waits for you to approve on your phone. True once signed in. */
    suspend fun finishSignIn(s: SignIn): Boolean = withContext(Dispatchers.IO) {
        val until = System.currentTimeMillis() + s.expiresIn * 1000L
        var wait = s.interval.coerceAtLeast(5)
        while (System.currentTimeMillis() < until) {
            delay(wait * 1000L)
            val form = FormBody.Builder()
                .add("client_id", settings.secret(CLIENT_ID))
                .add("client_secret", settings.secret(CLIENT_SECRET))
                .add("device_code", s.deviceCode)
                .add("grant_type", "urn:ietf:params:oauth:grant-type:device_code")
                .build()
            val o = runCatching {
                http.newCall(Request.Builder().url("https://oauth2.googleapis.com/token").post(form).build()).execute().use { JSONObject(it.body?.string().orEmpty()) }
            }.getOrNull() ?: continue
            when (o.optString("error")) {
                "" -> {
                    val refresh = o.optString("refresh_token")
                    if (refresh.isBlank()) throw MusicException("Google didn't give a lasting sign-in.")
                    settings.setSecret(REFRESH, refresh)
                    access = o.optString("access_token") to System.currentTimeMillis() + o.optLong("expires_in", 3600) * 1000 - 60_000
                    return@withContext true
                }
                "authorization_pending" -> Unit
                "slow_down" -> wait += 5
                "access_denied" -> throw MusicException("The sign-in was declined.")
                "expired_token" -> throw MusicException("The code expired. Try again.")
                else -> throw MusicException("Google refused the sign-in (${o.optString("error")}).")
            }
        }
        throw MusicException("The code expired. Try again.")
    }

    fun signOut() {
        settings.setSecret(REFRESH, "")
        access = null
    }

    @Volatile private var access: Pair<String, Long>? = null

    private fun token(): String? {
        access?.takeIf { it.second > System.currentTimeMillis() }?.let { return it.first }
        val refresh = settings.secret(REFRESH).ifBlank { return null }
        val form = FormBody.Builder()
            .add("client_id", settings.secret(CLIENT_ID))
            .add("client_secret", settings.secret(CLIENT_SECRET))
            .add("refresh_token", refresh)
            .add("grant_type", "refresh_token")
            .build()
        val o = runCatching {
            http.newCall(Request.Builder().url("https://oauth2.googleapis.com/token").post(form).build()).execute().use { JSONObject(it.body?.string().orEmpty()) }
        }.getOrNull() ?: return null
        if (o.optString("error") == "invalid_grant") {
            // Signed out elsewhere, or the Google app's sign-ins expire: sign in again.
            settings.setSecret(REFRESH, "")
            return null
        }
        val t = o.optString("access_token").ifBlank { return null }
        access = t to System.currentTimeMillis() + o.optLong("expires_in", 3600) * 1000 - 60_000
        return t
    }

    private fun api(path: String, params: Map<String, String>): JSONObject? {
        val t = token() ?: return null
        val b = "https://www.googleapis.com/youtube/v3/$path".toHttpUrl().newBuilder()
        params.forEach { (k, v) -> b.addQueryParameter(k, v) }
        return runCatching {
            http.newCall(Request.Builder().url(b.build()).header("Authorization", "Bearer $t").build()).execute().use { r ->
                if (r.isSuccessful) JSONObject(r.body?.string().orEmpty()) else null
            }
        }.getOrNull()
    }

    /** Your YouTube playlists. */
    suspend fun myPlaylists(): List<MusicPlaylist> = withContext(Dispatchers.IO) {
        if (!signedIn) return@withContext emptyList()
        val o = api("playlists", mapOf("mine" to "true", "part" to "snippet,contentDetails", "maxResults" to "50")) ?: return@withContext emptyList()
        val a = o.optJSONArray("items") ?: return@withContext emptyList()
        (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map { p ->
            val sn = p.optJSONObject("snippet")
            val th = sn?.optJSONObject("thumbnails")
            val art = listOf("maxres", "standard", "high", "medium", "default").firstNotNullOfOrNull { th?.optJSONObject(it)?.optString("url")?.takeIf { u -> u.isNotBlank() } }
            MusicPlaylist(p.optString("id"), sn?.optString("title").orEmpty(), null, art, p.optJSONObject("contentDetails")?.optInt("itemCount"), ID)
        }
    }

    /** The songs you've liked on YouTube. */
    suspend fun liked(): List<MusicTrack> = withContext(Dispatchers.IO) {
        if (!signedIn) return@withContext emptyList()
        val all = playlistItems("LL")
        // Only music: YouTube files everything you like in one list, so keep what it calls Music.
        val music = HashSet<String>()
        all.map { it.id }.chunked(50).forEach { ids ->
            val o = api("videos", mapOf("id" to ids.joinToString(","), "part" to "snippet", "maxResults" to "50")) ?: return@forEach
            val a = o.optJSONArray("items") ?: return@forEach
            for (i in 0 until a.length()) {
                val v = a.optJSONObject(i) ?: continue
                if (v.optJSONObject("snippet")?.optString("categoryId") == "10") music += v.optString("id")
            }
        }
        all.filter { it.id in music }.map { t ->
            // "Artist - Song (Official Video)" titles: the song's own name where it's clear.
            val dash = t.title.indexOf(" - ")
            if (dash > 0 && t.artist.isNotBlank() && t.title.startsWith(t.artist, ignoreCase = true)) {
                t.copy(title = t.title.substring(dash + 3).replace(Regex("\\s*[(\\[](official|lyric|audio|music|video|visuali)[^)\\]]*[)\\]]", RegexOption.IGNORE_CASE), "").trim())
            } else t
        }
    }

    private fun playlistItems(id: String): List<MusicTrack> {
        val out = ArrayList<MusicTrack>()
        var page: String? = null
        repeat(4) {
            val o = api("playlistItems", buildMap {
                put("playlistId", id)
                put("part", "snippet")
                put("maxResults", "50")
                page?.let { put("pageToken", it) }
            }) ?: return out
            val a = o.optJSONArray("items") ?: return out
            for (i in 0 until a.length()) {
                val sn = a.optJSONObject(i)?.optJSONObject("snippet") ?: continue
                val vid = sn.optJSONObject("resourceId")?.optString("videoId")?.takeIf { it.isNotBlank() } ?: continue
                val th = sn.optJSONObject("thumbnails")
                val art = listOf("maxres", "standard", "high", "medium", "default").firstNotNullOfOrNull { th?.optJSONObject(it)?.optString("url")?.takeIf { u -> u.isNotBlank() } }
                val owner = sn.optString("videoOwnerChannelTitle").removeSuffix(" - Topic")
                out += MusicTrack(vid, sn.optString("title"), owner, null, null, art, null, null, ID)
            }
            page = o.optString("nextPageToken").takeIf { it.isNotBlank() } ?: return out
        }
        return out
    }
}
