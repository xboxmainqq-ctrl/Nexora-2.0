tasks.named<Jar>("jar") { archiveBaseName.set("NEXORA_UI") }

dependencies { "compileOnly"(project(":nexora-players")) }

dependencies { "testImplementation"("com.nukkit-mot:nukkit-mot:1.26.70-R1") }
