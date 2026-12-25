tasks.named<Jar>("jar") {
    archiveBaseName.set("NEXORA_Farm")
}

dependencies { "compileOnly"(project(":gameplay:ui")) }
dependencies { "compileOnly"(project(":nexora-players")) }
