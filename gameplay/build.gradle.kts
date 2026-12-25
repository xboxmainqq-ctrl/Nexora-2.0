subprojects {
    repositories {
        maven("https://repo.opencollab.dev/maven-releases/")
        maven("https://repo.opencollab.dev/maven-snapshots/")
        maven("https://repo.lanink.cn/repository/maven-public/")
    }
    dependencies {
        "compileOnly"("com.nukkit-mot:nukkit-mot:1.26.70-R1")
        "compileOnly"(project(":nexora-nukkit"))
    }
}
