package com.github.sonarahq.sonara.plugin;

import com.github.sonarahq.sonara.mirror.MirrorResolutionContext;
import com.github.sonarahq.sonara.mirror.MirroringAudioSourceManager;
import com.github.sonarahq.sonara.mirror.MirroringAudioTrack;
import com.github.sonarahq.sonara.plugin.config.*;
import com.github.sonarahq.sonara.plugin.service.ProxyConfigurationService;
import com.github.topi314.lavalyrics.LyricsManager;
import com.sedmelluq.discord.lavaplayer.player.AudioPlayerManager;
import com.sedmelluq.discord.lavaplayer.player.DefaultAudioPlayerManager;
import com.sedmelluq.discord.lavaplayer.source.AudioSourceManager;
import com.sedmelluq.discord.lavaplayer.tools.io.SeekableInputStream;
import com.sedmelluq.discord.lavaplayer.track.AudioReference;
import com.sedmelluq.discord.lavaplayer.track.AudioTrack;
import com.sedmelluq.discord.lavaplayer.track.AudioTrackInfo;
import com.sedmelluq.discord.lavaplayer.track.InternalAudioTrack;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.http.HttpMethod;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class SonaraPluginRuntimeConfigTest {

	private static final String CONFIG_PASSWORD = "mot de passe privé";

	private final List<String> requests = new ArrayList<>();
	private final List<String> receivedKeys = new ArrayList<>();
	private final AudioPlayerManager manager = mock(AudioPlayerManager.class);
	private final LyricsManager lyrics = new LyricsManager();
	private HttpServer server;
	private String url;
	private SonaraPlugin plugin;

	@BeforeEach
	void start() throws IOException {
		// Stands for SonaMeta and Sonara-API
		this.server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		this.server.createContext("/", exchange -> {
			this.requests.add(exchange.getRequestURI().getPath());
			if (exchange.getRequestURI().getPath().endsWith("/v4/loadtracks")) {
				this.receivedKeys.add(exchange.getRequestHeaders().getFirst("Authorization"));
			}
			exchange.sendResponseHeaders(404, -1);
			exchange.close();
		});
		this.server.start();
		this.url = "http://127.0.0.1:" + this.server.getAddress().getPort();

		var environment = new MockEnvironment()
			.withProperty("plugins.sonara.configPassword", CONFIG_PASSWORD)
			.withProperty("plugins.sonara.sonameta.url", this.url)
			.withProperty("plugins.sonara.sonameta.key", "old-key")
			.withProperty("plugins.sonara.sources.spotify", "true")
			.withProperty("plugins.sonara.lyrics-sources.spotify", "true")
			.withProperty("plugins.sonara.spotify.anonymous-token-url", this.url + "/token")
			.withProperty("plugins.sonara.spotify.resolve-playlist-url", this.url)
			.withProperty("plugins.sonara.sources.yandex-music", "true")
			.withProperty("plugins.sonara.yandexmusic.access-token", "yandex-secret");
		ConfigurationPropertySources.attach(environment);
		var binder = Binder.get(environment);

		this.plugin = new SonaraPlugin(
			new SonaraConfig(),
			binder.bindOrCreate("plugins.sonara.sources", SourcesConfig.class),
			binder.bindOrCreate("plugins.sonara.lyrics-sources", LyricsSourcesConfig.class),
			binder.bindOrCreate("plugins.sonara.spotify", SpotifyConfig.class),
			new AmazonMusicConfig(),
			new AppleMusicConfig(),
			new DeezerConfig(),
			binder.bindOrCreate("plugins.sonara.yandexmusic", YandexMusicConfig.class),
			new FloweryTTSConfig(),
			new YouTubeConfig(),
			new VkMusicConfig(),
			new TidalConfig(),
			new QobuzConfig(),
			new YtdlpConfig(),
			new JioSaavnConfig(),
			new AudiomackConfig(),
			new GaanaConfig(),
			new SoundCloudConfig(),
			new PandoraConfig(),
			binder.bindOrCreate("plugins.sonara.sonameta", SonaMetaConfig.class),
			new ProxyConfigurationService(),
			environment
		);
		this.plugin.configure(this.manager);
		this.plugin.configure(this.lyrics);
	}

	@AfterEach
	void stop() {
		this.server.stop(0);
	}

	@Test
	void theConfigHasItsOwnPassword() throws Exception {
		var mvc = MockMvcBuilders.standaloneSetup(this.plugin).build();
		var sent = new String(CONFIG_PASSWORD.getBytes(StandardCharsets.UTF_8), StandardCharsets.ISO_8859_1);

		for (var method : List.of(HttpMethod.GET, HttpMethod.PATCH, HttpMethod.DELETE)) {
			mvc.perform(request(method, "/v4/sonara/config").content("{}")).andExpect(status().isUnauthorized());
			mvc.perform(request(method, "/v4/sonara/config").content("{}").header("Sonara-Config-Password", "wrong")).andExpect(status().isUnauthorized());
			mvc.perform(request(method, "/v4/sonara/config").content("{}").header("Sonara-Config-Password", sent)).andExpect(status().isOk());
		}
	}

	@Test
	void withoutAConfigPasswordTheConfigIsClosed() {
		for (var environment : List.of(new MockEnvironment(), new MockEnvironment().withProperty("plugins.sonara.configPassword", " "))) {
			ConfigurationPropertySources.attach(environment);
			var config = new RuntimeConfig(environment);

			for (var given : Arrays.asList(null, "", " ")) {
				assertEquals(403, assertThrows(ResponseStatusException.class, () -> config.checkPassword(given)).getStatusCode().value());
			}
		}
	}

	@Test
	void aPatchedKeyIsSentAndTheOtherSettingsStay() {
		this.plugin.updateConfig("{\"sonameta\":{\"key\":\"new-key\",\"url\":null}}");
		assertEquals("new-key", this.keySentToSonaMeta());

		this.plugin.updateConfig("{\"sonameta\":{\"sources\":[\"spotify\"]}}");
		assertEquals("new-key", this.keySentToSonaMeta());
	}

	@Test
	void namesOfTheOldEndpointStillWork() {
		this.plugin.updateConfig("{\"yandexMusic\":{\"accessToken\":\"new-token\"},\"appleMusic\":{\"mediaAPIToken\":\"source is off\"}}");
	}

	@Test
	void aRefusedPatchChangesNothing() {
		var refused = List.of(
			"not json",
			"null",
			"{\"sources\":true}",
			"{\"configPassword\":\"mine\"}",
			"{\"sonameta\":{\"key\":\"new-key\",\"kye\":\"typo\"}}",
			"{\"sonameta\":{\"key\":\"new-key\"},\"sonarmeta\":{\"key\":\"typo\"}}",
			"{\"sonameta\":{\"key\":\"new-key\"},\"yandexmusic\":{\"playlistLoadLimit\":\"many\"}}",
			"{\"sonameta\":{\"key\":\"new-key\"},\"yandexmusic\":{\"accessToken\":\"\"},\"providers\":[\"dzsearch:%QUERY%\"]}",
			"{\"sonameta\":{\"key\":\"new-key\"},\"sources\":{\"deezer\":true}}",
			"{\"sonameta\":{\"key\":\"new-key\"},\"sources\":{\"deezer\":\"maybe\"}}",
			"{\"sonameta\":{\"key\":\"new-key\",\"u_rl\":\"http://127.0.0.1:1\"}}",
			"{\"sonameta\":{\"key\":\"${plugins.sonara.yandexmusic.access-token}\"}}",
			"{\"sonameta\":{\"key\":\"new-key\"},\"tidal\":{\"searchLimit\":\"many\"}}",
			"{\"sonameta\":{\"key\":\"new-key\"},\"ytdlp\":{\"path\":\"calc\"}}",
			"{\"sonameta\":{\"key\":\"new-key\"},\"ytdlp.custom-load-args\":[\"--exec\",\"calc\"]}",
			"{\"sonameta\":{\"key\":\"new-key\"},\"soundcloud\":{\"ffmpegPath\":\"calc\"}}"
		);

		for (var body : refused) {
			var error = assertThrows(ResponseStatusException.class, () -> this.plugin.updateConfig(body), body);
			assertEquals(400, error.getStatusCode().value(), body);
			assertEquals("old-key", this.keySentToSonaMeta(), body);
		}
	}

	@Test
	void aNewAddressDoesNotReceiveTheOldKey() {
		this.plugin.updateConfig("{\"sonameta\":{\"url\":\"" + this.url + "\"}}");
		assertEquals("old-key", this.keySentToSonaMeta());

		this.plugin.updateConfig("{\"sonameta\":{\"url\":\"" + this.url + "/other\"}}");
		assertNull(this.keySentToSonaMeta());
		assertTrue(this.requests.contains("/other/v4/loadtracks"));

		this.plugin.updateConfig("{\"sonameta\":{\"url\":\"" + this.url + "\",\"key\":\"new-key\"}}");
		assertEquals("new-key", this.keySentToSonaMeta());

		this.plugin.resetConfig();
		assertEquals("old-key", this.keySentToSonaMeta());
	}

	@Test
	void aResetGoesBackToApplicationYml() {
		var before = this.plugin.getConfig();
		assertTrue(before.contains("\"changed\":[]"));

		this.plugin.updateConfig("{\"providers\":[\"dzsearch:%QUERY%\"],\"sources\":{\"spotify\":false},\"spotify\":{\"albumLoadLimit\":3}}");
		assertTrue(this.plugin.getConfig().contains("\"changed\":[\"providers\",\"sources.spotify\",\"spotify.albumLoadLimit\"]"));

		assertEquals(before, this.plugin.resetConfig());
		assertTrue(this.requestsFor("spsearch:test").contains("/token"));
	}

	@Test
	void theSecretsAreNeverDescribed() {
		this.plugin.updateConfig("{\"sonameta\":{\"key\":\"new-key\"},\"yandexmusic\":{\"proxy\":{\"url\":\"http://127.0.0.1:1\",\"username\":\"me\",\"password\":\"proxy-secret\"}},\"spotify\":{\"anonymousTokenUrl\":\"http://localhost/path-secret\",\"resolvePlaylistUrl\":\"me:login-secret@localhost\"},\"gaana\":{\"apiUrl\":\"http://localhost/?key=query-secret\"}}");
		var described = this.plugin.getConfig();

		for (var secret : List.of("old-key", "new-key", "yandex-secret", "proxy-secret", "path-secret", "login-secret", "query-secret", CONFIG_PASSWORD)) {
			assertFalse(described.contains(secret), secret);
		}
		for (var expected : List.of("\"sonameta.key\":true", "\"yandexmusic.accessToken\":true", "\"yandexmusic.proxy.password\":true", "\"spotify.anonymousTokenUrl\":true", "\"deezer.arl\":false", "\"sonameta.url\":\"" + this.url + "\"", "\"sources.spotify\":true")) {
			assertTrue(described.contains(expected), expected + " in " + described);
		}
	}

	@Test
	void aSourceTurnedOffLoadsNothingUntilItIsTurnedOnAgain() {
		assertTrue(this.requestsFor("spsearch:test").containsAll(List.of("/v4/loadtracks", "/token")));

		this.plugin.updateConfig("{\"sources\":{\"spotify\":false}}");
		assertEquals(List.of(), this.requestsFor("spsearch:test"));

		this.plugin.updateConfig("{\"sonameta\":{\"key\":\"new-key\"}}");
		assertEquals(List.of(), this.requestsFor("spsearch:test"));

		this.plugin.updateConfig("{\"sources\":{\"spotify\":true}}");
		assertTrue(this.requestsFor("spsearch:test").containsAll(List.of("/v4/loadtracks", "/token")));
	}

	@Test
	void lyricsTurnOffOnTheirOwn() {
		assertEquals(List.of("/token"), this.lyricsRequests());

		this.plugin.updateConfig("{\"lyrics-sources\":{\"spotify\":false}}");
		assertEquals(List.of(), this.lyricsRequests());
		assertTrue(this.requestsFor("spsearch:test").contains("/token"));

		this.plugin.updateConfig("{\"lyrics-sources\":{\"spotify\":true}}");
		assertEquals(List.of("/token"), this.lyricsRequests());
	}

	@Test
	void mirroringNeverSearchesThroughSonaMeta() {
		var player = new DefaultAudioPlayerManager();
		this.plugin.configure(player);
		var source = mock(MirroringAudioSourceManager.class);
		when(source.getAudioPlayerManager()).thenReturn(player);
		var track = new MirroringAudioTrack(new AudioTrackInfo("title", "author", 1, "1", false, null, null, "GBARL9300135"), null, null, null, null, null, false, source) {
			@Override
			protected InternalAudioTrack createAudioTrack(AudioTrackInfo trackInfo, SeekableInputStream inputStream) {
				return null;
			}
		};

		this.requests.clear();
		track.loadItem("spsearch:test");
		assertTrue(this.requests.contains("/token"));
		assertFalse(this.requests.contains("/v4/loadtracks"));
		player.shutdown();
	}

	@Test
	void onlyATrackWithoutAnIsrcAsksSonaMetaForIt() {
		assertEquals(List.of("/v1/tracks/spotify/1"), this.isrcRequests("spotify", null));
		assertEquals(List.of("/v1/tracks/applemusic/1"), this.isrcRequests("applemusic", null));
		assertEquals(List.of(), this.isrcRequests("applemusic", "GBARL9300135"));
		assertEquals(List.of(), this.isrcRequests("tidal", null));
	}

	private List<String> isrcRequests(String sourceName, String isrc) {
		this.requests.clear();
		var sources = ArgumentCaptor.forClass(AudioSourceManager.class);
		verify(this.manager, atLeastOnce()).registerSourceManager(sources.capture());
		var source = mock(MirroringAudioSourceManager.class);
		when(source.getSourceName()).thenReturn(sourceName);
		var track = mock(MirroringAudioTrack.class);
		when(track.getSourceManager()).thenReturn(source);
		when(track.getIdentifier()).thenReturn("1");
		when(track.getInfo()).thenReturn(new AudioTrackInfo("title", "author", 1, "1", false, null, null, isrc));
		when(track.loadItem(anyString())).thenReturn(AudioReference.NO_TRACK);

		for (var registered : sources.getAllValues()) {
			if (registered instanceof Switchable.Audio<?> audio && audio.source() instanceof MirroringAudioSourceManager mirroring) {
				mirroring.getResolver().apply(track, new MirrorResolutionContext(sourceName, "1"));
			}
		}
		return List.copyOf(this.requests);
	}

	private List<String> requestsFor(String identifier) {
		this.requests.clear();
		var sources = ArgumentCaptor.forClass(AudioSourceManager.class);
		verify(this.manager, atLeastOnce()).registerSourceManager(sources.capture());
		for (var source : sources.getAllValues()) {
			try {
				source.loadItem(this.manager, new AudioReference(identifier, null));
			} catch (RuntimeException ignored) {
				// The server above answers 404 to everything
			}
		}
		return List.copyOf(this.requests);
	}

	private List<String> lyricsRequests() {
		this.requests.clear();
		var source = mock(AudioSourceManager.class);
		when(source.getSourceName()).thenReturn("deezer");
		var track = mock(AudioTrack.class);
		when(track.getSourceManager()).thenReturn(source);
		when(track.getInfo()).thenReturn(new AudioTrackInfo("title", "author", 1, "1", false, null, null, "GBARL9300135"));
		try {
			this.lyrics.loadLyrics(track);
		} catch (RuntimeException ignored) {
			// The server above answers 404 to everything
		}
		return List.copyOf(this.requests);
	}

	private String keySentToSonaMeta() {
		this.requestsFor("spsearch:test");
		return this.receivedKeys.get(this.receivedKeys.size() - 1);
	}
}
