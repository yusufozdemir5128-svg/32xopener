package com.example.data

import org.json.JSONObject

enum class VideoAspectMode(val storageKey: String, val label: String) {
    ORIGINAL("original", "Orijinal"),
    RATIO_9_16("9_16", "9:16"),
    RATIO_16_9("16_9", "16:9"),
    FULLSCREEN("fullscreen", "Tam ekran");

    companion object {
        fun fromStorage(raw: String?): VideoAspectMode {
            return entries.firstOrNull { it.storageKey == raw } ?: ORIGINAL
        }
    }
}

/**
 * Per-player aspect ratio preference persisted independently for the normal Video Player
 * and the vertical Shorts player.
 */
data class VideoDisplaySettings(
    val aspectMode: VideoAspectMode = VideoAspectMode.ORIGINAL
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("aspectMode", aspectMode.storageKey)
    }

    companion object {
        fun fromJson(
            obj: JSONObject?,
            defaultAspect: VideoAspectMode = VideoAspectMode.ORIGINAL
        ): VideoDisplaySettings {
            if (obj == null) return VideoDisplaySettings(aspectMode = defaultAspect)
            return VideoDisplaySettings(
                aspectMode = VideoAspectMode.fromStorage(
                    obj.optString("aspectMode", defaultAspect.storageKey)
                )
            )
        }
    }
}
