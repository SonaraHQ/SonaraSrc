package com.github.sonarahq.sonara.plugin;

import com.github.topi314.lavalyrics.AudioLyricsManager;
import com.github.topi314.lavalyrics.lyrics.AudioLyrics;
import com.github.topi314.lavasearch.AudioSearchManager;
import com.github.topi314.lavasearch.result.AudioSearchResult;
import com.sedmelluq.discord.lavaplayer.player.AudioPlayerManager;
import com.sedmelluq.discord.lavaplayer.source.AudioSourceManager;
import com.sedmelluq.discord.lavaplayer.tools.io.HttpConfigurable;
import com.sedmelluq.discord.lavaplayer.track.AudioItem;
import com.sedmelluq.discord.lavaplayer.track.AudioReference;
import com.sedmelluq.discord.lavaplayer.track.AudioTrack;
import com.sedmelluq.discord.lavaplayer.track.AudioTrackInfo;
import org.apache.http.client.config.RequestConfig;
import org.apache.http.impl.client.HttpClientBuilder;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Lavalink cannot remove a source while it runs. These stay registered and answer nothing while their source is off.
 */
final class Switchable {

	private Switchable() {
	}

	// Tracks are still decoded while the source is off, so the ones already in a queue keep playing
	record Audio<S extends AudioSourceManager & HttpConfigurable>(S source, BooleanSupplier enabled) implements AudioSourceManager, HttpConfigurable {

		@Override
		public String getSourceName() {
			return this.source.getSourceName();
		}

		@Override
		public AudioItem loadItem(AudioPlayerManager manager, AudioReference reference) {
			return this.enabled.getAsBoolean() ? this.source.loadItem(manager, reference) : null;
		}

		@Override
		public boolean isTrackEncodable(AudioTrack track) {
			return this.source.isTrackEncodable(track);
		}

		@Override
		public void encodeTrack(AudioTrack track, DataOutput output) throws IOException {
			this.source.encodeTrack(track, output);
		}

		@Override
		public AudioTrack decodeTrack(AudioTrackInfo trackInfo, DataInput input) throws IOException {
			return this.source.decodeTrack(trackInfo, input);
		}

		@Override
		public void shutdown() {
			this.source.shutdown();
		}

		@Override
		public void configureRequests(Function<RequestConfig, RequestConfig> configurator) {
			this.source.configureRequests(configurator);
		}

		@Override
		public void configureBuilder(Consumer<HttpClientBuilder> configurator) {
			this.source.configureBuilder(configurator);
		}
	}

	record Search(AudioSearchManager source, BooleanSupplier enabled) implements AudioSearchManager {

		@NotNull
		@Override
		public String getSourceName() {
			return this.source.getSourceName();
		}

		@Nullable
		@Override
		public AudioSearchResult loadSearch(@NotNull String query, @NotNull Set<AudioSearchResult.Type> types) {
			return this.enabled.getAsBoolean() ? this.source.loadSearch(query, types) : null;
		}

		@Override
		public void shutdown() {
			this.source.shutdown();
		}
	}

	record Lyrics(AudioLyricsManager source, BooleanSupplier enabled) implements AudioLyricsManager {

		@NotNull
		@Override
		public String getSourceName() {
			return this.source.getSourceName();
		}

		@Nullable
		@Override
		public AudioLyrics loadLyrics(@NotNull AudioTrack track) {
			return this.enabled.getAsBoolean() ? this.source.loadLyrics(track) : null;
		}

		@Override
		public void shutdown() {
			this.source.shutdown();
		}
	}
}
