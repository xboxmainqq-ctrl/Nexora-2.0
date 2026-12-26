tasks.named<Jar>("jar") {
    archiveBaseName.set("NEXORA_Spawn")
    archiveVersion.set("0.3.0")
}
dependencies { "compileOnly"(project(":gameplay:pvp")); "compileOnly"(project(":gameplay:ui")) }
