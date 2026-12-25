tasks.named<Jar>("jar") {
    archiveBaseName.set("NEXORA_Admin")
}

dependencies { "compileOnly"(project(":gameplay:ui")) }
