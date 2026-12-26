tasks.named<Jar>("jar") { archiveBaseName.set("NEXORA_UI") }

dependencies { "compileOnly"(project(":nexora-players")) }
