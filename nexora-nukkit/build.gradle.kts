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
