package com.github.sonarahq.sonara.plugin;

import com.github.topi314.lavalyrics.AudioLyricsManager;
import com.github.topi314.lavalyrics.LyricsManager;
import com.github.topi314.lavalyrics.api.LyricsManagerConfiguration;
import com.github.topi314.lavasearch.AudioSearchManager;
import com.github.topi314.lavasearch.SearchManager;
import com.github.topi314.lavasearch.api.SearchManagerConfiguration;
import com.github.sonarahq.sonara.applemusic.AppleMusicSourceManager;
import com.github.sonarahq.sonara.amazonmusic.AmazonMusicSourceManager;
import com.github.sonarahq.sonara.audiomack.AudiomackAudioSourceManager;
import com.github.sonarahq.sonara.deezer.DeezerAudioSourceManager;
import com.github.sonarahq.sonara.flowerytts.FloweryTTSSourceManager;
import com.github.sonarahq.sonara.gaana.GaanaAudioSourceManager;
import com.github.sonarahq.sonara.jiosaavn.JioSaavnAudioSourceManager;
import com.github.sonarahq.sonara.genius.GeniusLyricsManager;
import com.github.sonarahq.sonara.lrclib.LrcLibLyricsManager;
import com.github.sonarahq.sonara.mirror.DefaultMirroringAudioTrackResolver;
import com.github.sonarahq.sonara.pandora.PandoraSourceManager;
import com.github.sonarahq.sonara.plugin.config.*;
import com.github.sonarahq.sonara.plugin.service.ProxyConfigurationService;
import com.github.sonarahq.sonara.qobuz.QobuzAudioSourceManager;

import com.github.sonarahq.sonara.sonameta.SonaMetaSourceManager;
import com.github.sonarahq.sonara.soundcloud.SoundCloudAudioSourceManager;
import com.github.sonarahq.sonara.spotify.SpotifySourceManager;
import com.github.sonarahq.sonara.tidal.TidalSourceManager;
import com.github.sonarahq.sonara.vkmusic.VkMusicSourceManager;
import com.github.sonarahq.sonara.yandexmusic.YandexMusicSourceManager;
import com.github.sonarahq.sonara.youtube.YoutubeSearchManager;
import com.github.sonarahq.sonara.ytdlp.YtdlpAudioSourceManager;
import com.sedmelluq.discord.lavaplayer.player.AudioPlayerManager;
import com.sedmelluq.discord.lavaplayer.source.AudioSourceManager;
import com.sedmelluq.discord.lavaplayer.tools.io.HttpConfigurable;
import dev.arbjerg.lavalink.api.AudioPlayerManagerConfiguration;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.bind.BindException;
import org.springframework.boot.context.properties.bind.UnboundConfigurationPropertiesException;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.stream.Stream;

@Service
@RestController
public class SonaraPlugin implements AudioPlayerManagerConfiguration, SearchManagerConfiguration, LyricsManagerConfiguration {

	private static final Logger log = LoggerFactory.getLogger(SonaraPlugin.class);

	private static final String CONFIG_PATH = "/v4/sonara/config";

	private volatile SourcesConfig sourcesConfig;
	private volatile LyricsSourcesConfig lyricsSourcesConfig;
	private final ProxyConfigurationService proxyConfigurationService;
	private final RuntimeConfig config;
	// The sources Lavalink knows: the list cannot grow until the next start
	private SourcesConfig startedSources;
	private DefaultMirroringAudioTrackResolver mirrorResolver;
	private AudioPlayerManager manager;
	private SonaMetaSourceManager sonaMeta;
	private SpotifySourceManager spotify;
	private AmazonMusicSourceManager amazonMusic;
	private AppleMusicSourceManager appleMusic;
	private DeezerAudioSourceManager deezer;
	private YandexMusicSourceManager yandexMusic;
	private FloweryTTSSourceManager flowerytts;
	private YoutubeSearchManager youtube;
	private VkMusicSourceManager vkMusic;
	private TidalSourceManager tidal;
	private JioSaavnAudioSourceManager jioSaavn;
	private QobuzAudioSourceManager qobuz;
	private YtdlpAudioSourceManager ytdlp;
	private AudiomackAudioSourceManager audiomack;
	private GaanaAudioSourceManager gaana;
	private SoundCloudAudioSourceManager soundcloud;
	
