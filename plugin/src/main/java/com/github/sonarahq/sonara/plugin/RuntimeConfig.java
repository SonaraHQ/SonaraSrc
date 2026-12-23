package com.github.sonarahq.sonara.plugin;

import com.github.sonarahq.sonara.plugin.config.*;
import kotlinx.serialization.json.JsonArray;
import kotlinx.serialization.json.JsonElement;
import kotlinx.serialization.json.JsonElementKt;
import kotlinx.serialization.json.JsonObject;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.BeanWrapperImpl;
import org.springframework.boot.context.properties.bind.BindException;
import org.springframework.boot.context.properties.bind.BindHandler;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.bind.PropertySourcesPlaceholdersResolver;
import org.springframework.boot.context.properties.bind.handler.NoUnboundElementsBindHandler;
import org.springframework.boot.context.properties.source.ConfigurationPropertySource;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.boot.json.JsonParseException;
import org.springframework.boot.json.JsonParserFactory;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The settings of application.yml, and on top of them the ones changed on the running node. Those are kept in a file of
 * their own, so application.yml is never rewritten.
 * Names are flat, in lower case and without dashes: "clientId" and "client-id" of spotify are both "spotify.clientid".
 */
final class RuntimeConfig {

	private static final Logger log = LoggerFactory.getLogger(RuntimeConfig.class);

	private static final String PREFIX = "plugins.sonara.";

	// Spring drops the other characters, so "u_rl" would set "url" without the rules below seeing it
	private static final Pattern NAME = Pattern.compile("[a-z0-9]+(\\.[a-z0-9]+)*");

	// These choose the program the node runs, and its arguments
	private static final List<String> FILE_ONLY = List.of("ytdlp.path", "ytdlp.customloadargs", "ytdlp.customplaybackargs", "soundcloud.ffmpegpath");

	// The credentials that are sent to each address
	private static final Map<String, List<String>> CREDENTIALS = Map.of(
		"sonameta.url", List.of("sonameta.key"),
		"spotify.resolveplaylisturl", List.of("spotify.clientid", "spotify.clientsecret"),
		"yandexmusic.proxy.url", List.of("yandexmusic.proxy.username", "yandexmusic.proxy.password"),
		"vkmusic.proxy.url", List.of("vkmusic.proxy.username", "vkmusic.proxy.password"),
		"jiosaavn.proxy.url", List.of("jiosaavn.proxy.username", "jiosaavn.proxy.password")
	);

	// A text setting that is missing here is described as a secret
	private static final Set<String> READABLE = Set.of(
		"providers", "sonameta.url", "sonameta.sources", "spotify.anonymoustokenurl", "spotify.resolveplaylisturl",
		"spotify.countrycode", "amazonmusic.apiurl", "applemusic.countrycode", "deezer.formats", "flowerytts.voice",
		"flowerytts.audioformat", "youtube.countrycode", "youtube.language", "tidal.countrycode", "tidal.hifiapis",
		"tidal.hifiqualities", "ytdlp.path", "soundcloud.ffmpegpath", "gaana.apiurl", "pandora.remotetokenurl",
		"jiosaavn.decryption.algorithm", "jiosaavn.decryption.transformation", "yandexmusic.proxy.url",
		"vkmusic.proxy.url", "jiosaavn.proxy.url"
	);

	// A login or a query in an address can hold a password or a token
	private static final Pattern PRIVATE_ADDRESS = Pattern.compile("://[^/]*@|://.*\\?");

	private static final List<Map.Entry<String, Class<?>>> SECTIONS = List.of(
		Map.entry("sources", SourcesConfig.class),
		Map.entry("lyrics-sources", LyricsSourcesConfig.class),
		Map.entry("sonameta", SonaMetaConfig.class),
		Map.entry("spotify", SpotifyConfig.class),
		Map.entry("amazonmusic", AmazonMusicConfig.class),
		Map.entry("applemusic", AppleMusicConfig.class),
		Map.entry("deezer", DeezerConfig.class),
		Map.entry("yandexmusic", YandexMusicConfig.class),
		Map.entry("flowerytts", FloweryTTSConfig.class),
		Map.entry("youtube", YouTubeConfig.class),
		Map.entry("vkmusic", VkMusicConfig.class),
		Map.entry("tidal", TidalConfig.class),
		Map.entry("qobuz", QobuzConfig.class),
		Map.entry("ytdlp", YtdlpConfig.class),
		Map.entry("jiosaavn", JioSaavnConfig.class),
		Map.entry("audiomack", AudiomackConfig.class),
		Map.entry("gaana", GaanaConfig.class),
		Map.entry("soundcloud", SoundCloudConfig.class),
		Map.entry("pandora", PandoraConfig.class)
	);

	private final ConfigurableEnvironment environment;
	private final Path file;
	private Map<String, Object> changed;
	private Settings started;
	private boolean ignoredAtStart;
	private boolean saved = true;

