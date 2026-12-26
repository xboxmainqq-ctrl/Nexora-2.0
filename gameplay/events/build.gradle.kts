tasks.named<Jar>("jar") {
    archiveBaseName.set("NEXORA_Events")
}

dependencies { "compileOnly"(project(":gameplay:ui")) }
