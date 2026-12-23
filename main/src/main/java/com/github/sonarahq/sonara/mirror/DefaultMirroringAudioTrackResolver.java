package com.github.sonarahq.sonara.mirror;

import com.github.sonarahq.sonara.applemusic.AppleMusicSourceManager;
import com.github.sonarahq.sonara.spotify.SpotifySourceManager;
import com.sedmelluq.discord.lavaplayer.track.AudioItem;
import com.sedmelluq.discord.lavaplayer.track.AudioPlaylist;
import com.sedmelluq.discord.lavaplayer.track.AudioReference;
import com.sedmelluq.discord.lavaplayer.track.AudioTrack;
import com.sedmelluq.discord.lavaplayer.track.AudioTrackInfo;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.StringJoiner;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiFunction;

public class DefaultMirroringAudioTrackResolver implements MirroringAudioTrackResolver {

	private static final Logger log = LoggerFactory.getLogger(DefaultMirroringAudioTrackResolver.class);

	/**
	 * Global guard preventing a SoundCloud search whose result is known to have no
	 * full stream from re-entering the resolver for the identical query.  It is NOT
	 * sufficient for full cycle detection — per-resolution provider/track-level
	 * deduplication is done by {@link MirrorResolutionContext}.
	 */
	private static final Set<String> ACTIVE_SOUNDCLOUD_MIRROR_SEARCHES = ConcurrentHashMap.newKeySet();

	private static final Set<String> FILLER_WORDS = Set.of("feat", "ft", "featuring", "and", "with", "x", "official", "officiel", "video", "audio",
		"music", "lyric", "lyrics", "paroles", "clip", "visualizer", "visualiser", "hd", "hq", "4k", "mv", "topic", "vevo");
	private static final Set<String> VERSION_WORDS = Set.of("slowed", "sped", "speed", "reverb", "nightcore", "karaoke", "instrumental", "remix", "cover",
		"live", "acoustic", "bit", "8d", "lofi", "piano", "tribute", "emulation", "chipmunk", "boosted");
	private static final long MAX_LENGTH_GAP_MS = 10_000;

	private volatile String[] providers = {
		"ytsearch:\"" + MirroringAudioSourceManager.ISRC_PATTERN + "\"",
		"ytsearch:" + MirroringAudioSourceManager.QUERY_PATTERN
	};

	@Nullable
	private BiFunction<String, String, String> isrcLookup;

	public DefaultMirroringAudioTrackResolver(String[] providers) {
		this.setProviders(providers);
	}

	public void setProviders(String[] providers) {
		if (providers != null && providers.length > 0) {
			this.providers = providers;
		}
	}

	public void setIsrcLookup(@Nullable BiFunction<String, String, String> isrcLookup) {
		this.isrcLookup = isrcLookup;
	}

	@Override
	public AudioItem apply(MirroringAudioTrack track, MirrorResolutionContext ctx) {
		if (ctx.isDeadlineExceeded()) {
			log.warn("[Mirror] Resolution deadline exceeded for '{}'; aborting.", track.getInfo().title);
			return AudioReference.NO_TRACK;
		}

		var isrc = track.getInfo().isrc;
		if ((isrc == null || isrc.isBlank()) && this.isrcLookup != null && track.getSourceManager() != null) {
			isrc = this.isrcLookup.apply(track.getSourceManager().getSourceName(), track.getIdentifier());
		}

		var rejected = new ArrayList<AudioTrack>();
		for (var provider : this.providers) {
			if (ctx.isDeadlineExceeded()) {
				return AudioReference.NO_TRACK;
			}

			if (provider.startsWith(SpotifySourceManager.SEARCH_PREFIX)) {
				log.debug("[Mirror] Skipping provider '{}' (Spotify cannot be a mirror provider).", provider);
				continue;
			}
			if (provider.startsWith(AppleMusicSourceManager.SEARCH_PREFIX)) {
				log.debug("[Mirror] Skipping provider '{}' (Apple Music cannot be a mirror provider).", provider);
				continue;
			}

			String effectiveProvider = provider;

			if (provider.contains(MirroringAudioSourceManager.ISRC_PATTERN)) {
				if (isrc != null && !isrc.isBlank()) {
					effectiveProvider = provider.replace(MirroringAudioSourceManager.ISRC_PATTERN,
						isrc.replace("-", ""));
				} else {
					log.debug("[Mirror] Skipping provider '{}' because this track has no ISRC.", provider);
					continue;
				}
			}
			effectiveProvider = effectiveProvider.replace(MirroringAudioSourceManager.QUERY_PATTERN,
				getTrackTitle(track));

			// ---- Cycle guard 1: per-resolution provider-key deduplication ----
			String rawProviderKey = provider + "=" + effectiveProvider;
			if (ctx.hasProviderBeenAttempted(rawProviderKey)) {
				log.debug("[Mirror] Skipping duplicate provider '{}' within resolution {}.", effectiveProvider, ctx.correlationId);
				continue;
			}
			ctx.markProviderAttempted(rawProviderKey);

			// ---- Cycle guard 2: SoundCloud global active-search guard ----
			boolean soundCloudMirrorSearch = "soundcloud".equals(track.getSourceManager().getSourceName())
				&& provider.startsWith("scsearch:");
			if (soundCloudMirrorSearch && !ACTIVE_SOUNDCLOUD_MIRROR_SEARCHES.add(effectiveProvider)) {
				log.debug("[Mirror] Skipping nested SoundCloud mirror search to prevent a preview-only result from recursing.");
				continue;
			}

			// ---- Cycle guard 3: track-identity per-resolution dedup ----
			String sourceName = track.getSourceManager() != null ? track.getSourceManager().getSourceName() : "unknown";
			String trackKey = sourceName + ":" + (track.getIdentifier() != null ? track.getIdentifier() : "");
			if (ctx.hasTrackBeenProcessed(trackKey) && ctx.mirrorDepth > 0) {
				log.warn("[Mirror] Track '{}' already processed in resolution {}; skipping.", track.getInfo().title, ctx.correlationId);
				continue;
			}
			ctx.markTrackProcessed(trackKey);

			log.debug("[Mirror] [depth {}/{}] Attempting provider '{}' for '{}' (cid:{}).",
				ctx.mirrorDepth, ctx.maxMirrorDepth, effectiveProvider,
				track.getInfo().title, ctx.correlationId);

			AudioItem item;
			try {
				item = track.loadItem(effectiveProvider);
			} catch (Exception e) {
				log.warn("[Mirror] Provider '{}' load failed for '{}' (ctx:{}): {}.",
					effectiveProvider, track.getInfo().title, ctx.correlationId, e.getMessage());
				continue;
			} finally {
				if (soundCloudMirrorSearch) ACTIVE_SOUNDCLOUD_MIRROR_SEARCHES.remove(effectiveProvider);
			}

			if (item instanceof AudioPlaylist && ((AudioPlaylist) item).getTracks().isEmpty()
				|| item == AudioReference.NO_TRACK) {
				log.debug("[Mirror] Provider '{}' produced no playable result.", effectiveProvider);
				continue;
			}

			if (provider.contains(MirroringAudioSourceManager.QUERY_PATTERN)) {
				var candidates = item instanceof AudioPlaylist playlist
					? playlist.getTracks()
					: item instanceof AudioTrack single ? List.of(single) : List.<AudioTrack>of();
				var match = candidates.stream().filter(candidate -> matches(track.getInfo(), candidate.getInfo())).findFirst();
				if (match.isEmpty()) {
					log.debug("[Mirror] Provider '{}' returned no result matching '{}'.", effectiveProvider, track.getInfo().title);
					rejected.addAll(candidates);
					continue;
				}
				item = match.get();
			}

			log.debug("[Mirror] Resolved mirror track via provider '{}' (cid:{}).",
				effectiveProvider, ctx.correlationId);
			return item;
		}

		if (!rejected.isEmpty()) {
			log.debug("[Mirror] No provider has the same recording of '{}', playing the closest result.", track.getInfo().title);
			return rejected.stream()
				.filter(candidate -> resembles(track.getInfo(), candidate.getInfo()))
				.min(Comparator.comparingLong(candidate -> Math.abs(candidate.getInfo().length - track.getInfo().length)))
				.orElse(rejected.get(0));
		}

		log.debug("[Mirror] No mirror providers produced a playable result for '{}'.",
			track.getInfo().title);
		return AudioReference.NO_TRACK;
	}

