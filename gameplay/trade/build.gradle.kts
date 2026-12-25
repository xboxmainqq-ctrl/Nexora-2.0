tasks.named<Jar>("jar") {
    archiveBaseName.set("NEXORA_Trade")
}
dependencies { "compileOnly"(project(":gameplay:pvp")) }

dependencies { "compileOnly"(project(":gameplay:ui")) }
