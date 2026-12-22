package com.github.sonarahq.sonara.deezer;

import com.github.sonarahq.sonara.SonaraTools;
import com.sedmelluq.discord.lavaplayer.tools.JsonBrowser;
import com.sedmelluq.discord.lavaplayer.tools.io.HttpInterface;
import com.sedmelluq.discord.lavaplayer.track.AudioReference;
import com.sedmelluq.discord.lavaplayer.track.AudioTrackInfo;
import org.apache.http.HttpVersion;
import org.apache.http.client.methods.CloseableHttpResponse;
import org.apache.http.client.methods.HttpPost;
import org.apache.http.entity.StringEntity;
import org.apache.http.message.BasicStatusLine;
import org.apache.http.util.EntityUtils;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DeezerAudioTrackTest {

	private static final String FALLBACK = "\"FALLBACK\":{\"SNG_ID\":\"13547842\",\"TRACK_TOKEN\":\"fallback-token\",\"FILESIZE_MP3_128\":\"4283662\"}";
	private static final String MEDIA = "{\"data\":[{\"media\":[{\"format\":\"MP3_128\",\"sources\":[{\"url\":\"https://example.com/track\"}]}]}]}";

	@Test
	void playsTheFallbackOfATrackWithoutRights() throws Exception {
		var http = http("{\"error\":[],\"results\":{\"SNG_ID\":\"4288426\",\"TRACK_TOKEN\":\"token\",\"FILESIZE_MP3_128\":\"1\",\"RIGHTS\":{}," + FALLBACK + "}}");

		var source = track("4288426").getSource(http, "api", "license");
		assertEquals("13547842", source.getTrackId());
		assertEquals(4283662, source.getContentLength());
		assertTrue(mediaRequest(http).contains("\"fallback-token\""));
	}

	@Test
	void keepsATrackWithRights() throws Exception {
		var http = http("{\"error\":[],\"results\":{\"SNG_ID\":\"4288426\",\"TRACK_TOKEN\":\"token\",\"FILESIZE_MP3_128\":\"1\",\"RIGHTS\":{\"STREAM_ADS_AVAILABLE\":true}," + FALLBACK + "}}");

		var source = track("4288426").getSource(http, "api", "license");
		assertEquals("4288426", source.getTrackId());
		assertTrue(mediaRequest(http).contains("\"token\""));
	}

	@Test
	void findsNothingForATrackDeezerDoesNotHave() throws Exception {
		var sourceManager = mock(DeezerAudioSourceManager.class, CALLS_REAL_METHODS);
		doReturn(JsonBrowser.parse("{\"error\":{\"type\":\"DataException\",\"message\":\"no data\",\"code\":800}}")).when(sourceManager).getJson(any());

		assertEquals(AudioReference.NO_TRACK, sourceManager.loadItem("https://www.deezer.com/track/99999999999", false));
	}

	@Test
	void sendsAPostAgainWhenTheKeptConnectionWasDropped() throws Exception {
		try (var server = new ServerSocket(0)) {
			var thread = new Thread(() -> dropTheFirstConnection(server));
			thread.setDaemon(true);
			thread.start();

			var http = new DeezerAudioSourceManager("0123456789abcdef", "arl").getHttpInterface();
			for (int i = 0; i < 2; i++) {
				var request = new HttpPost("http://127.0.0.1:" + server.getLocalPort());
				request.setEntity(new StringEntity("{}"));
				assertEquals("ok", SonaraTools.fetchResponseAsJson(http, request).text());
			}
		}
	}

	private static void dropTheFirstConnection(ServerSocket server) {
		try {
			for (int connection = 0; ; connection++) {
				try (var socket = server.accept()) {
					var reader = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.ISO_8859_1));
					while (!reader.readLine().isEmpty()) {
					}
					reader.skip(2);
					socket.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: 4\r\n\r\n\"ok\"".getBytes(StandardCharsets.ISO_8859_1));
					if (connection == 0) {
						reader.readLine();
						socket.setSoLinger(true, 0);
					}
				}
			}
		} catch (IOException ignored) {
		}
	}

	private static DeezerAudioTrack track(String id) {
		var sourceManager = mock(DeezerAudioSourceManager.class);
		when(sourceManager.getFormats()).thenReturn(DeezerAudioTrack.TrackFormat.DEFAULT_FORMATS);
		return new DeezerAudioTrack(new AudioTrackInfo("The Only Exception", "Paramore", 267_000, id, false, null, null, null), sourceManager);
	}

	private static HttpInterface http(String song) throws IOException {
		var songResponse = response(song);
		var mediaResponse = response(MEDIA);
		var http = mock(HttpInterface.class);
		when(http.execute(any())).thenReturn(songResponse, mediaResponse);
		return http;
	}

	private static CloseableHttpResponse response(String body) throws IOException {
		var response = mock(CloseableHttpResponse.class);
		when(response.getStatusLine()).thenReturn(new BasicStatusLine(HttpVersion.HTTP_1_1, 200, "OK"));
		when(response.getEntity()).thenReturn(new StringEntity(body));
		return response;
	}

	private static String mediaRequest(HttpInterface http) throws IOException {
		var requests = ArgumentCaptor.forClass(HttpPost.class);
		verify(http, times(2)).execute(requests.capture());
		return EntityUtils.toString(requests.getAllValues().get(1).getEntity());
	}
}
