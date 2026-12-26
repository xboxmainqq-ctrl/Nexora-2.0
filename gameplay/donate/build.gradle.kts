tasks.named<Jar>("jar") { archiveBaseName.set("NEXORA_Donate") }
dependencies {
    "compileOnly"(project(":nexora-players"))
    "testImplementation"(project(":nexora-players"))
    "compileOnly"(project(":gameplay:ui"))
}