	RuntimeConfig(ConfigurableEnvironment environment) {
		this.environment = environment;
		this.file = Path.of(Binder.get(environment).bind(PREFIX + "saved-config", String.class).orElse("sonara-config.json"));
		this.changed = this.load();
		this.started = this.with(this.changed);
		if (!this.changed.isEmpty()) {
			log.info("{} replaces these settings of application.yml: {}", this.file, this.changed.keySet());
		}
	}

	private Map<String, Object> load() {
		var loaded = new LinkedHashMap<String, Object>();
		if (Files.exists(this.file)) {
			try {
				parse(Files.readString(this.file), loaded);
			} catch (IOException | JsonParseException e) {
				log.error("Could not read {}, only application.yml is used", this.file, e);
			}
		}
		loaded.entrySet().removeIf(setting -> !this.isReadable(setting.getKey(), setting.getValue()));
		return loaded;
	}

	// The file can come from another version of the plugin, or have been edited by hand
	private boolean isReadable(String name, Object value) {
		var section = name.split("\\.", 2)[0];
		var type = section.equals("providers") ? String[].class : SECTIONS.stream()
			.filter(known -> normalize(known.getKey()).equals(section))
			.findFirst()
			.map(Map.Entry::getValue)
			.orElse(null);
		try {
			if (type != null) {
				this.with(Map.of(name, value)).check(section, type);
				return true;
			}
		} catch (BindException e) {
			log.debug("Could not read {}", name, e);
		}
		log.error("Ignoring {} of {}: this version of SonaraSrc does not have this setting, or cannot read its value", name, this.file);
		return false;
	}

	/** What the node starts with */
	Settings started() {
		return this.started;
	}

	/** For saved settings the node cannot start with, for example a source without its token. They stay in the file. */
	Settings startWithoutChanges(RuntimeException reason) {
		if (this.changed.isEmpty()) {
			throw reason;
		}
		log.error("SonaraSrc cannot start with the settings of {}, so it starts with application.yml only. Correct them, or delete the file.", this.file, reason);
		this.ignoredAtStart = true;
		this.started = this.with(Map.of());
		return this.started;
	}

	Map<String, Object> changed() {
		return this.changed;
	}

	/** The changed settings once the ones of a request are added, or a 400 */
	Map<String, Object> merge(String body) {
		var patch = new LinkedHashMap<String, Object>();
		try {
			parse(body, patch);
		} catch (JsonParseException e) {
			throw refused("The body is not a JSON object");
		}

		patch.forEach((name, value) -> {
			if (!NAME.matcher(name).matches() || !name.contains(".") && !name.equals("providers")) {
				throw refused("Unknown setting: " + name);
			}
			if (FILE_ONLY.stream().anyMatch(only -> name.equals(only) || name.startsWith(only + "."))) {
				throw refused(name + " can only be set in application.yml, because the node runs it");
			}
			// Spring would replace it with the value of another setting or of an environment variable, secrets included
			if (value.toString().contains("${")) {
				throw refused(name + " cannot contain ${");
			}
		});

		var merged = new LinkedHashMap<>(this.changed);
		merged.putAll(patch);

		var current = this.with(this.changed);
		CREDENTIALS.forEach((address, credentials) -> {
			var given = patch.getOrDefault(address, "").toString();
			if (given.isBlank() || given.equals(current.text(address))) {
				return;
			}
			// Without this, whoever changes the address receives the credentials of the previous one
			credentials.stream().filter(credential -> !patch.containsKey(credential)).forEach(credential -> merged.put(credential, ""));
		});
		return merged;
	}

	void keep(Map<String, Object> changed) {
		this.changed = changed;
		try {
			if (changed.isEmpty()) {
				Files.deleteIfExists(this.file);
			} else {
				// Written next to the file then moved over it, so a crash never leaves half a file. Only its owner can read it.
				var written = Files.createTempFile(this.file.toAbsolutePath().getParent(), "sonara-config", ".tmp");
				try {
					Files.writeString(written, toJson(changed).toString());
					Files.move(written, this.file, StandardCopyOption.REPLACE_EXISTING);
				} finally {
					Files.deleteIfExists(written);
				}
			}
			this.saved = true;
		} catch (IOException e) {
			this.saved = false;
			log.warn("Could not write {}, the changed settings last until the node restarts", this.file, e);
		}
	}

	/** Every setting with its value, except the secrets: they only say whether they are filled */
	String describe() {
		var current = this.with(this.changed);
		var settings = new LinkedHashMap<String, Object>();
		var secrets = new LinkedHashMap<String, Object>();
		describe("", new BeanWrapperImpl(current.read("", SonaraConfig.class)), settings, secrets);
		SECTIONS.forEach(section -> describe(section.getKey() + ".", new BeanWrapperImpl(current.read(section.getKey(), section.getValue())), settings, secrets));

		var names = new ArrayList<>(settings.keySet());
		names.addAll(secrets.keySet());
		var changedNames = names.stream().filter(name -> this.changed.containsKey(normalize(name))).toList();

		return toJson(Map.of(
			"settings", settings,
			"secrets", secrets,
			"fileOnly", names.stream().filter(name -> FILE_ONLY.contains(normalize(name))).toList(),
			"changed", changedNames,
			"restart", changedNames.stream().filter(name -> this.ignoredAtStart || this.waitsForRestart(normalize(name), current)).toList(),
			"saved", this.saved
		)).toString();
	}

