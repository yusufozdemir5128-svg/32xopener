package com.example.data

import android.Manifest
import android.webkit.PermissionRequest
import java.util.UUID

enum class SitePermissionType(
    val key: String,
    val androidPermissions: List<String>,
    val webResource: String? = null
) {
    CAMERA(
        key = "camera",
        androidPermissions = listOf(Manifest.permission.CAMERA),
        webResource = PermissionRequest.RESOURCE_VIDEO_CAPTURE
    ),
    MICROPHONE(
        key = "microphone",
        androidPermissions = listOf(Manifest.permission.RECORD_AUDIO),
        webResource = PermissionRequest.RESOURCE_AUDIO_CAPTURE
    ),
    LOCATION(
        key = "location",
        androidPermissions = listOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ),
        webResource = null
    ),
    PROTECTED_MEDIA(
        key = "protected_media",
        androidPermissions = emptyList(),
        webResource = PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID
    );

    companion object {
        fun fromWebResources(resources: Array<String>): List<SitePermissionType> {
            return resources.mapNotNull { res ->
                when (res) {
                    PermissionRequest.RESOURCE_VIDEO_CAPTURE -> CAMERA
                    PermissionRequest.RESOURCE_AUDIO_CAPTURE -> MICROPHONE
                    PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID -> PROTECTED_MEDIA
                    else -> null
                }
            }.distinct()
        }
    }
}

enum class SitePermissionDecision(val storageValue: String) {
    ASK("ask"),
    ALLOW("allow"),
    BLOCK("block");

    companion object {
        fun fromStorage(raw: String?): SitePermissionDecision {
            return entries.firstOrNull { it.storageValue == raw } ?: ASK
        }
    }
}

data class PendingWebPermissionPrompt(
    val id: String = UUID.randomUUID().toString(),
    val host: String,
    val types: List<SitePermissionType>,
    val isGeolocation: Boolean = false
)
