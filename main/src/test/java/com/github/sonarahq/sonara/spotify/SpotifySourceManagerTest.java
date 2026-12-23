package com.github.sonarahq.sonara.spotify;

import com.sedmelluq.discord.lavaplayer.track.AudioReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;

class SpotifySourceManagerTest {

    @ParameterizedTest
    @CsvSource({
            "https://open.spotify.com/s/2czejYu, playlist/6qIiMJWTvJmmjYw0BWsvOU",
            "https://spotify.link/wud9sAYDbDb, track/3HDsUtYD9XztWhwQY2smjt"
    })
    void sendsAShortLinkBackAsTheLinkBehindIt(String link, String found) throws Exception {
        var sourceManager = redirecting(link, "https://open.spotify.com/" + found + "?si=YMA1dbeETz-h5B0Gsj_EyA&utm_source=copy-link");

        assertEquals("https://open.spotify.com/" + found, ((AudioReference) sourceManager.loadItem(link + "?si=abc", false)).identifier);
        assertEquals("spprev:https://open.spotify.com/" + found, ((AudioReference) sourceManager.loadItem(link, true)).identifier);
    }

    @ParameterizedTest
    @CsvSource({"https://open.spotify.com/user/31xajtuqv6o6xqrv473jmsnbmxem?si=abc", "https://open.spotify.com/", ","})
    void findsNothingBehindAShortLinkToSomethingElse(String location) throws Exception {
        var sourceManager = redirecting("https://spotify.link/uszhQI5hT3b", location);

        assertEquals(AudioReference.NO_TRACK, sourceManager.loadItem("https://spotify.link/uszhQI5hT3b", false));
    }

    @Test
    void leavesTheShortLinksOfOthersToTheirSources() {
        assertNull(mock(SpotifySourceManager.class, CALLS_REAL_METHODS).loadItem("https://deezer.page.link/wud9sAYDbDb", false));
    }

    private static SpotifySourceManager redirecting(String link, String location) throws Exception {
        var sourceManager = mock(SpotifySourceManager.class, CALLS_REAL_METHODS);
        doReturn(location).when(sourceManager).getRedirect(link);
        return sourceManager;
    }
}
