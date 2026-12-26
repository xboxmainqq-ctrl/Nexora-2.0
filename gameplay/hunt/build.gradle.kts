tasks.named<Jar>("jar") {
    archiveBaseName.set("NEXORA_Hunt")
    archiveVersion.set("0.4.0")
}
dependencies {
    "compileOnly"(project(":nexora-api"))
    "compileOnly"(project(":gameplay:ui"))
    "testImplementation"(project(":nexora-api"))
    "testImplementation"(project(":nexora-database"))
    "testImplementation"(project(":nexora-players"))
}
