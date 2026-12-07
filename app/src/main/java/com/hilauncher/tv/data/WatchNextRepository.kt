package com.hilauncher.tv.data

import android.content.Context
import android.database.Cursor
import androidx.tvprovider.media.tv.TvContractCompat

data class WatchNextItem(
    val id: Long,
    val packageName: String,
    val appName: String,
    val title: String,
    val subtitle: String,
    val posterUri: String?,
    val intentUri: String?,
    val playbackPositionMs: Int,
    val durationMs: Int,
    val lastEngagementTime: Long
) {
    val progressRatio: Float
        get() = if (durationMs > 0 && playbackPositionMs > 0) {
            (playbackPositionMs.toFloat() / durationMs.toFloat()).coerceIn(0.02f, 1f)
        } else {
            0f
        }
}

data class WatchNextResult(
    val items: List<WatchNextItem>,
    val detectedSourcePackages: Set<String>,
    val hasPermission: Boolean
)

class WatchNextRepository(
    private val context: Context,
    private val appRepository: AppRepository
) {

    fun loadWatchNext(disabledPackages: Set<String>): WatchNextResult {
        val items = ArrayList<WatchNextItem>()
        val sources = LinkedHashSet<String>()

        val projection = arrayOf(
            TvContractCompat.WatchNextPrograms._ID,
            TvContractCompat.WatchNextPrograms.COLUMN_PACKAGE_NAME,
            TvContractCompat.WatchNextPrograms.COLUMN_TITLE,
            TvContractCompat.WatchNextPrograms.COLUMN_EPISODE_TITLE,
            TvContractCompat.WatchNextPrograms.COLUMN_SEASON_DISPLAY_NUMBER,
            TvContractCompat.WatchNextPrograms.COLUMN_EPISODE_DISPLAY_NUMBER,
            TvContractCompat.WatchNextPrograms.COLUMN_POSTER_ART_URI,
            TvContractCompat.WatchNextPrograms.COLUMN_THUMBNAIL_URI,
            TvContractCompat.WatchNextPrograms.COLUMN_INTENT_URI,
            TvContractCompat.WatchNextPrograms.COLUMN_LAST_PLAYBACK_POSITION_MILLIS,
            TvContractCompat.WatchNextPrograms.COLUMN_DURATION_MILLIS,
            TvContractCompat.WatchNextPrograms.COLUMN_LAST_ENGAGEMENT_TIME_UTC_MILLIS,
            TvContractCompat.WatchNextPrograms.COLUMN_BROWSABLE
        )

        val cursor: Cursor? = try {
            context.contentResolver.query(
                TvContractCompat.WatchNextPrograms.CONTENT_URI,
                projection,
                null,
                null,
                "${TvContractCompat.WatchNextPrograms.COLUMN_LAST_ENGAGEMENT_TIME_UTC_MILLIS} DESC"
            )
        } catch (_: SecurityException) {
            return WatchNextResult(emptyList(), emptySet(), hasPermission = false)
        } catch (_: Exception) {
            return WatchNextResult(emptyList(), emptySet(), hasPermission = true)
        }

        cursor?.use { c ->
            val idxId = c.getColumnIndex(TvContractCompat.WatchNextPrograms._ID)
            val idxPkg = c.getColumnIndex(TvContractCompat.WatchNextPrograms.COLUMN_PACKAGE_NAME)
            val idxTitle = c.getColumnIndex(TvContractCompat.WatchNextPrograms.COLUMN_TITLE)
            val idxEpTitle = c.getColumnIndex(TvContractCompat.WatchNextPrograms.COLUMN_EPISODE_TITLE)
            val idxSeason = c.getColumnIndex(TvContractCompat.WatchNextPrograms.COLUMN_SEASON_DISPLAY_NUMBER)
            val idxEpisode = c.getColumnIndex(TvContractCompat.WatchNextPrograms.COLUMN_EPISODE_DISPLAY_NUMBER)
            val idxPoster = c.getColumnIndex(TvContractCompat.WatchNextPrograms.COLUMN_POSTER_ART_URI)
            val idxThumb = c.getColumnIndex(TvContractCompat.WatchNextPrograms.COLUMN_THUMBNAIL_URI)
            val idxIntent = c.getColumnIndex(TvContractCompat.WatchNextPrograms.COLUMN_INTENT_URI)
            val idxPos = c.getColumnIndex(TvContractCompat.WatchNextPrograms.COLUMN_LAST_PLAYBACK_POSITION_MILLIS)
            val idxDur = c.getColumnIndex(TvContractCompat.WatchNextPrograms.COLUMN_DURATION_MILLIS)
            val idxEng = c.getColumnIndex(TvContractCompat.WatchNextPrograms.COLUMN_LAST_ENGAGEMENT_TIME_UTC_MILLIS)
            val idxBrowsable = c.getColumnIndex(TvContractCompat.WatchNextPrograms.COLUMN_BROWSABLE)

            while (c.moveToNext()) {
                val browsable = if (idxBrowsable >= 0) c.getInt(idxBrowsable) else 1
                if (browsable == 0) continue

                val pkg = if (idxPkg >= 0) c.getString(idxPkg).orEmpty() else ""
                if (pkg.isBlank()) continue
                sources.add(pkg)

                if (disabledPackages.contains(pkg)) continue

                val title = if (idxTitle >= 0) c.getString(idxTitle).orEmpty() else ""
                if (title.isBlank()) continue

                val appName = appRepository.getAppLabel(pkg)
                val season = if (idxSeason >= 0) c.getString(idxSeason).orEmpty() else ""
                val episode = if (idxEpisode >= 0) c.getString(idxEpisode).orEmpty() else ""
                val epTitle = if (idxEpTitle >= 0) c.getString(idxEpTitle).orEmpty() else ""

                val subtitle = buildString {
                    if (season.isNotBlank() && episode.isNotBlank()) {
                        append("S${season}B${episode}")
                        if (epTitle.isNotBlank()) append(" • $epTitle")
                        append(" • $appName")
                    } else if (epTitle.isNotBlank()) {
                        append("$epTitle • $appName")
                    } else {
                        append(appName)
                    }
                }

                val poster = (if (idxPoster >= 0) c.getString(idxPoster) else null)
                    ?.takeIf { it.isNotBlank() }
                    ?: (if (idxThumb >= 0) c.getString(idxThumb) else null)?.takeIf { it.isNotBlank() }

                items.add(
                    WatchNextItem(
                        id = if (idxId >= 0) c.getLong(idxId) else 0L,
                        packageName = pkg,
                        appName = appName,
                        title = title,
                        subtitle = subtitle,
                        posterUri = poster,
                        intentUri = if (idxIntent >= 0) c.getString(idxIntent) else null,
                        playbackPositionMs = if (idxPos >= 0) c.getInt(idxPos) else 0,
                        durationMs = if (idxDur >= 0) c.getInt(idxDur) else 0,
                        lastEngagementTime = if (idxEng >= 0) c.getLong(idxEng) else 0L
                    )
                )
            }
        }

        return WatchNextResult(items, sources, hasPermission = true)
    }
}
