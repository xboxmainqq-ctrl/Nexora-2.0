tasks.named<Jar>("jar") {
    archiveBaseName.set("NEXORA_Grief")
}
dependencies { "compileOnly"(project(":gameplay:pvp")) }
