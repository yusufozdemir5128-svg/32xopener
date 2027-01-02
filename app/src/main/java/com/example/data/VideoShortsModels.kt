package com.example.data

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * A single continuous [startMs]..[endMs] range inside a video.
 */
data class VideoSegmentPart(
    val startMs: Long,
    val endMs: Long
) {
    val durationMs: Long
        get() = (endMs - startMs).coerceAtLeast(0L)
}

/**
 * A named Shorts clip made of 1..N stitched [VideoSegmentPart] ranges from a single source video.
 */
data class VideoShortSegment(
    val id: String = UUID.randomUUID().toString(),
    val videoKey: String,
    val title: String,
    val parts: List<VideoSegmentPart>,
    val createdAt: Long = System.currentTimeMillis()
) {
    val validParts: List<VideoSegmentPart>
        get() = parts.filter { it.endMs > it.startMs }

    val totalDurationMs: Long
        get() = validParts.sumOf { it.durationMs }

    /**
     * Maps a virtual offset inside [0..totalDurationMs] to (partIndex, absoluteVideoMs).
     */
    fun mapVirtualToPart(virtualMs: Long): Pair<Int, Long> {
        val list = validParts
        if (list.isEmpty()) return 0 to 0L
        var remaining = virtualMs.coerceIn(0L, totalDurationMs)
        list.forEachIndexed { idx, part ->
            if (remaining <= part.durationMs || idx == list.lastIndex) {
                val pos = (part.startMs + remaining).coerceIn(part.startMs, part.endMs)
                return idx to pos
            }
            remaining -= part.durationMs
        }
        return 0 to list.first().startMs
    }

    /**
     * Maps (partIndex, absoluteVideoMs) back to the stitched virtual timeline position [0..totalDurationMs].
     */
    fun mapPartToVirtual(partIndex: Int, absoluteMs: Long): Long {
        val list = validParts
        if (list.isEmpty()) return 0L
        val safeIdx = partIndex.coerceIn(0, list.lastIndex)
        var acc = 0L
        for (i in 0 until safeIdx) {
            acc += list[i].durationMs
        }
        val cur = list[safeIdx]
        val offset = (absoluteMs - cur.startMs).coerceIn(0L, cur.durationMs)
        return (acc + offset).coerceIn(0L, totalDurationMs)
    }

    fun toJson(): JSONObject {
        val partsArr = JSONArray()
        validParts.forEach { p ->
            partsArr.put(
                JSONObject().apply {
                    put("startMs", p.startMs)
                    put("endMs", p.endMs)
                }
            )
        }
        return JSONObject().apply {
            put("id", id)
            put("videoKey", videoKey)
            put("title", title)
            put("createdAt", createdAt)
            put("parts", partsArr)
        }
    }

    companion object {
        fun fromJson(obj: JSONObject, fallbackVideoKey: String): VideoShortSegment? {
            val videoKey = obj.optString("videoKey", fallbackVideoKey).trim()
            if (videoKey.isEmpty()) return null
            val partsArr = obj.optJSONArray("parts") ?: return null
            val parsedParts = ArrayList<VideoSegmentPart>(partsArr.length())
            for (i in 0 until partsArr.length()) {
                val po = partsArr.optJSONObject(i) ?: continue
                val s = po.optLong("startMs", -1L)
                val e = po.optLong("endMs", -1L)
                if (s >= 0L && e > s) {
                    parsedParts.add(VideoSegmentPart(s, e))
                }
            }
            if (parsedParts.isEmpty()) return null
            val id = obj.optString("id").trim().ifBlank { UUID.randomUUID().toString() }
            val title = obj.optString("title", "").trim().take(80)
            val createdAt = obj.optLong("createdAt", System.currentTimeMillis())
            return VideoShortSegment(
                id = id,
                videoKey = videoKey,
                title = title,
                parts = parsedParts,
                createdAt = createdAt
            )
        }

        fun formatTimeCompact(ms: Long): String {
            val totalSeconds = (ms.coerceAtLeast(0L)) / 1000L
            val hours = totalSeconds / 3600L
            val minutes = (totalSeconds % 3600L) / 60L
            val seconds = totalSeconds % 60L
            return if (hours > 0L) {
                "%d:%02d:%02d".format(hours, minutes, seconds)
            } else {
                "%d:%02d".format(minutes, seconds)
            }
        }

        /**
         * Parses "SS", "MM:SS", or "HH:MM:SS" (also tolerates ".", "-", or spaces) into milliseconds.
         */
        fun parseTimeToMs(raw: String): Long? {
            val clean = raw.trim()
                .replace('-', ':')
                .replace('.', ':')
                .replace(',', ':')
                .replace(' ', ':')
                .replace(Regex(":+"), ":")
            if (clean.isEmpty()) return null
            val tokens = clean.split(':').filter { it.isNotEmpty() }
            if (tokens.isEmpty() || tokens.size > 3) return null
            val nums = tokens.map { it.toLongOrNull() ?: return null }
            if (nums.any { it < 0L }) return null
            val totalSec = when (nums.size) {
                1 -> nums[0]
                2 -> {
                    if (nums[1] >= 60L) return null
                    nums[0] * 60L + nums[1]
                }
                else -> {
                    if (nums[1] >= 60L || nums[2] >= 60L) return null
                    nums[0] * 3600L + nums[1] * 60L + nums[2]
                }
            }
            return totalSec * 1000L
        }
    }
}
