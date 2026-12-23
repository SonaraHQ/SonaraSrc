package com.github.sonarahq.sonara.sonameta;

import com.github.sonarahq.sonara.ExtendedAudioPlaylist;
import com.github.sonarahq.sonara.SonaraTools;
import com.github.sonarahq.sonara.mirror.MirroringAudioTrack;
import com.sedmelluq.discord.lavaplayer.player.AudioPlayerManager;
import com.sedmelluq.discord.lavaplayer.source.AudioSourceManager;
import com.sedmelluq.discord.lavaplayer.tools.io.HttpClientTools;
import com.sedmelluq.discord.lavaplayer.tools.io.HttpConfigurable;
import com.sedmelluq.discord.lavaplayer.tools.io.HttpInterfaceManager;
import com.sedmelluq.discord.lavaplayer.tools.io.MessageInput;
import com.sedmelluq.discord.lavaplayer.tools.JsonBrowser;
import com.sedmelluq.discord.lavaplayer.track.AudioItem;
import com.sedmelluq.discord.lavaplayer.track.AudioReference;
import com.sedmelluq.discord.lavaplayer.track.AudioTrack;
import com.sedmelluq.discord.lavaplayer.track.AudioTrackInfo;
import com.sedmelluq.discord.lavaplayer.track.BasicAudioPlaylist;
import org.apache.http.client.config.RequestConfig;
import org.apache.http.client.methods.HttpGet;
import org.apache.http.impl.client.HttpClientBuilder;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayInputStream;
import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Loads tracks, playlists, searches and recommendations from a SonaMeta server before the native sources.
 * SonaMeta answers Lavalink load results whose tracks are encoded like this plugin encodes them, so each one is
 * decoded into a track of its own source (Spotify, Deezer, Apple Music) and played by that source. Anything SonaMeta
 * cannot load, or a failure, returns null and the native source handles the identifier as before.
 */
public class SonaMetaSourceManager implements AudioSourceManager, HttpConfigurable {

	private static final Logger log = LoggerFactory.getLogger(SonaMetaSourceManager.class);

	private static final Map<String, List<String>> PREFIXES = Map.of(
		"spotify", List.of("https://open.spotify.com/", "spotify:", "spsearch:", "sprec:mix:track:"),
		"deezer", List.of("https://deezer.com/", "https://www.deezer.com/", "dzsearch:", "dzisrc:", "dzrec:"),
		"applemusic", List.of("https://music.apple.com/", "amsearch:")
	);

	private final HttpInterfaceManager httpInterfaceManager = HttpClientTools.createDefaultThreadLocalManager();
	@Nullable
	private volatile Server server;
	private volatile List<String> prefixes;

	public SonaMetaSourceManager(@Nullable String url, @Nullable String key, List<String> sources) {
		this.setServer(url, key);
		this.setSources(sources);
	}

	// Without a url, the native sources take everything
	public void setServer(@Nullable String url, @Nullable String key) {
		if (url == null || url.isBlank()) {
			this.server = null;
			return;
		}
		this.server = new Server(url.endsWith("/") ? url.substring(0, url.length() - 1) : url, key == null || key.isBlank() ? null : key);
	}

	public void setSources(List<String> sources) {
		this.prefixes = sources.stream().flatMap(source -> PREFIXES.getOrDefault(source.toLowerCase(), List.of()).stream()).toList();
	}

	@Override
	public String getSourceName() {
		return "sonameta";
	}