	private PandoraSourceManager pandora;
	private LrcLibLyricsManager lrcLib;
	private GeniusLyricsManager genius;

	public SonaraPlugin(ProxyConfigurationService proxyConfigurationService, ConfigurableEnvironment environment) {
		log.info("Loading SonaraSrc plugin...");
		this.proxyConfigurationService = proxyConfigurationService;
		this.config = new RuntimeConfig(environment);

		try {
			this.createSources(this.config.started());
		} catch (RuntimeException e) {
			this.createSources(this.config.startWithoutChanges(e));
		}
	}

	private void createSources(RuntimeConfig.Settings settings) {
		var sourcesConfig = settings.read("sources", SourcesConfig.class);
		var lyricsSourcesConfig = settings.read("lyrics-sources", LyricsSourcesConfig.class);
		this.sourcesConfig = sourcesConfig;
		this.startedSources = sourcesConfig;
		this.lyricsSourcesConfig = lyricsSourcesConfig;
		this.mirrorResolver = new DefaultMirroringAudioTrackResolver(settings.read("", SonaraConfig.class).getProviders());

		var sonaMetaConfig = settings.read("sonameta", SonaMetaConfig.class);
		this.sonaMeta = new SonaMetaSourceManager(sonaMetaConfig.getUrl(), sonaMetaConfig.getKey(), sonaMetaConfig.getSources());
		this.configureSonaMeta(sonaMetaConfig);
		this.mirrorResolver.setIsrcLookup(this.sonaMeta::isrc);
		if (sourcesConfig.isSpotify()) {
			var spotifyConfig = settings.read("spotify", SpotifyConfig.class);
			this.spotify = new SpotifySourceManager(spotifyConfig.getCountryCode(), unused -> manager, this.mirrorResolver);
			this.configureSpotify(spotifyConfig);
		}

		if (sourcesConfig.isAmazonMusic()) {
			this.amazonMusic = new AmazonMusicSourceManager(unused -> manager, this.mirrorResolver);
			this.configureAmazonMusic(settings.read("amazonmusic", AmazonMusicConfig.class));
		}

		if (sourcesConfig.isAppleMusic()) {
			var appleMusicConfig = settings.read("applemusic", AppleMusicConfig.class);
			this.appleMusic = new AppleMusicSourceManager(appleMusicConfig.getMediaAPIToken(), appleMusicConfig.getCountryCode(), unused -> manager, this.mirrorResolver);
			this.configureAppleMusic(appleMusicConfig);
		}
		if (sourcesConfig.isDeezer() || lyricsSourcesConfig.isDeezer()) {
			var deezerConfig = settings.read("deezer", DeezerConfig.class);
			this.deezer = new DeezerAudioSourceManager(deezerConfig.getMasterDecryptionKey(), deezerConfig.getArl(), deezerConfig.getFormats());
		}

		if (sourcesConfig.isYandexMusic() || lyricsSourcesConfig.isYandexMusic()) {
			var yandexMusicConfig = settings.read("yandexmusic", YandexMusicConfig.class);
			this.yandexMusic = new YandexMusicSourceManager(yandexMusicConfig.getAccessToken());
			this.configureYandexMusic(yandexMusicConfig);
			proxyConfigurationService.configure(this.yandexMusic, yandexMusicConfig.getProxy());
		}

		if (sourcesConfig.isFloweryTTS()) {
			var floweryTTSConfig = settings.read("flowerytts", FloweryTTSConfig.class);
			this.flowerytts = new FloweryTTSSourceManager(floweryTTSConfig.getVoice());
			this.configureFloweryTTS(floweryTTSConfig);
		}
		if (sourcesConfig.isYoutube() || lyricsSourcesConfig.isYoutube()) {
			var youTubeConfig = settings.read("youtube", YouTubeConfig.class);
			if (hasNewYoutubeSource()) {
				log.info("Registering Youtube Source audio source manager...");
				this.youtube = new YoutubeSearchManager(() -> manager, youTubeConfig.getCountryCode(), youTubeConfig.getLanguage());
			} else {
				throw new IllegalStateException("Youtube LavaSearch requires the new Youtube Source plugin to be enabled.");
			}
		}
		if (sourcesConfig.isVkMusic() || lyricsSourcesConfig.isVkMusic()) {
			var vkMusicConfig = settings.read("vkmusic", VkMusicConfig.class);
			this.vkMusic = new VkMusicSourceManager(vkMusicConfig.getUserToken());
			this.configureVkMusic(vkMusicConfig);
			proxyConfigurationService.configure(this.vkMusic, vkMusicConfig.getProxy());
		}
		if (sourcesConfig.isTidal()) {
			var tidalConfig = settings.read("tidal", TidalConfig.class);
			this.tidal = new TidalSourceManager(
				tidalConfig.getCountryCode(),
				unused -> this.manager,
				this.mirrorResolver,
				tidalConfig.getToken(),
				tidalConfig.getHifiApis(),
				tidalConfig.getHifiQualities()
			);
			this.configureTidal(tidalConfig);
		}
		if (sourcesConfig.isQobuz()) {
			var qobuzConfig = settings.read("qobuz", QobuzConfig.class);
			this.qobuz = new QobuzAudioSourceManager(
				unused -> this.manager,
				this.mirrorResolver,
				qobuzConfig.getUserOauthToken(),
				qobuzConfig.getAppId(),
				qobuzConfig.getAppSecret()
			);
		}
		if (sourcesConfig.isYtdlp()) {
			var ytdlpConfig = settings.read("ytdlp", YtdlpConfig.class);
			this.ytdlp = new YtdlpAudioSourceManager(ytdlpConfig.getPath(), ytdlpConfig.getSearchLimit(), ytdlpConfig.getCustomLoadArgs(), ytdlpConfig.getCustomPlaybackArgs());
		}

		if (lyricsSourcesConfig.isLrcLib()) {
			this.lrcLib = new LrcLibLyricsManager();
		}

		if (lyricsSourcesConfig.isGenius()) {
			this.genius = new GeniusLyricsManager();
		}

		if (sourcesConfig.isJiosaavn()) {
			var jioSaavnConfig = settings.read("jiosaavn", JioSaavnConfig.class);
			this.jioSaavn = new JioSaavnAudioSourceManager(jioSaavnConfig.buildConfig());

			proxyConfigurationService.configure(this.jioSaavn, jioSaavnConfig.getProxy());
		}

		if (sourcesConfig.isAudiomack()) {
			this.audiomack = new AudiomackAudioSourceManager(settings.read("audiomack", AudiomackConfig.class).buildConfig());
		}

		if (sourcesConfig.isGaana()) {
			this.gaana = new GaanaAudioSourceManager(settings.read("gaana", GaanaConfig.class).getApiUrl());
		}

		if (sourcesConfig.isSoundcloud()) {
			this.soundcloud = new SoundCloudAudioSourceManager(
				settings.read("soundcloud", SoundCloudConfig.class).buildConfig(),
				unused -> this.manager,
				this.mirrorResolver
			);
		}



		if (sourcesConfig.isPandora()) {
			this.pandora = new PandoraSourceManager(unused -> this.manager, this.mirrorResolver);
			this.configurePandora(settings.read("pandora", PandoraConfig.class));
		}

	}

