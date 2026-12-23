plugins {
	id("dev.arbjerg.lavalink.gradle-plugin") version "1.1.2"
}

base {
	archivesName = "sonarasrc-plugin"
}

lavalinkPlugin {
	name = "SonaraSrc"
	apiVersion = "4.0.0"
	serverVersion = "4.0.5"
	configurePublishing = false
}

// Lavalink and Spring are compileOnly here, the server brings them
configurations.testImplementation {
	extendsFrom(configurations.compileOnly.get())
}

dependencies {
	implementation(project(":main"))
	implementation(project(":protocol"))
	compileOnly("com.github.lavalink-devs.youtube-source:common:1.0.5")
	compileOnly("com.github.topi314.lavasearch:lavasearch:1.0.0")
	implementation("com.github.topi314.lavasearch:lavasearch-plugin-api:1.0.0")
	implementation("com.github.SonaraHQ.SonaLyrics:lavalyrics-plugin-api:1.1.0")

	// Copy lyrics.kt from main
	project.project(":main").configurations["implementation"].dependencies.forEach {
		if (it.group == "dev.schlaubi.lyrics") {
			add("implementation", it)
		}
	}

	testImplementation(platform("org.junit:junit-bom:5.14.5"))
	testImplementation("org.junit.jupiter:junit-jupiter")
	testRuntimeOnly("org.junit.platform:junit-platform-launcher")
	testImplementation("org.mockito:mockito-core:5.25.0")
	testImplementation("org.springframework:spring-test:6.1.21")
}

tasks {
	jar {
		dependsOn(":main:jar", ":protocol:jar", ":protocol:jvmJar")
		from(zipTree(project(":protocol").layout.buildDirectory.file("libs/sonara-protocol-jvm-${project.version}.jar")))
		exclude("dev/schlaubi/lyrics/LyricsClient*")
		exclude("dev/schlaubi/lyrics/Lyrics_jvmKt.class")
	}
}

publishing {
	publications {
		create<MavenPublication>("maven") {
			from(components["java"])
			artifactId = base.archivesName.get()
		}
	}
}