	@Override
	public AudioItem loadItem(AudioPlayerManager manager, AudioReference reference) {
		var identifier = reference.identifier;
		var server = this.server;
		if (reference instanceof MirroringAudioTrack.MirrorReference || server == null || this.prefixes.stream().noneMatch(prefix -> identifier.regionMatches(true, 0, prefix, 0, prefix.length()))) {
			return null;
		}

		try {
			var request = new HttpGet(server.url + "/v4/loadtracks?identifier=" + URLEncoder.encode(identifier, StandardCharsets.UTF_8));
			if (server.key != null) {
				request.setHeader("Authorization", server.key);
			}
			var json = SonaraTools.fetchResponseAsJson(this.httpInterfaceManager.getInterface(), request);
			if (json == null) {
				return null;
			}

			var data = json.get("data");
			switch (json.get("loadType").safeText()) {
				case "track":
					return decode(manager, data);
				case "search": {
					var tracks = decodeAll(manager, data.values());
					return tracks.isEmpty() ? null : new BasicAudioPlaylist("Search results for: " + identifier.substring(identifier.indexOf(':') + 1), tracks, null, true);
				}
				case "playlist": {
					var tracks = decodeAll(manager, data.get("tracks").values());
					if (tracks.isEmpty()) {
						return null;
					}
					var pluginInfo = data.get("pluginInfo");
					var type = identifier.startsWith("sprec:") || identifier.startsWith("dzrec:")
						? ExtendedAudioPlaylist.Type.RECOMMENDATIONS
						: "album".equals(pluginInfo.get("type").text()) ? ExtendedAudioPlaylist.Type.ALBUM : ExtendedAudioPlaylist.Type.PLAYLIST;
					return new ExtendedAudioPlaylist(data.get("info").get("name").safeText(), tracks, type, pluginInfo.get("url").text(),
						pluginInfo.get("artworkUrl").text(), pluginInfo.get("author").text(), tracks.size());
				}
				default:
					return null;
			}
		} catch (Exception e) {
			log.warn("SonaMeta could not load {}, the native source takes it: {}", identifier, e.getMessage());
			return null;
		}
	}

	@Nullable
	public String isrc(String source, String id) {
		var server = this.server;
		if (server == null || !PREFIXES.containsKey(source) || id == null || id.isBlank()) {
			return null;
		}

		try {
			var request = new HttpGet(server.url + "/v1/tracks/" + source + "/" + URLEncoder.encode(id, StandardCharsets.UTF_8));
			if (server.key != null) {
				request.setHeader("Authorization", server.key);
			}
			var json = SonaraTools.fetchResponseAsJson(this.httpInterfaceManager.getInterface(), request);
			return json == null ? null : json.get("isrc").text();
		} catch (Exception e) {
			log.debug("SonaMeta has no ISRC for {}:{}: {}", source, id, e.getMessage());
			return null;
		}
	}

	// Read at once, so a request never sends the key of one server to another
	private record Server(String url, @Nullable String key) {
	}

	private static List<AudioTrack> decodeAll(AudioPlayerManager manager, List<JsonBrowser> values) throws IOException {
		var tracks = new ArrayList<AudioTrack>(values.size());
		for (var value : values) {
			var track = decode(manager, value);
			if (track != null) {
				tracks.add(track);
			}
		}
		return tracks;
	}

	// A track of a source this node does not enable decodes to null and is skipped
	@Nullable
	private static AudioTrack decode(AudioPlayerManager manager, JsonBrowser track) throws IOException {
		var encoded = track.get("encoded").text();
		if (encoded == null) {
			return null;
		}
		var holder = manager.decodeTrack(new MessageInput(new ByteArrayInputStream(Base64.getDecoder().decode(encoded))));
		return holder == null ? null : holder.decodedTrack;
	}

	@Override
	public boolean isTrackEncodable(AudioTrack track) {
		return false;
	}

	@Override
	public void encodeTrack(AudioTrack track, DataOutput output) {
	}

	@Override
	public AudioTrack decodeTrack(AudioTrackInfo trackInfo, DataInput input) {
		return null;
	}

	@Override
	public void shutdown() {
		try {
			this.httpInterfaceManager.close();
		} catch (IOException e) {
			log.error("Failed to close the SonaMeta HTTP interface manager", e);
		}
	}

	@Override
	public void configureRequests(Function<RequestConfig, RequestConfig> configurator) {
		this.httpInterfaceManager.configureRequests(configurator);
	}

	@Override
	public void configureBuilder(Consumer<HttpClientBuilder> configurator) {
		this.httpInterfaceManager.configureBuilder(configurator);
	}
}