	private boolean hasNewYoutubeSource() {
		try {
			Class.forName("dev.lavalink.youtube.YoutubeAudioSourceManager");
			return true;
		} catch (ClassNotFoundException ignored) {
			return false;
		}
	}

	@NotNull
	@Override
	public AudioPlayerManager configure(@NotNull AudioPlayerManager manager) {
		this.manager = manager;
		// First, so it sees the identifiers before the native sources, which take whatever it returns null for.
		// Without a url it does that for everything, and a url can be added while the node runs.
		log.info("Registering SonaMeta audio source manager...");
		manager.registerSourceManager(this.sonaMeta);
		registerAudioSource(manager, "Spotify", this.spotify, SourcesConfig::isSpotify);
		registerAudioSource(manager, "Amazon Music", this.amazonMusic, SourcesConfig::isAmazonMusic);
		registerAudioSource(manager, "Apple Music", this.appleMusic, SourcesConfig::isAppleMusic);
		registerAudioSource(manager, "Deezer", this.deezer, SourcesConfig::isDeezer);
		registerAudioSource(manager, "Yandex Music", this.yandexMusic, SourcesConfig::isYandexMusic);
		registerAudioSource(manager, "Flowery TTS", this.flowerytts, SourcesConfig::isFloweryTTS);
		registerAudioSource(manager, "VK Music", this.vkMusic, SourcesConfig::isVkMusic);
		registerAudioSource(manager, "Tidal", this.tidal, SourcesConfig::isTidal);
		registerAudioSource(manager, "Qobuz", this.qobuz, SourcesConfig::isQobuz);
		registerAudioSource(manager, "YTDLP", this.ytdlp, SourcesConfig::isYtdlp);
		registerAudioSource(manager, "JioSaavn", this.jioSaavn, SourcesConfig::isJiosaavn);
		registerAudioSource(manager, "Audiomack", this.audiomack, SourcesConfig::isAudiomack);
		registerAudioSource(manager, "Gaana", this.gaana, SourcesConfig::isGaana);
		registerAudioSource(manager, "SoundCloud", this.soundcloud, SourcesConfig::isSoundcloud);
		
		registerAudioSource(manager, "Pandora", this.pandora, SourcesConfig::isPandora);
		return manager;
	}

