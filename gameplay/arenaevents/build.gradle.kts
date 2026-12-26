tasks.named<Jar>("jar") {
    archiveBaseName.set("NEXORA_ArenaEvents")
    archiveVersion.set("0.5.0")
}
dependencies {
    "compileOnly"(project(":nexora-api"))
    "compileOnly"(project(":gameplay:pvp"))
    "compileOnly"(project(":gameplay:ui"))
    "testImplementation"(project(":nexora-database"))
    "testImplementation"(project(":nexora-players"))
    "testImplementation"(project(":nexora-api"))
}
