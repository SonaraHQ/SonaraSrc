package com.github.sonarahq.sonara.mirror;

import com.sedmelluq.discord.lavaplayer.source.AudioSourceManager;
import com.sedmelluq.discord.lavaplayer.track.AudioReference;
import com.sedmelluq.discord.lavaplayer.track.AudioTrack;
import com.sedmelluq.discord.lavaplayer.track.AudioTrackInfo;
import com.sedmelluq.discord.lavaplayer.track.BasicAudioPlaylist;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DefaultMirroringAudioTrackResolverTest {

	private static final AudioTrackInfo MIDNIGHT = track("MIDNIGHT", "PLAYAMANE, Nateki", 121_972);
	private static final AudioTrackInfo GET_LUCKY = track("Get Lucky (feat. Pharrell Williams and Nile Rodgers)", "Daft Punk, Pharrell Williams, Nile Rodgers", 369_629);
	private static final AudioTrackInfo MEMORY_REBOOT = track("Memory Reboot x A Real Hero", "Noltessa", 233_000);

	@Test
	void asksForTheIsrcOfATrackWithoutOne() {
		var midnight = mirrored(MIDNIGHT, "2WzAAerBvZvvFXgUpSwHZ9");
		when(midnight.loadItem("dzisrc:QZDA52218251")).thenReturn(AudioReference.NO_TRACK);

		var resolver = new DefaultMirroringAudioTrackResolver(new String[] { "dzisrc:%ISRC%" });
		resolver.setIsrcLookup((source, id) -> "spotify".equals(source) && "2WzAAerBvZvvFXgUpSwHZ9".equals(id) ? "QZDA52218251" : null);
		resolver.apply(midnight, new MirrorResolutionContext("spotify", "2WzAAerBvZvvFXgUpSwHZ9"));
		verify(midnight).loadItem("dzisrc:QZDA52218251");

		new DefaultMirroringAudioTrackResolver(new String[] { "dzisrc:%ISRC%" }).apply(midnight, new MirrorResolutionContext("spotify", "2WzAAerBvZvvFXgUpSwHZ9"));
		verify(midnight).loadItem("dzisrc:QZDA52218251");
		verify(midnight, never()).loadItem("dzisrc:%ISRC%");
	}

	@Test
	void keepsTheSameRecording() {
		assertTrue(DefaultMirroringAudioTrackResolver.matches(MIDNIGHT, track("MIDNIGHT", "PLAYAMANE", 121_000)));
		assertTrue(DefaultMirroringAudioTrackResolver.matches(MIDNIGHT, track("PLAYAMANE & Nateki - MIDNIGHT (Official Video)", "PLAYAMANE", 125_000)));
		assertTrue(DefaultMirroringAudioTrackResolver.matches(MIDNIGHT, track("MIDNIGHT", "PLAYAMANE - Topic", 122_000)));
		assertTrue(DefaultMirroringAudioTrackResolver.matches(GET_LUCKY, track("Get Lucky (feat. Pharrell Williams and Nile Rodgers)", "Daft Punk", 367_000)));
		assertTrue(DefaultMirroringAudioTrackResolver.matches(GET_LUCKY, track("Daft Punk - Get Lucky (Official Audio) ft. Pharrell Williams, Nile Rodgers", "Daft Punk", 369_000)));
	}

	@Test
	void dropsOtherVersionsAndSongs() {
		assertFalse(DefaultMirroringAudioTrackResolver.matches(MIDNIGHT, track("Midnight (Originally Performed by PLAYAMANE & Nateki) (Instrumental Version)", "Backing Business", 121_000)));
		assertFalse(DefaultMirroringAudioTrackResolver.matches(MIDNIGHT, track("Midnight (8-Bit PLAYAMANE & Nateki Emulation)", "8-Bit Arcade", 121_000)));
		assertFalse(DefaultMirroringAudioTrackResolver.matches(MIDNIGHT, track("MIDNIGHT (Sped Up)", "PLAYAMANE", 106_000)));
		assertFalse(DefaultMirroringAudioTrackResolver.matches(MIDNIGHT, track("MIDNIGHT (Slowed + Reverb)", "PLAYAMANE", 165_000)));
		assertFalse(DefaultMirroringAudioTrackResolver.matches(MIDNIGHT, track("MIDNIGHT (SXCREDMANE REMIX)", "PLAYAMANE", 125_000)));
		assertFalse(DefaultMirroringAudioTrackResolver.matches(MIDNIGHT, track("MIDNIGHT 2", "PLAYAMANE", 125_000)));
		assertFalse(DefaultMirroringAudioTrackResolver.matches(MIDNIGHT, track("Midnight", "Someone Else", 121_000)));
		assertFalse(DefaultMirroringAudioTrackResolver.matches(GET_LUCKY, track("Get Lucky (Radio Edit - feat. Pharrell Williams and Nile Rodgers)", "Daft Punk", 248_000)));
	}

	@Test
	void keepsAVersionAskedFor() {
		var spedUp = track("MIDNIGHT - Sped Up", "PLAYAMANE, Nateki", 106_294);
		assertTrue(DefaultMirroringAudioTrackResolver.matches(spedUp, track("MIDNIGHT (Sped Up)", "PLAYAMANE", 106_000)));
		assertFalse(DefaultMirroringAudioTrackResolver.matches(spedUp, track("MIDNIGHT", "PLAYAMANE", 121_000)));
	}

	@Test
	void resemblesWithoutAnotherVersion() {
		assertTrue(DefaultMirroringAudioTrackResolver.resembles(MEMORY_REBOOT, track("MEMORY REBOOT x A REAL HERO (LYRIC AMV)", "Ciel Valentine", 233_000)));
		assertFalse(DefaultMirroringAudioTrackResolver.resembles(MEMORY_REBOOT, track("Memory Reboot x A Real Hero (Slowed + Reverb)", "forgotten", 236_000)));
		assertFalse(DefaultMirroringAudioTrackResolver.resembles(MEMORY_REBOOT, track("Memory Reboot x A Real Hero || Audio Edit", "Hikari Calestia", 67_000)));
		assertFalse(DefaultMirroringAudioTrackResolver.resembles(MIDNIGHT, track("Midnight (Originally Performed by PLAYAMANE & Nateki) (Instrumental Version)", "Backing Business", 121_000)));
	}

	@Test
	void playsTheClosestResultWhenNoProviderHasTheRecording() {
		var slowed = result("Memory Reboot X A Real Hero (Slowed Version) - VØJ, Narvent/Noltessa", "JAS7", 279_000);
		var mashup = result("MEMORY REBOOT x A REAL HERO MASHUP", "Kawai", 234_000);
		var amv = result("MEMORY REBOOT x A REAL HERO (LYRIC AMV)", "Ciel Valentine", 233_000);
		var resolver = new DefaultMirroringAudioTrackResolver(new String[] { "ytsearch:%QUERY%" });

		var closest = mirrored(MEMORY_REBOOT, "7CDZi8tKic8vYV7DYLdJzQ");
		when(closest.loadItem("ytsearch:Memory Reboot x A Real Hero Noltessa")).thenReturn(new BasicAudioPlaylist("results", List.of(slowed, mashup, amv), null, true));
		assertSame(amv, resolver.apply(closest, new MirrorResolutionContext("spotify", "7CDZi8tKic8vYV7DYLdJzQ")));

		var first = mirrored(MEMORY_REBOOT, "other");
		when(first.loadItem("ytsearch:Memory Reboot x A Real Hero Noltessa")).thenReturn(new BasicAudioPlaylist("results", List.of(slowed), null, true));
		assertSame(slowed, resolver.apply(first, new MirrorResolutionContext("spotify", "other")));
	}

	private static AudioTrackInfo track(String title, String author, long length) {
		return new AudioTrackInfo(title, author, length, "id", false, null, null, null);
	}

	private static AudioTrack result(String title, String author, long length) {
		var result = mock(AudioTrack.class);
		when(result.getInfo()).thenReturn(track(title, author, length));
		return result;
	}

	private static MirroringAudioTrack mirrored(AudioTrackInfo info, String identifier) {
		var source = mock(AudioSourceManager.class);
		when(source.getSourceName()).thenReturn("spotify");
		var mirrored = mock(MirroringAudioTrack.class);
		when(mirrored.getInfo()).thenReturn(info);
		when(mirrored.getIdentifier()).thenReturn(identifier);
		when(mirrored.getSourceManager()).thenReturn(source);
		return mirrored;
	}
}