	@Override
	@NotNull
	public SearchManager configure(@NotNull SearchManager manager) {
		registerSearchSource(manager, "Spotify", this.spotify, SourcesConfig::isSpotify);
		registerSearchSource(manager, "Amazon Music", this.amazonMusic, SourcesConfig::isAmazonMusic);
		registerSearchSource(manager, "Apple Music", this.appleMusic, SourcesConfig::isAppleMusic);
		registerSearchSource(manager, "Deezer", this.deezer, SourcesConfig::isDeezer);
		registerSearchSource(manager, "Youtube", this.youtube, SourcesConfig::isYoutube);
		registerSearchSource(manager, "Yandex Music", this.yandexMusic, SourcesConfig::isYandexMusic);
		registerSearchSource(manager, "VK Music", this.vkMusic, SourcesConfig::isVkMusic);
		registerSearchSource(manager, "JioSaavn", this.jioSaavn, SourcesConfig::isJiosaavn);
		registerSearchSource(manager, "Audiomack", this.audiomack, SourcesConfig::isAudiomack);
		registerSearchSource(manager, "SoundCloud", this.soundcloud, SourcesConfig::isSoundcloud);
		
		registerSearchSource(manager, "Pandora", this.pandora, SourcesConfig::isPandora);
		return manager;
	}

	@NotNull
	@Override
	public LyricsManager configure(@NotNull LyricsManager manager) {
		registerLyricsSource(manager, "Deezer", this.deezer, LyricsSourcesConfig::isDeezer);
		registerLyricsSource(manager, "YouTube", this.youtube, LyricsSourcesConfig::isYoutube);
		registerLyricsSource(manager, "Yandex Music", this.yandexMusic, LyricsSourcesConfig::isYandexMusic);
		registerLyricsSource(manager, "VK Music", this.vkMusic, LyricsSourcesConfig::isVkMusic);
		registerLyricsSource(manager, "LRCLIB", this.lrcLib, LyricsSourcesConfig::isLrcLib);
		registerLyricsSource(manager, "Genius", this.genius, LyricsSourcesConfig::isGenius);
		registerLyricsSource(manager, "Spotify", this.spotify, LyricsSourcesConfig::isSpotify);
		return manager;
	}

	@GetMapping(value = CONFIG_PATH, produces = MediaType.APPLICATION_JSON_VALUE)
	public synchronized String getConfig() {
		return this.config.describe();
	}

	// Takes the settings of application.yml, under the same names
	@PatchMapping(value = CONFIG_PATH, produces = MediaType.APPLICATION_JSON_VALUE)
	public synchronized String updateConfig(@RequestBody String body) {
		this.apply(this.config.merge(body));
		return this.config.describe();
	}

	// Back to application.yml
	@DeleteMapping(value = CONFIG_PATH, produces = MediaType.APPLICATION_JSON_VALUE)
	public synchronized String resetConfig() {
		this.apply(Map.of());
		return this.config.describe();
	}

	private void apply(Map<String, Object> updated) {
		var previous = this.config.changed();
		var names = Stream.concat(previous.keySet().stream(), updated.keySet().stream())
			.distinct()
			.filter(name -> !Objects.equals(previous.get(name), updated.get(name)))
			.toList();
		var sections = names.stream().map(RuntimeConfig::section).distinct().toList();

		// Everything is read before anything changes, so a wrong name or value changes nothing
		var changes = this.changes(sections, updated);
		try {
			changes.forEach(Runnable::run);
		} catch (RuntimeException e) {
			this.changes(sections, previous).forEach(Runnable::run);
			throw RuntimeConfig.refused("Nothing was changed: " + e.getMessage());
		}

		this.config.keep(updated);
		log.info("SonaraSrc runtime config changed: {}", names);
	}

