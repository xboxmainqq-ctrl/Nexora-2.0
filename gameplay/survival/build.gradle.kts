tasks.named<Jar>("jar") {
    archiveBaseName.set("NEXORA_Grief")
}
dependencies { "compileOnly"(project(":gameplay:pvp")) }

dependencies { "compileOnly"(project(":gameplay:ui")) }
