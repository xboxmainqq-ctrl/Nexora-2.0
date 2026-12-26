tasks.named<Jar>("jar") {
    archiveBaseName.set("NEXORA_Quests")
    archiveVersion.set("0.3.0")
}
dependencies {
    "compileOnly"(project(":nexora-api"))
    "compileOnly"(project(":gameplay:ui"))
    "testImplementation"(project(":nexora-database"))
    "testImplementation"(project(":nexora-api"))
    "testImplementation"(project(":nexora-players"))
}