	private List<Runnable> changes(List<String> sections, Map<String, Object> changed) {
		var settings = this.config.with(changed);
		try {
			return sections.stream().map(section -> this.change(section, settings)).toList();
		} catch (BindException e) {
			if (e.getCause() instanceof UnboundConfigurationPropertiesException unbound) {
				throw RuntimeConfig.refused("Unknown settings: " + unbound.getUnboundProperties().stream().map(property -> property.getName().toString()).toList());
			}
			throw RuntimeConfig.refused("Wrong value for " + e.getName());
		}
	}

	private Runnable change(String section, RuntimeConfig.Settings settings) {
		return switch (section) {
			case "providers" -> change(section, String[].class, this.mirrorResolver, this.mirrorResolver::setProviders, settings);
			case "sonameta" -> change(section, SonaMetaConfig.class, this.sonaMeta, this::configureSonaMeta, settings);
			case "spotify" -> change(section, SpotifyConfig.class, this.spotify, this::configureSpotify, settings);
			case "amazonmusic" -> change(section, AmazonMusicConfig.class, this.amazonMusic, this::configureAmazonMusic, settings);
			case "applemusic" -> change(section, AppleMusicConfig.class, this.appleMusic, this::configureAppleMusic, settings);
			case "deezer" -> change(section, DeezerConfig.class, this.deezer, this::configureDeezer, settings);
			case "yandexmusic" -> change(section, YandexMusicConfig.class, this.yandexMusic, this::configureYandexMusic, settings);
			case "yandexmusic.proxy" -> change(section, HttpProxyConfig.class, this.yandexMusic, proxy -> this.proxyConfigurationService.configure(this.yandexMusic, proxy), settings);
			case "flowerytts" -> change(section, FloweryTTSConfig.class, this.flowerytts, this::configureFloweryTTS, settings);
			case "youtube" -> change(section, YouTubeConfig.class, this.youtube, this::configureYouTube, settings);
			case "vkmusic" -> change(section, VkMusicConfig.class, this.vkMusic, this::configureVkMusic, settings);
			case "vkmusic.proxy" -> change(section, HttpProxyConfig.class, this.vkMusic, proxy -> this.proxyConfigurationService.configure(this.vkMusic, proxy), settings);
			case "tidal" -> change(section, TidalConfig.class, this.tidal, this::configureTidal, settings);
			case "qobuz" -> change(section, QobuzConfig.class, this.qobuz, this::configureQobuz, settings);
			case "ytdlp" -> change(section, YtdlpConfig.class, this.ytdlp, this::configureYtdlp, settings);
			case "jiosaavn" -> change(section, JioSaavnConfig.class, this.jioSaavn, config -> this.jioSaavn.setConfig(config.buildConfig()), settings);
			case "jiosaavn.proxy" -> change(section, HttpProxyConfig.class, this.jioSaavn, proxy -> this.proxyConfigurationService.configure(this.jioSaavn, proxy), settings);
			case "audiomack" -> change(section, AudiomackConfig.class, this.audiomack, config -> this.audiomack.setConfig(config.buildConfig()), settings);
			case "gaana" -> change(section, GaanaConfig.class, this.gaana, config -> this.gaana.setApiBase(config.getApiUrl()), settings);
			case "soundcloud" -> change(section, SoundCloudConfig.class, this.soundcloud, config -> this.soundcloud.setConfig(config.buildConfig()), settings);
			case "pandora" -> change(section, PandoraConfig.class, this.pandora, this::configurePandora, settings);
			case "sources" -> {
				var config = settings.check(section, SourcesConfig.class);
				var sonaMetaConfig = settings.read("sonameta", SonaMetaConfig.class);
				yield () -> {
					this.sourcesConfig = config;
					this.configureSonaMeta(sonaMetaConfig);
				};
			}
			case "lyricssources" -> {
				var config = settings.check(section, LyricsSourcesConfig.class);
				yield () -> this.lyricsSourcesConfig = config;
			}
			default -> throw RuntimeConfig.refused("Unknown setting: " + section);
		};
	}