	public String getTrackTitle(MirroringAudioTrack track) {
		var query = track.getInfo().title;
		if (track.getInfo().author != null && !track.getInfo().author.equals("unknown")) {
			query += " " + track.getInfo().author;
		}
		return query;
	}

	static boolean matches(AudioTrackInfo wanted, AudioTrackInfo candidate) {
		var artists = artists(wanted.author);
		var target = words(wanted.title, artists);
		var found = words(candidate.title, artists);
		if (target.isEmpty()) {
			target = words(wanted.title, List.of());
			found = words(candidate.title, List.of());
		}
		if (target.isEmpty() || !target.equals(found)) {
			return false;
		}

		var where = normalize(candidate.author) + normalize(candidate.title);
		if (!artists.isEmpty() && artists.stream().noneMatch(where::contains)) {
			return false;
		}

		return wanted.length <= 0 || candidate.length <= 0 || Math.abs(wanted.length - candidate.length) <= MAX_LENGTH_GAP_MS;
	}

	static boolean resembles(AudioTrackInfo wanted, AudioTrackInfo candidate) {
		var artists = artists(wanted.author);
		var target = List.of(words(wanted.title, artists).split(" "));
		var found = List.of(words(candidate.title, artists).split(" "));
		return found.containsAll(target)
			&& found.stream().noneMatch(word -> VERSION_WORDS.contains(word) && !target.contains(word))
			&& (wanted.length <= 0 || candidate.length <= 0 || Math.abs(wanted.length - candidate.length) <= MAX_LENGTH_GAP_MS);
	}

	private static List<String> artists(String author) {
		var artists = new ArrayList<String>();
		if (author != null && !author.equals("unknown")) {
			for (var name : author.split(",|&| x | feat\\.? | ft\\.? ")) {
				var normalized = normalize(name);
				if (!normalized.isBlank()) {
					artists.add(normalized);
				}
			}
		}
		return artists;
	}

	private static String words(String title, List<String> artists) {
		var text = normalize(title);
		for (var artist : artists) {
			text = text.replace(artist, " ");
		}
		var kept = new StringJoiner(" ");
		for (var word : text.trim().split(" +")) {
			if (!word.isEmpty() && !FILLER_WORDS.contains(word)) {
				kept.add(word);
			}
		}
		return kept.toString();
	}

	private static String normalize(String text) {
		var normalized = new StringBuilder().append(' ');
		if (text != null) {
			text.toLowerCase(Locale.ROOT).codePoints().forEach(codePoint -> {
				if (Character.isLetterOrDigit(codePoint)) {
					normalized.appendCodePoint(codePoint);
				} else if (normalized.charAt(normalized.length() - 1) != ' ') {
					normalized.append(' ');
				}
			});
		}
		if (normalized.charAt(normalized.length() - 1) != ' ') {
			normalized.append(' ');
		}
		return normalized.toString();
	}

}