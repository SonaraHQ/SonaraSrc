package com.github.sonarahq.sonara.jiosaavn;

import com.github.sonarahq.sonara.ExtendedAudioPlaylist;
import com.sedmelluq.discord.lavaplayer.track.AudioTrack;
import java.util.List;

public class JioSaavnAudioPlaylist extends ExtendedAudioPlaylist {
	public JioSaavnAudioPlaylist(
		String name, List<AudioTrack> tracks, ExtendedAudioPlaylist.Type type, String identifier, String artworkURL, String author, Integer totalTracks
	) {
		super(name, tracks, type, identifier, artworkURL, author, totalTracks);
	}
}