	private static <T> Runnable change(String section, Class<T> type, @Nullable Object source, Consumer<T> configure, RuntimeConfig.Settings settings) {
		var config = settings.check(section, type);
		if (source == null) {
			return () -> log.info("{} is off, its settings are kept for the next start of the node.", section);
		}
		return () -> configure.accept(config);
	}

	private void configureSonaMeta(SonaMetaConfig config) {
		this.sonaMeta.setUrl(config.getUrl());
		this.sonaMeta.setKey(config.getKey());
		this.sonaMeta.setSources(config.getSources().stream().filter(this::isLoadedByThisNode).toList());
	}

	// SonaMeta answers before the native sources, so it must leave out the ones that are off
	private boolean isLoadedByThisNode(String source) {
		return switch (source.toLowerCase(Locale.ROOT)) {
			case "spotify" -> this.sourcesConfig.isSpotify() && this.startedSources.isSpotify();
			case "deezer" -> this.sourcesConfig.isDeezer() && this.startedSources.isDeezer();
			case "applemusic" -> this.sourcesConfig.isAppleMusic() && this.startedSources.isAppleMusic();
			default -> false;
		};
	}

	private void configureSpotify(SpotifyConfig config) {
		this.spotify.setCountryCode(config.getCountryCode());
		this.spotify.setClientCredentials(config.getClientId(), config.getClientSecret());
		this.spotify.setAnonymousTokenUrl(config.getAnonymousTokenUrl());
		this.spotify.setResolvePlaylistUrl(config.getResolvePlaylistUrl());
		this.spotify.setResolveArtistsInSearch(config.isResolveArtistsInSearch());
		this.spotify.setLocalFiles(config.isLocalFiles());
		if (config.getPlaylistLoadLimit() > 0) {
			this.spotify.setPlaylistPageLimit(config.getPlaylistLoadLimit());
		}
		if (config.getAlbumLoadLimit() > 0) {
			this.spotify.setAlbumPageLimit(config.getAlbumLoadLimit());
		}
	}

	private void configureAmazonMusic(AmazonMusicConfig config) {
		this.amazonMusic.setSearchLimit(Math.max(0, Math.min(10, config.getSearchLimit())));
		this.amazonMusic.setApiUrl(config.getApiUrl());
		if (config.getApiUrl() == null || config.getApiUrl().isBlank()) {
			log.warn("Amazon Music is enabled but plugins.sonara.amazonmusic.apiUrl is not set, so it cannot load anything.");
		}
	}

	private void configureAppleMusic(AppleMusicConfig config) {
		this.appleMusic.setCountryCode(config.getCountryCode());
		if (config.getMediaAPIToken() != null && !config.getMediaAPIToken().isEmpty()) {
			this.appleMusic.setMediaAPIToken(config.getMediaAPIToken());
		}
		if (config.getPlaylistLoadLimit() > 0) {
			this.appleMusic.setPlaylistPageLimit(config.getPlaylistLoadLimit());
		}
		if (config.getAlbumLoadLimit() > 0) {
			this.appleMusic.setAlbumPageLimit(config.getAlbumLoadLimit());
		}
	}

	private void configureDeezer(DeezerConfig config) {
		this.deezer.setMasterDecryptionKey(config.getMasterDecryptionKey());
		this.deezer.setArl(config.getArl());
		if (config.getFormats() != null) {
			this.deezer.setFormats(config.getFormats());
		}
	}

	private void configureYandexMusic(YandexMusicConfig config) {
		this.yandexMusic.setAccessToken(config.getAccessToken());
		if (config.getPlaylistLoadLimit() > 0) {
			this.yandexMusic.setPlaylistLoadLimit(config.getPlaylistLoadLimit());
		}
		if (config.getAlbumLoadLimit() > 0) {
			this.yandexMusic.setAlbumLoadLimit(config.getAlbumLoadLimit());
		}
		if (config.getArtistLoadLimit() > 0) {
			this.yandexMusic.setArtistLoadLimit(config.getArtistLoadLimit());
		}
	}

	private void configureFloweryTTS(FloweryTTSConfig config) {
		this.flowerytts.setVoice(config.getVoice());
		this.flowerytts.setTranslate(config.getTranslate());
		this.flowerytts.setSilence(config.getSilence());
		if (config.getSpeed() > 0) {
			this.flowerytts.setSpeed(config.getSpeed());
		}
		if (config.getAudioFormat() != null) {
			this.flowerytts.setAudioFormat(config.getAudioFormat());
		}
	}

