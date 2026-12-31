package com.mymusic.shared.data

import androidx.compose.runtime.Immutable
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Immutable
@Serializable
data class Track(
    val id: String,
    val title: String,
    val artist: String,
    val durationSeconds: Int,
    val genre: String = "",
    val artworkUrl: String? = null,
    val streamUrl: String,
    val provider: String = "audius"
)

@Serializable
internal data class AudiusTracksResponse(
    val data: List<AudiusTrackDto> = emptyList()
)

@Serializable
internal data class AudiusTrackDto(
    val id: String,
    val title: String = "Unknown Title",
    val duration: Int = 0,
    val genre: String? = null,
    val user: AudiusUserDto? = null,
    val artwork: AudiusArtworkDto? = null
)

@Serializable
internal data class AudiusUserDto(
    val name: String = "Unknown Artist"
)

@Serializable
internal data class AudiusArtworkDto(
    @SerialName("150x150") val small: String? = null,
    @SerialName("480x480") val medium: String? = null,
    @SerialName("1000x1000") val large: String? = null
)
