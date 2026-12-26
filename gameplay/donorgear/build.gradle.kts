tasks.named<Jar>("jar") {
    archiveBaseName.set("NEXORA_DonorGear")
    archiveVersion.set("0.7.0")
}
dependencies {
    "compileOnly"(project(":nexora-api"))
    "compileOnly"(project(":gameplay:ui"))
    "compileOnly"(project(":gameplay:pvp"))
    "testImplementation"(project(":nexora-api"))
    "testImplementation"(project(":nexora-database"))
    "testImplementation"(project(":nexora-players"))
    "testImplementation"("com.nukkit-mot:nukkit-mot:1.26.70-R1")
}
