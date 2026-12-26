tasks.named<Jar>("jar") {
    archiveBaseName.set("NEXORA_NPC")
    archiveVersion.set("0.4.0")
}
dependencies { "compileOnly"(project(":gameplay:pvp")) }
