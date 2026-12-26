tasks.named<Jar>("jar") {
    archiveBaseName.set("NEXORA_Trade")
}
dependencies { "compileOnly"(project(":gameplay:pvp")) }

dependencies { "compileOnly"(project(":gameplay:ui")) }
dependencies {
    "compileOnly"(project(":nexora-api"))
    "testImplementation"(project(":nexora-api"))
    "testImplementation"(project(":nexora-database"))
    "testImplementation"(project(":nexora-players"))
    "testImplementation"("com.nukkit-mot:nukkit-mot:1.26.70-R1")
}
