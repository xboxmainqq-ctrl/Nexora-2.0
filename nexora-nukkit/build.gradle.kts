repositories {
    // The Nukkit-MOT release is published to Maven Central. Its Cloudburst
    // snapshot dependencies are hosted by OpenCollab; Lanink is the MOT fallback.
    mavenCentral()
    maven("https://repo.opencollab.dev/maven-releases/")
    maven("https://repo.opencollab.dev/maven-snapshots/")
    maven("https://repo.lanink.cn/repository/maven-public/")
}

dependencies {
    implementation(project(":nexora-api"))
    implementation(project(":nexora-config"))
    implementation(project(":nexora-logger"))
    implementation(project(":nexora-database"))
    implementation(project(":nexora-core"))
    implementation(project(":nexora-players"))
    // Keep the JDBC driver on the plugin runtime classpath and bundle it in the installable JAR.
    implementation("org.xerial:sqlite-jdbc:3.49.1.0")

    // Provided by the server at runtime; never bundle the Nukkit-MOT API.
    compileOnly("com.nukkit-mot:nukkit-mot:1.26.70-R1")
}

tasks.jar {
    archiveBaseName.set("NEXORA")
    archiveVersion.set(project.version.toString())
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE

    // Produce one installable plugin jar containing NEXORA modules and
    // runtime libraries (including SQLite), but not the server API.
    from(configurations.runtimeClasspath.get().map { dependency ->
        if (dependency.isDirectory) dependency else zipTree(dependency)
    })

    exclude("META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA")
}

// Nukkit-MOT discovers plugin resource packs by scanning assets/resource_pack/
// inside plugin JARs. Fail the build if the badge pack is accidentally omitted
// or its Bedrock glyph atlas is no longer a valid square PNG.
tasks.register("verifyRankBadgePack") {
    dependsOn(tasks.jar)
    doLast {
        val archive = tasks.jar.get().archiveFile.get().asFile
        java.util.zip.ZipFile(archive).use { zip ->
            check(zip.getEntry("assets/resource_pack/manifest.json") != null) {
                "NEXORA resource pack manifest is missing from the plugin JAR"
            }
            val glyphEntry = zip.getEntry("assets/resource_pack/font/glyph_E2.png")
                ?: error("NEXORA Bedrock glyph atlas glyph_E2.png is missing from the plugin JAR")
            val image = javax.imageio.ImageIO.read(zip.getInputStream(glyphEntry))
                ?: error("NEXORA glyph_E2.png is not a readable PNG")
            check(image.width == image.height && image.width >= 256 && image.width % 16 == 0) {
                "NEXORA glyph_E2.png must be a square 16x16 glyph atlas (256px or higher)"
            }
            logger.lifecycle("Verified NEXORA Bedrock rank resource pack: ${image.width}x${image.height} glyph atlas")
        }
    }
}

tasks.named("check") {
    dependsOn("verifyRankBadgePack")
}
