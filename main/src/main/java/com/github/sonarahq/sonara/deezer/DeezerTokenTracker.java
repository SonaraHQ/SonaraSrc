package com.github.sonarahq.sonara.deezer;

import com.github.sonarahq.sonara.SonaraTools;
import org.apache.http.client.config.CookieSpecs;
import org.apache.http.client.config.RequestConfig;
import org.apache.http.client.methods.HttpPost;
import org.apache.http.cookie.Cookie;
import org.apache.http.impl.client.BasicCookieStore;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class DeezerTokenTracker {

	private final DeezerAudioSourceManager sourceManager;
	private String arl;
	private Tokens tokens;
	private final Map<String, PlaybackSession> playbackSessions = new ConcurrentHashMap<>();

	public DeezerTokenTracker(DeezerAudioSourceManager sourceManager, String arl) {
		this.sourceManager = sourceManager;
		if (arl == null || arl.isEmpty()) {
			throw new NullPointerException("Deezer arl must be set");
		}
		this.arl = arl;
	}

	public String getArl() {
		return this.arl;
	}

	public void setArl(String arl) {
		if (arl == null || arl.isEmpty()) {
			throw new NullPointerException("Deezer arl must be set");
		}
		this.arl = arl;
	}

	private void refreshSession() throws IOException {
		try (var httpInterface = sourceManager.getHttpInterface()) {
			var cookieStore = new BasicCookieStore();
			httpInterface.getContext().setCookieStore(cookieStore);
			httpInterface.getContext().setRequestConfig(
				RequestConfig.copy(httpInterface.getContext().getRequestConfig())
					.setCookieSpec(CookieSpecs.STANDARD)
					.build()
			);

			var getUserToken = new HttpPost(DeezerAudioSourceManager.PRIVATE_API_BASE + "?method=deezer.getUserData&input=3&api_version=1.0&api_token=");
			var json = SonaraTools.fetchResponseAsJson(httpInterface, getUserToken);
			DeezerAudioSourceManager.checkResponse(json, "Failed to get user token");

			String sessionID = null;
			String dzrUniqId = null;
			for (var cookie : cookieStore.getCookies()) {
				switch (cookie.getName()) {
					case "sid":
						sessionID = cookie.getValue();
						break;
					case "dzr_uniq_id":
						dzrUniqId = cookie.getValue();
						break;
				}
			}

			if (sessionID == null) {
				throw new IOException("Failed to find sid cookie");
			}
			if (dzrUniqId == null) {
				throw new IOException("Failed to find dzr uniq id cookie");
			}

			this.tokens = new Tokens(
				sessionID,
				dzrUniqId,
				json.get("results").get("checkForm").text(),
				json.get("results").get("USER").get("OPTIONS").get("license_token").text(),
				Instant.now().plus(3600, ChronoUnit.SECONDS)
			);
		}
	}

	public synchronized Tokens getTokens() throws IOException {
		if (this.tokens == null || Instant.now().isAfter(this.tokens.expireAt)) {
			this.refreshSession();
		}
		return this.tokens;
	}

	@Nullable
	public PlaybackSession getPlaybackSession(String arl) {
		var session = this.playbackSessions.get(arl);
		return session == null || Instant.now().isAfter(session.expireAt()) ? null : session;
	}

	public void keepPlaybackSession(String arl, List<Cookie> cookies, String api, String license) {
		var now = Instant.now();
		this.playbackSessions.values().removeIf(session -> now.isAfter(session.expireAt()));
		this.playbackSessions.put(arl, new PlaybackSession(cookies, api, license, now.plus(1, ChronoUnit.HOURS)));
	}

	public void forgetPlaybackSession(String arl) {
		this.playbackSessions.remove(arl);
	}

	public record PlaybackSession(List<Cookie> cookies, String api, String license, Instant expireAt) {
	}

	public static class Tokens {
		public String sessionId;
		public String dzrUniqId;
		public String api;
		public String license;
		public Instant expireAt;

		public Tokens(String sessionId, String dzrUniqId, String api, String license, Instant expireAt) {
			this.sessionId = sessionId;
			this.dzrUniqId = dzrUniqId;
			this.api = api;
			this.license = license;
			this.expireAt = expireAt;
		}
	}
}
