package com.github.sonarahq.sonara.protocol

import kotlinx.serialization.Serializable

@Serializable
data class Config(
    val providers: List<String>? = null,
    val sources: SourcesConfig? = null,
    val lyricsSources: LyricsSourcesConfig? = null,
    val sonameta: SonaMetaConfig? = null,
    val spotify: SpotifyConfig? = null,
    val appleMusic: AppleMusicConfig? = null,
    val pandora: PandoraConfig? = null,
    val deezer: DeezerConfig? = null,
    val yandexMusic: YandexMusicConfig? = null,
    val vkMusic: VkMusicConfig? = null,
    val qobuz: QobuzConfig? = null,
    val ytdlp: YtdlpConfig? = null,
    val amazonMusic: AmazonMusicConfig? = null,
    val floweryTTS: FloweryTTSConfig? = null,
    val youtube: YouTubeConfig? = null,
    val tidal: TidalConfig? = null,
    val jiosaavn: JioSaavnConfig? = null,
    val audiomack: AudiomackConfig? = null,
    val gaana: GaanaConfig? = null,
    val soundcloud: SoundCloudConfig? = null,
)

@Serializable
data class SourcesConfig(
    val spotify: Boolean? = null,
    val amazonMusic: Boolean? = null,
    val appleMusic: Boolean? = null,
    val deezer: Boolean? = null,
    val yandexMusic: Boolean? = null,
    val floweryTTS: Boolean? = null,
    val youtube: Boolean? = null,
    val vkMusic: Boolean? = null,
    val qobuz: Boolean? = null,
    val tidal: Boolean? = null,
    val ytdlp: Boolean? = null,
    val jiosaavn: Boolean? = null,
    val audiomack: Boolean? = null,
    val gaana: Boolean? = null,
    val soundcloud: Boolean? = null,
    val pandora: Boolean? = null,
)

@Serializable
data class LyricsSourcesConfig(
    val deezer: Boolean? = null,
    val youtube: Boolean? = null,
    val yandexMusic: Boolean? = null,
    val vkMusic: Boolean? = null,
    val lrcLib: Boolean? = null,
    val genius: Boolean? = null,
    val spotify: Boolean? = null,
)

@Serializable
data class HttpProxyConfig(
    val url: String? = null,
    val username: String? = null,
    val password: String? = null,
)

@Serializable
data class SonaMetaConfig(
    val url: String? = null,
    val key: String? = null,
    val sources: List<String>? = null,
)

@Serializable
data class SpotifyConfig(
    val anonymousTokenUrl: String? = null,
    val resolvePlaylistUrl: String? = null,
    val clientId: String? = null,
    val clientSecret: String? = null,
    val countryCode: String? = null,
    val playlistLoadLimit: Int? = null,
    val albumLoadLimit: Int? = null,
    val resolveArtistsInSearch: Boolean? = null,
    val localFiles: Boolean? = null,
)

@Serializable
data class AppleMusicConfig(
    val mediaAPIToken: String? = null,
    val countryCode: String? = null,
    val playlistLoadLimit: Int? = null,
    val albumLoadLimit: Int? = null,
)

@Serializable
data class PandoraConfig(
    val csrfToken: String? = null,
    val authToken: String? = null,
    val remoteTokenUrl: String? = null,
)

@Serializable
data class DeezerConfig(
    val masterDecryptionKey: String? = null,
    val arl: String? = null,
    val formats: List<DeezerTrackFormat>? = null,
)

@Suppress("unused")
@Serializable
enum class DeezerTrackFormat {
    FLAC,
    MP3_320,
    MP3_256,
    MP3_128,
    MP3_64,
    AAC_64
}

@Serializable
data class YandexMusicConfig(
    val accessToken: String? = null,
    val playlistLoadLimit: Int? = null,
    val albumLoadLimit: Int? = null,
    val artistLoadLimit: Int? = null,
    val proxy: HttpProxyConfig? = null,
)

@Serializable
data class VkMusicConfig(
    val userToken: String? = null,
    val playlistLoadLimit: Int? = null,
    val artistLoadLimit: Int? = null,
    val recommendationLoadLimit: Int? = null,
    val proxy: HttpProxyConfig? = null,
)

@Serializable
data class QobuzConfig(
    val userOauthToken: String? = null,
    val appId: String? = null,
    val appSecret: String? = null,
)

@Serializable
data class YtdlpConfig(
    val path: String? = null,
    val searchLimit: Int? = null,
    val customLoadArgs: List<String>? = null,
    val customPlaybackArgs: List<String>? = null,
)

@Serializable
data class AmazonMusicConfig(
    val searchLimit: Int? = null,
    val apiUrl: String? = null,
)

@Serializable
data class FloweryTTSConfig(
    val voice: String? = null,
    val translate: Boolean? = null,
    val silence: Int? = null,
    val speed: Float? = null,
    val audioFormat: String? = null,
)

@Serializable
data class YouTubeConfig(
    val countryCode: String? = null,
    val language: String? = null,
)

@Serializable
data class TidalConfig(
    val countryCode: String? = null,
    val searchLimit: Int? = null,
    val token: String? = null,
    val hifiApis: List<String>? = null,
    val hifiQualities: List<String>? = null,
)

@Serializable
data class JioSaavnConfig(
    val proxy: HttpProxyConfig? = null,
    val decryption: JioSaavnDecryptionConfig? = null,
)

@Serializable
data class JioSaavnDecryptionConfig(
    val algorithm: String? = null,
    val transformation: String? = null,
    val secretKey: String? = null,
)

@Serializable
data class AudiomackConfig(
    val searchLimit: Int? = null,
    val artistTrackLimit: Int? = null,
    val consumerKey: String? = null,
    val consumerSecret: String? = null,
)

@Serializable
data class GaanaConfig(
    val apiUrl: String? = null,
)

@Serializable
data class SoundCloudConfig(
    val searchLimit: Int? = null,
    val userTrackLimit: Int? = null,
    val ffmpegPath: String? = null,
)
