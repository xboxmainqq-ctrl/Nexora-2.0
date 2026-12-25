tasks.named<Jar>("jar") { archiveBaseName.set("NEXORA_Essentials") }
dependencies {
    "compileOnly"(project(":gameplay:pvp"))
    "compileOnly"(project(":gameplay:ui"))
    "compileOnly"(project(":nexora-players"))
}