	// Lavalink lists its sources once, when it starts
	private boolean waitsForRestart(String name, Settings current) {
		return (name.startsWith("sources.") || name.startsWith("lyricssources.")) && current.isOn(name) && !this.started.isOn(name);
	}

	private static void describe(String parent, BeanWrapperImpl config, Map<String, Object> settings, Map<String, Object> secrets) {
		for (var property : config.getPropertyDescriptors()) {
			if (property.getWriteMethod() == null) {
				continue;
			}

			var name = parent + property.getName();
			var type = property.getPropertyType();
			var value = config.getPropertyValue(property.getName());
			if (type.getPackage() == SonaraConfig.class.getPackage()) {
				describe(name + ".", new BeanWrapperImpl(value == null ? BeanUtils.instantiateClass(type) : value), settings, secrets);
				continue;
			}

			var json = toJson(value);
			var isText = !type.isPrimitive();
			if (isText && (!READABLE.contains(normalize(name)) || PRIVATE_ADDRESS.matcher(json.toString()).find())) {
				secrets.put(name, value != null && !value.toString().isBlank());
			} else {
				settings.put(name, value);
			}
		}
	}

	/** application.yml with other changes on top */
	Settings with(Map<String, Object> changes) {
		var prefixed = new LinkedHashMap<String, Object>();
		changes.forEach((name, value) -> prefixed.put(PREFIX + name, value));

		var patched = new MapConfigurationPropertySource(prefixed);
		var sources = new ArrayList<ConfigurationPropertySource>();
		sources.add(patched);
		ConfigurationPropertySources.get(this.environment).forEach(sources::add);

		return new Settings(
			new Binder(sources, new PropertySourcesPlaceholdersResolver(this.environment)),
			new NoUnboundElementsBindHandler(BindHandler.DEFAULT, source -> source == patched)
		);
	}

	record Settings(Binder binder, BindHandler onlyKnownNames) {

		<T> T read(String section, Class<T> type) {
			return this.binder.bindOrCreate(name(section), type);
		}

		/** Fails when a changed setting of this section does not exist */
		<T> T check(String section, Class<T> type) {
			return this.binder.bindOrCreate(name(section), Bindable.of(type), this.onlyKnownNames);
		}

		boolean isOn(String name) {
			return this.binder.bind(name(name), Boolean.class).orElse(false);
		}

		String text(String name) {
			return this.binder.bind(name(name), String.class).orElse("");
		}

		private static String name(String name) {
			return name.isEmpty() ? PREFIX.substring(0, PREFIX.length() - 1) : PREFIX + name;
		}
	}

	/** A proxy is a section of its own: setting it again closes the connections of its source */
	static String section(String name) {
		var proxy = name.indexOf(".proxy.");
		return proxy > 0 ? name.substring(0, proxy + ".proxy".length()) : name.split("\\.", 2)[0];
	}

	static ResponseStatusException refused(String reason) {
		return new ResponseStatusException(HttpStatus.BAD_REQUEST, reason);
	}

	private static void parse(String json, Map<String, Object> flat) {
		var values = JsonParserFactory.getJsonParser().parseMap(json);
		// "null" is valid JSON
		if (values == null) {
			throw new JsonParseException();
		}
		flatten("", values, flat);
	}

	// Null values are ignored
	private static void flatten(String parent, Map<?, ?> values, Map<String, Object> flat) {
		values.forEach((key, value) -> {
			var name = parent + normalize(key.toString());
			if (value instanceof Map<?, ?> nested) {
				flatten(name + ".", nested, flat);
			} else if (value != null) {
				flat.put(name, value);
			}
		});
	}

	private static String normalize(String name) {
		return name.replace("-", "").toLowerCase(Locale.ROOT);
	}

	// Lavalink and SonaLink do not carry the same version of Jackson, both have this one
	private static JsonElement toJson(@Nullable Object value) {
		if (value instanceof Map<?, ?> values) {
			var json = new LinkedHashMap<String, JsonElement>();
			values.forEach((name, element) -> json.put(name.toString(), toJson(element)));
			return new JsonObject(json);
		}
		if (value instanceof Collection<?> values) {
			return new JsonArray(values.stream().map(RuntimeConfig::toJson).toList());
		}
		if (value instanceof Object[] values) {
			return toJson(Arrays.asList(values));
		}
		if (value instanceof Boolean flag) {
			return JsonElementKt.JsonPrimitive(flag);
		}
		if (value instanceof Number number) {
			return JsonElementKt.JsonPrimitive(number);
		}
		return JsonElementKt.JsonPrimitive(value == null ? null : value.toString());
	}
}
