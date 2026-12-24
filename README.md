# SonaraSrc

[![JitPack](https://jitpack.io/v/SonaraHQ/SonaraSrc.svg)](https://jitpack.io/#SonaraHQ/SonaraSrc)

SonaraSrc is a plugin for [SonaLink](https://github.com/SonaraHQ/SonaLink), our Lavalink fork, and also runs on any other Lavalink 4 server. It resolves metadata from multiple music services and mirrors playback through your own providers (for example YouTube search). Some sources also support direct playback.

SonaraSrc is a fork of [PulseLink](https://github.com/ItzRandom23/PulseLink), which is based on [LavaSrc](https://github.com/topi314/LavaSrc). See [Credits](#credits) for what changed.

## Quick Start

1. Set up [SonaLink](https://github.com/SonaraHQ/SonaLink): download `SonaLink.jar` from its [latest release](https://github.com/SonaraHQ/SonaLink/releases/latest), or use the Docker image `ghcr.io/sonarahq/sonalink:1`. SonaLink needs Java 25. Plain Lavalink 4 works too, with the same steps. In this README, "Lavalink" means whichever of the two you run.
2. Add SonaraSrc to your Lavalink `application.yml` with JitPack. Replace `VERSION` with the latest release shown on the badge above (for example `1.5.0`):

```yaml
lavalink:
  plugins:
    - dependency: "com.github.SonaraHQ:SonaraSrc:VERSION"
      repository: "https://jitpack.io"
```

   Or install it by hand: download `sonarasrc-plugin-VERSION.jar` from the [latest release](https://github.com/SonaraHQ/SonaraSrc/releases/latest) and put it in Lavalink's `plugins/` folder. Use one way, not both, or Lavalink loads SonaraSrc twice.

3. Configure SonaraSrc under `plugins.sonara`. Use [`application.example.yml`](https://github.com/SonaraHQ/SonaraSrc/blob/main/application.example.yml) as the full configuration reference.
4. For Spotify, set up your own [Sonara-API](#spotify) server.
5. Start Lavalink and check the log for `Loading SonaraSrc plugin...` and a `Registering ... audio source manager...` line for every source you enabled.

> [!IMPORTANT]
> Do not load SonaraSrc together with LavaSrc or PulseLink. They register the same sources and Lavalink fails to start. When switching, also delete their old jars from Lavalink's `plugins/` folder, since Lavalink loads every jar in that folder.

> [!TIP]
> Why SonaLink: it fixes playback delays after pauses and skips, and since 1.1.0 it runs on [SonaPlayer](https://github.com/SonaraHQ/SonaPlayer), our Lavaplayer fork with more playback fixes. Its API is the same as Lavalink's, so your bot's Lavalink client connects to it unchanged.

## Configuration

See [`application.example.yml`](https://github.com/SonaraHQ/SonaraSrc/blob/main/application.example.yml) for the full example configuration. All settings live under `plugins.sonara`; settings under `plugins.lavasrc` or `plugins.pulselink` are ignored.

### Spotify

Spotify's public Web API no longer serves everything a music bot needs. Spotify-made playlists (Daily Mix, Discover Weekly, Top 50, radios), recommendations and lyrics are blocked for newer apps. SonaraSrc therefore uses two backends:

| Feature | Backend | Needs |
|---------|---------|-------|
| Tracks, albums, artist top tracks, `spsearch:` | Spotify Web API | `clientId` / `clientSecret` |
| Playlists, including Spotify-made ones | Sonara-API | `resolvePlaylistUrl` (user playlists fall back to the Web API without it) |
| `sprec:` recommendations | Sonara-API | `resolvePlaylistUrl` |
| Album and artist mixes (`sprec:mix:album:` / `sprec:mix:artist:`) | Spotify's inspired-by mix API | `anonymousTokenUrl` |
| Lyrics (`lyrics-sources.spotify`) | Sonara-API | `resolvePlaylistUrl`, and `SPOTIFY_SP_DC` on the Sonara-API server |

#### 1. Create a Spotify app

Create an app in the [Spotify developer dashboard](https://developer.spotify.com/dashboard) and copy its client ID and secret.

#### 2. Host Sonara-API

[Sonara-API](https://github.com/SonaraHQ/Sonara-API) is a small Node.js server you host yourself. There is no public instance. It loads Spotify through the same API the Spotify web player uses, with a token it gets from a headless Chromium.

Create a `.env` file:

```env
PORT=1500
# Optional: enables Spotify lyrics. The sp_dc cookie of a Spotify account
# (open.spotify.com while logged in, browser dev tools, Application, Cookies).
# Use a separate account, not your personal one.
SPOTIFY_SP_DC=
```

Then run the Docker image (`amd64` and `arm64`):

```bash
docker run -d -p 1500:1500 --env-file .env -v sonara-cache:/app/cache ghcr.io/sonarahq/sonara-api:latest
```

Or build it from source with Node.js 24 or newer, keeping the `.env` in the cloned folder:

```bash
git clone https://github.com/SonaraHQ/Sonara-API.git
cd Sonara-API
corepack enable
pnpm install
pnpm install:browser
pnpm build
pnpm start:prod
```

Leave `API_KEY` unset. SonaraSrc sends no API key to Sonara-API, which would then answer its playlist, recommendation and lyrics requests with a 401. Run Sonara-API on the same machine or private network as Lavalink, or put it behind a reverse proxy that asks for a login (see below). The [Sonara-API README](https://github.com/SonaraHQ/Sonara-API#readme) lists every setting and route.

#### 3. Point SonaraSrc at it

```yaml
plugins:
  sonara:
    sources:
      spotify: true
    spotify:
      clientId: "your client id"
      clientSecret: "your client secret"
      # Base URL of your Sonara-API. SonaraSrc adds /playlist, /recommendations and /lyrics itself.
      resolvePlaylistUrl: "http://your-sonara-api-host:1500"
      anonymousTokenUrl: "http://your-sonara-api-host:1500/spotifytoken"
      countryCode: "US"
```

- With `clientId` / `clientSecret` set, SonaraSrc uses Sonara-API's `/full` playlist and recommendation routes, which include ISRCs, so tracks mirror more reliably. The credentials are sent to Sonara-API as headers, never in the URL.
- If you put Sonara-API behind a reverse proxy that asks for a login (Basic authentication), you can add the login to both URLs (`https://user:password@host`). SonaraSrc sends it as an Authorization header and removes it from the request URL, so it does not show up in logs.
- Without `clientId` / `clientSecret`, the Web API calls use the anonymous token from `anonymousTokenUrl` instead.

### SonaMeta (optional)

A [SonaMeta](https://github.com/SonaraHQ) server can answer Spotify, Deezer and Apple Music links, playlists, albums, searches (`spsearch:`, `dzsearch:`, `amsearch:`, `dzisrc:`) and autoplay recommendations (`sprec:mix:track:`, `dzrec:`) without the Spotify Web API. Its tracks are encoded like SonaraSrc's, so they come back as Spotify, Deezer or Apple Music tracks and the native sources play them.

```yaml
plugins:
  sonara:
    sonameta:
      url: "https://meta.sonarahq.dev"
      key: ""
      sources: [ "spotify", "deezer", "applemusic" ]
```

- `https://meta.sonarahq.dev` is a public SonaMeta instance. Without a key it allows 60 requests per minute per IP.
- Without `url`, nothing changes: the native sources load everything, as before.
- SonaMeta is asked first. When it finds nothing, fails or is unreachable, the native source loads the identifier as usual.
- `sources` picks what goes through SonaMeta. If your Spotify credentials work (Spotify Premium app), drop `spotify` to keep loading Spotify natively.
- The native sources in `sources` must stay enabled: they play the tracks SonaMeta returns. A track of a disabled source is skipped.
- `key` gives the node the limit set for that key; without it, the node is limited by its IP.

### Lyrics

Lavalink's lyrics endpoints come from [SonaLyrics](https://github.com/SonaraHQ/SonaLyrics), our fork of the [LavaLyrics plugin](https://github.com/topi314/LavaLyrics). Install it next to SonaraSrc (use SonaLyrics or LavaLyrics, not both):

```yaml
lavalink:
  plugins:
    - dependency: "com.github.SonaraHQ.SonaLyrics:lavalyrics-plugin:1.1.0"
      repository: "https://jitpack.io"
```

Then turn on the lyrics sources you want. SonaLyrics keeps LavaLyrics' `plugins.lavalyrics` config:

```yaml
plugins:
  lavalyrics:
    # The order in which the sources are asked
    sources:
      - spotify
      - deezer
      - lrclib
      - genius
      - youtube
  sonara:
    lyrics-sources:
      spotify: true
      deezer: true
      lrcLib: true
      genius: true
      youtube: true
```

| Source | Name in `lavalyrics.sources` | Synced | Needs |
|--------|------------------------------|--------|-------|
| Spotify | `spotify` | yes, for most songs | Sonara-API with `SPOTIFY_SP_DC` (see [Spotify](#spotify)). Tracks from other sources are matched by ISRC, which needs `clientId` / `clientSecret` |
| Deezer | `deezer` | yes, for many songs | `deezer.arl` |
| LRCLIB | `lrclib` | yes, when available | nothing |
| Genius | `genius` | no, plain text | nothing |
| YouTube Music | `youtube` | no | `sources.youtube: true` |
| Yandex Music | `yandexmusic` | depends | `yandexmusic.accessToken` |
| VK Music | `vkmusic` | depends | `vkmusic.userToken` |

SonaraSrc bundles SonaLyrics' `LyricsManager`, in which one failing source no longer fails the whole lookup: the next source is asked instead, and a song without lyrics returns "no lyrics" instead of an error. On SonaLink, SonaLyrics also keeps live lyrics in sync after a backwards seek. LRCLIB and Genius search by the track's title and artist.

## Providers and Mirroring

SonaraSrc mirrors playback for services that do not stream directly.

When a track is requested, SonaraSrc builds a provider query using the track ISRC if available, then falls back to a title/artist query. Configure the fallback order with `plugins.sonara.providers`.

A Spotify or Apple Music track without an ISRC (most Spotify playlist tracks) asks SonaMeta for one when it is played, if SonaMeta is configured, so `%ISRC%` providers still apply. That is the only request mirroring makes to SonaMeta: the providers, `dzisrc:` and `dzsearch:` included, ask their native source directly. Deezer tracks play from their own id and need none.

A title/artist query only plays a result that is the same recording: once the artists' names and words such as "feat.", "Official Video" or "Topic" are taken out, both titles must hold the same words, one of the artists must appear in the result, and the lengths must be at most 10 seconds apart. A karaoke, sped up, slowed or remix version, or another song sharing the title, is skipped, and the next result or provider is tried. When no provider finds the same recording, the closest result plays: one holding every word of the title, no version word (slowed, sped up, karaoke, instrumental, remix, cover, live...) and a length at most 10 seconds away, else the first result.

Playback modes:
- Mirror: metadata only, audio comes from your configured providers.
- Direct: SonaraSrc streams audio directly.

| Source | Access | Notes |
|--------|--------|-------|
| Spotify | Mirror | Requires `clientId` / `clientSecret` and your own [Sonara-API](#spotify). |
| Amazon Music | Mirror | Requires `apiUrl`, a compatible Amazon Music API server. There is no default. |
| Apple Music | Mirror | `mediaAPIToken` is optional. |
| Tidal | Mirror / Direct | Links load with the built-in default token, but Tidal refuses `tdsearch:` with it (401). Direct streaming also needs your own hifi-api server (`hifiApis`). |
| Qobuz | Mirror | `userOauthToken` is required. |
| Deezer | Direct | Requires `arl` and `masterDecryptionKey`. One logged in session per `arl` is reused for an hour, like the Deezer web player, and renewed when Deezer refuses it. |
| Yandex Music | Direct | Requires `accessToken`. |
| VK Music | Direct | Requires `userToken`. |
| JioSaavn | Direct | Uses built-in decryption defaults; `decryption` can be overridden in config. |
| Audiomack | Direct | Uses built-in web credentials; `consumerKey` and `consumerSecret` can be overridden. |
| Gaana | Direct | No credentials required. |
| SoundCloud | Direct / Mirror fallback | No credentials required. Supports tracks, sets/playlists, user pages, `m.soundcloud.com`, `on.soundcloud.com`, and `snd.sc` links. Full SoundCloud results can be selected as mirrors; preview-only results proceed to the next provider. Lavalink also has a built-in SoundCloud source; enable only one of them. |
| Pandora | Mirror | Uses the built-in remote token provider; `remoteTokenUrl`, `csrfToken`, or `authToken` can override it. |
| yt-dlp | Direct | Requires `yt-dlp` installed. |
| FloweryTTS | Direct | No credentials required. |
| YouTube | Search / Lyrics | Requires the new YouTube source plugin for playback. |

Credentials and external requirements:
- No credentials required: Pandora, Gaana, SoundCloud, FloweryTTS
- Self-hosted servers: Spotify needs Sonara-API, Amazon Music needs `apiUrl`
- Optional overrides: Apple Music `mediaAPIToken`, Tidal `token`, Audiomack `consumerKey` / `consumerSecret`, JioSaavn `decryption`, Pandora `remoteTokenUrl` / `csrfToken` / `authToken`
- Required credentials: Spotify `clientId` / `clientSecret`, Deezer `arl` and `masterDecryptionKey`, Yandex Music `accessToken`, VK Music `userToken`, Qobuz `userOauthToken`
- Other required setup: `yt-dlp` installed for yt-dlp, and the new YouTube source plugin for YouTube playback

Supported search prefixes:
- Spotify: `spsearch:query` (up to 10 results)
- Spotify recommendations: `sprec:mix:track:id` asks Sonara-API for 20 recommendations, and falls back to Spotify's inspired-by mix when Sonara-API is not set or has none; `sprec:mix:album:id` and `sprec:mix:artist:id` use the inspired-by mix; any other `sprec:` query is a Spotify track URL, URI or id sent to Sonara-API's recommendations.
- Amazon Music: `amzsearch:query`
- Apple Music: `amsearch:query`
- Deezer: `dzsearch:query`
- Yandex Music: `ymsearch:query`
- VK Music: `vksearch:query`
- Tidal: `tdsearch:query`
- Qobuz: `qbsearch:query`
- JioSaavn: `jssearch:query`
- Audiomack: `admsearch:query`
- Gaana: `gnsearch:query`
- SoundCloud: `scsearch:query`
- Pandora: `pdsearch:query`
- yt-dlp: `ytsearch:query`
- YouTube Music autocomplete/search: `ytmsearch:query`

SoundCloud fallback notes:
- If SoundCloud only exposes a 30-second preview, SonaraSrc resolves a mirror during load and uses the mirror track duration for the queued SoundCloud track.
- `scsearch:` may be included in mirror providers: playable full SoundCloud search results are used, while preview-only results are skipped without recursive SoundCloud searching.

## Changing the config at runtime

> [!WARNING]
> This feature is a risk on a node or a server you share with people you do not trust. It is closed until you set a `configPassword`, so leave it unset if you do not need it.
>
> - **Whoever has the config password** can turn sources off, replace your keys and send searches to another server.
> - **Whoever can read the logs** can read the keys you change, because Lavalink logs the body of each request. Set `logging.request.includePayload` to `false` in `application.yml` to keep them out.
> - **Without https**, the passwords and the keys travel in clear between you and the node.

`/v4/sonara/config` reads and changes the settings of a running node, without cutting the players. `PATCH` takes the settings of `application.yml`, under the same names:

```sh
curl -X PATCH http://localhost:2333/v4/sonara/config \
  -H "Authorization: youshallnotpass" -H "Sonara-Config-Password: your-config-password" \
  -H "Content-Type: application/json" \
  -d '{ "sonameta": { "key": "new-key" }, "deezer": { "arl": "new-arl" } }'
```

If you prefer a window to `curl`, [SonaPanel](https://github.com/SonaraHQ/SonaPanel) is an open-source app for Windows and Linux that shows and changes these settings on one node or several. It is optional.

- **Its own password:** set `plugins.sonara.configPassword` in `application.yml` and send it in the `Sonara-Config-Password` header, next to the password of the node. Every bot that plays on the node has that one. A wrong one answers 401. Without a `configPassword`, the endpoint is closed and answers 403.
- **What changes:** every setting under `plugins.sonara`, with the exceptions below. A setting you leave out or set to `null` keeps its value, and changing a list replaces the whole list.
- **Until the restart:** nothing is written to `application.yml`. Change it there too, or the old value comes back when the node restarts. `DELETE /v4/sonara/config` goes back to `application.yml` without a restart.
- **Reading:** `GET /v4/sonara/config` answers every setting, except the secrets (keys, tokens, passwords): `secrets` only says whether each one is filled. `changed` lists the settings that no longer come from `application.yml`, and `fileOnly` the ones that can only be set there. `PATCH` and `DELETE` answer the same.
- **Addresses:** `spotify.anonymousTokenUrl`, `pandora.remoteTokenUrl` and the addresses with a `@` or a `?` count as secrets. The others are shown whole, so do not put a key in their path.
- **Turning a source off:** `{ "sources": { "deezer": false } }` stops its searches and links, SonaMeta included. The tracks already in a queue keep playing, and `true` turns it on again. `lyrics-sources` works the same way. `/v4/info` keeps listing the source.
- **Before turning off a source named in `providers`:** Spotify and Apple Music tracks get their audio from it. With `dzisrc:` as the only provider, turning Deezer off leaves them silent.
- **What needs a restart:** turning on a source that was off when the node started (answers 400). Lavalink lists its sources only once.
- **A new address forgets its credentials:** changing `sonameta.url`, `spotify.resolvePlaylistUrl` or the `url` of a `proxy` empties the key, the Spotify credentials or the login that would be sent there, unless the same request gives them. Otherwise, anyone with the config password could have them sent to their own server.
- **Only in `application.yml`:** `ytdlp.path`, `ytdlp.customLoadArgs`, `ytdlp.customPlaybackArgs` and `soundcloud.ffmpegPath`, because the node runs them, and `configPassword`. `${...}` is refused too: it would read another setting.
- **What cannot be emptied:** an empty Apple Music `mediaAPIToken`, an empty Qobuz `appId` or `appSecret` and a load limit of `0` leave the current value in place, also after a `DELETE`.
- **On error:** an unknown name or a wrong value answers 400 and changes nothing. Settings of a source that is off have no effect, with a warning in the log.
- **Proxies:** changing a `proxy` reopens the connections of its source, which can interrupt what it is playing.

## Troubleshooting

- **A source is missing or tracks fail with "missing source manager":** check that your settings are under `plugins.sonara` and that the log shows `Registering <source> audio source manager...`.
- **Lavalink fails to start with a "conflicting bean definition" error:** another LavaSrc, PulseLink or older SonaraSrc jar is still in `plugins/`. Delete it.
- **Spotify playlists do not load:** check that `resolvePlaylistUrl` points at the base URL of your Sonara-API and that Sonara-API answers. A Spotify-made playlist logs a warning when it cannot be loaded without Sonara-API.
- **Spotify lyrics are missing:** Sonara-API needs `SPOTIFY_SP_DC`; its `/lyrics` route answers 503 without it.
- **Mirrored tracks do not resolve:** verify your `providers` order and keep a `%QUERY%` fallback after `%ISRC%`.
- **YouTube:** YouTube playback needs the new YouTube source plugin.
- Local Gradle builds and JitPack builds require Java 17.

## Releases

Every Git tag is a release on JitPack: `com.github.SonaraHQ:SonaraSrc:<tag>`. The version comes from Git: a tagged commit builds as its tag, any other commit as its short hash. Lavalink shows it in its log.

To test a change before its release, push it to `dev` and set the version to `dev-SNAPSHOT` in `application.yml`. Lavalink then downloads the latest `dev` build every time it starts. JitPack takes a few minutes to notice a push, and about one more to build it. To test right away, or to stay on one build, use the short commit hash as the version. The jar is also attached to the commit's GitHub Actions run.

## Contributing

- Start from the `dev` branch and open your pull request against it. `dev` is kept up to date with `main`, and every change is tested there before a release.
- Prefer small, focused changes.
- Add deterministic unit tests for resolver logic, registration behavior, and config/status safety when you touch those areas.
- Update this README when config, release expectations, or operational behavior changes.

## Security

Please report security issues privately through GitHub Security Advisories for this repository rather than opening a public issue.

## Credits

SonaraSrc is a fork of [PulseLink](https://github.com/ItzRandom23/PulseLink) by ItzRandom23, licensed under the Apache License 2.0.
PulseLink is based on [LavaSrc](https://github.com/topi314/LavaSrc) by topi314 and community contributors.

Changes in SonaraSrc compared to PulseLink:
- Renamed to SonaraSrc (packages `com.github.sonarahq.sonara`, plugin `SonaraSrc`, config `plugins.sonara`, runtime endpoint `PATCH /v4/sonara/config`).
- Spotify no longer depends on PulseLink's resolver server: tracks, albums, artists and search use the Spotify Web API (`clientId` / `clientSecret`), and playlists, recommendations and lyrics use your own [Sonara-API](https://github.com/SonaraHQ/Sonara-API) server (`resolvePlaylistUrl`). The `spotify.apiUrl` setting is removed.
- No default server addresses for `anonymousTokenUrl` and Amazon Music's new `apiUrl`. Two sources still default to a third-party server when you enable them: Gaana (`gaana.apiUrl`) and Pandora (`pandora.remoteTokenUrl`).
- Credentials in `resolvePlaylistUrl` and `anonymousTokenUrl` are sent as a Basic Authorization header instead of in the request URL.
- New lyrics sources: Genius (`lyrics-sources.genius`) and Spotify through Sonara-API (`lyrics-sources.spotify`).
- Deezer lyrics work again: the request now sends the session cookies its token belongs to, instead of failing with "Invalid CSRF token".
- LRCLIB synced lyrics without a space after the timestamp no longer fail the whole lyrics request.
- Spotify short links load too: `https://open.spotify.com/s/...` and `https://spotify.link/...`.
- Bundles [SonaLyrics](https://github.com/SonaraHQ/SonaLyrics), our LavaLyrics fork, where one failing lyrics source no longer fails the whole lookup.
