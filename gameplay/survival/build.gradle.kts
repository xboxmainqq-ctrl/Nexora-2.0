tasks.named<Jar>("jar") {
    archiveBaseName.set("NEXORA_Grief")
}
dependencies { "compileOnly"(project(":gameplay:pvp")) }

dependencies { "compileOnly"(project(":gameplay:ui")) }

dependencies {
    "compileOnly"(project(":nexora-api"))
    "compileOnly"(project(":nexora-players"))
    "testImplementation"(project(":nexora-api"))
    "testImplementation"(project(":nexora-database"))
    "testImplementation"(project(":nexora-players"))
}