	private void configureYouTube(YouTubeConfig config) {
		this.youtube.setRegion(config.getCountryCode());
		this.youtube.setLanguage(config.getLanguage());
	}

	private void configureVkMusic(VkMusicConfig config) {
		this.vkMusic.setUserToken(config.getUserToken());
		if (config.getPlaylistLoadLimit() > 0) {
			this.vkMusic.setPlaylistLoadLimit(config.getPlaylistLoadLimit());
		}
		if (config.getArtistLoadLimit() > 0) {
			this.vkMusic.setArtistLoadLimit(config.getArtistLoadLimit());
		}
		if (config.getRecommendationLoadLimit() > 0) {
			this.vkMusic.setRecommendationsLoadLimit(config.getRecommendationLoadLimit());
		}
	}

	private void configureTidal(TidalConfig config) {
		this.tidal.setCountryCode(config.getCountryCode());
		this.tidal.setToken(config.getToken());
		this.tidal.setHifiApis(config.getHifiApis());
		this.tidal.setHifiQualities(config.getHifiQualities());
		if (config.getSearchLimit() > 0) {
			this.tidal.setSearchLimit(config.getSearchLimit());
		}
	}

	// Without an app id and secret, the ones read from the Qobuz web player at startup stay
	private void configureQobuz(QobuzConfig config) {
		this.qobuz.setUserOauthToken(config.getUserOauthToken());
		if (config.getAppId() != null && !config.getAppId().isEmpty() && config.getAppSecret() != null && !config.getAppSecret().isEmpty()) {
			this.qobuz.setAppId(config.getAppId());
			this.qobuz.setAppSecret(config.getAppSecret());
		}
	}

	private void configureYtdlp(YtdlpConfig config) {
		this.ytdlp.setPath(config.getPath());
		if (config.getSearchLimit() > 0) {
			this.ytdlp.setSearchLimit(config.getSearchLimit());
		}
		if (config.getCustomLoadArgs() != null && config.getCustomLoadArgs().length > 0) {
			this.ytdlp.setCustomLoadArgs(config.getCustomLoadArgs());
		}
		if (config.getCustomPlaybackArgs() != null && config.getCustomPlaybackArgs().length > 0) {
			this.ytdlp.setCustomPlaybackArgs(config.getCustomPlaybackArgs());
		}
	}

	private void configurePandora(PandoraConfig config) {
		this.pandora.setCsrfToken(config.getCsrfToken());
		this.pandora.setAuthToken(config.getAuthToken());
		this.pandora.setRemoteTokenUrl(config.getRemoteTokenUrl());
	}

	private <S extends AudioSourceManager & HttpConfigurable> void registerAudioSource(AudioPlayerManager manager, String name, S source, Predicate<SourcesConfig> enabled) {
		if (!enabled.test(this.sourcesConfig)) {
			log.debug("Skipping {} audio source manager registration because the source is disabled.", name);
			return;
		}
		if (source == null) {
			log.warn("{} audio source manager was enabled but not initialized.", name);
			return;
		}
		log.info("Registering {} audio source manager...", name);
		manager.registerSourceManager(new Switchable.Audio<>(source, () -> enabled.test(this.sourcesConfig)));
	}

	private void registerSearchSource(SearchManager manager, String name, AudioSearchManager source, Predicate<SourcesConfig> enabled) {
		if (!enabled.test(this.sourcesConfig)) {
			log.debug("Skipping {} search manager registration because the source is disabled.", name);
			return;
		}
		if (source == null) {
			log.warn("{} search manager was enabled but not initialized.", name);
			return;
		}
		log.info("Registering {} search manager...", name);
		manager.registerSearchManager(new Switchable.Search(source, () -> enabled.test(this.sourcesConfig)));
	}

	private void registerLyricsSource(LyricsManager manager, String name, AudioLyricsManager source, Predicate<LyricsSourcesConfig> enabled) {
		if (!enabled.test(this.lyricsSourcesConfig)) {
			log.debug("Skipping {} lyrics manager registration because the source is disabled.", name);
			return;
		}
		if (source == null) {
			log.warn("{} lyrics manager was enabled but not initialized.", name);
			return;
		}
		log.info("Registering {} lyrics manager...", name);
		manager.registerLyricsManager(new Switchable.Lyrics(source, () -> enabled.test(this.lyricsSourcesConfig)));
	}
}
