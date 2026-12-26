tasks.named<Jar>("jar") {
    archiveBaseName.set("NEXORA_Auction")
    archiveVersion.set("0.5.0")
}
dependencies {
    "compileOnly"(project(":nexora-api"))
    "compileOnly"(project(":gameplay:ui"))
    "compileOnly"(project(":gameplay:pvp"))
    "testImplementation"(project(":nexora-api"))
    "testImplementation"(project(":nexora-database"))
    "testImplementation"(project(":nexora-players"))
}
