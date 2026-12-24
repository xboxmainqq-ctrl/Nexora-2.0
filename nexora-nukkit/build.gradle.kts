import java.awt.BasicStroke
import java.awt.Color
import java.awt.Font
import java.awt.GradientPaint
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.util.zip.ZipFile
import javax.imageio.ImageIO

repositories {
    // The Nukkit-MOT release is published to Maven Central. Its Cloudburst
    // snapshot dependencies are hosted by OpenCollab; Lanink is the MOT fallback.
    mavenCentral()
    maven("https://repo.opencollab.dev/maven-releases/")
    maven("https://repo.opencollab.dev/maven-snapshots/")
    maven("https://repo.lanink.cn/repository/maven-public/")
}

dependencies {
    implementation(project(":nexora-api"))
    implementation(project(":nexora-config"))
    implementation(project(":nexora-logger"))
    implementation(project(":nexora-database"))
    implementation(project(":nexora-core"))
    implementation(project(":nexora-players"))
    // Keep the JDBC driver on the plugin runtime classpath and bundle it in the installable JAR.
    implementation("org.xerial:sqlite-jdbc:3.49.1.0")

    // Provided by the server at runtime; never bundle the Nukkit-MOT API.
    compileOnly("com.nukkit-mot:nukkit-mot:1.26.70-R1")
}

// Generate the Bedrock glyph page at build time so the badge labels and artwork
// cannot drift apart from RankDefinition's U+E200..U+E212 assignments.
val generatedBadgeAtlas = layout.buildDirectory.file("generated/rank-badges/font/glyph_E2.png")
tasks.register("generateRankBadgeAtlas") {
    outputs.file(generatedBadgeAtlas)
    doLast {
        val size = 512
        val cell = size / 16
        val image = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB)
        val g = image.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        val badges = listOf(
            Triple("VIP", 0x36B86A, 0x174F35),
            Triple("PREMIUM", 0x32B9D5, 0x15536A),
            Triple("HERO", 0xE6B83F, 0x72501A),
            Triple("ELITE", 0xB96BE0, 0x52236F),
            Triple("OVERLORD", 0xE58B36, 0x713A19),
            Triple("LEGEND", 0xE45A55, 0x752B2A),
            Triple("PHANTOM", 0x9656C8, 0x45205F),
            Triple("TITAN", 0x38AFC0, 0x15515C),
            Triple("DIVINE", 0x54C9D5, 0x1B6870),
            Triple("NEXUS", 0xE6A43B, 0x754719),
            Triple("HELPER", 0x42B96B, 0x1C5B35),
            Triple("BUILDER", 0x5FAD55, 0x2A5926),
            Triple("MODERATOR", 0x4F8FE0, 0x234879),
            Triple("SR.MODERATOR", 0x477ED0, 0x1D3F70),
            Triple("ADMIN", 0xE45454, 0x762323),
            Triple("SR.ADMIN", 0xB83B45, 0x641B25),
            Triple("DEVELOPER", 0x38B8D0, 0x155B69),
            Triple("CURATOR", 0xB56BDB, 0x54266F),
            Triple("OWNER", 0xE5AD38, 0x79501A)
        )
        badges.forEachIndexed { index, badge ->
            val x = (index % 16) * cell
            val y = (index / 16) * cell
            val light = Color(badge.second)
            val dark = Color(badge.third)
            g.paint = GradientPaint(x.toFloat(), y.toFloat(), light, x.toFloat(), (y + cell).toFloat(), dark)
            g.fillRoundRect(x + 1, y + 7, cell - 2, cell - 14, 8, 8)
            g.color = Color(255, 255, 255, 220)
            g.stroke = BasicStroke(1.2f)
            g.drawRoundRect(x + 1, y + 7, cell - 3, cell - 15, 8, 8)
            g.color = Color(255, 255, 255, 55)
            g.drawLine(x + 5, y + 10, x + cell - 6, y + 10)
            var fontSize = 9f
            var font = Font(Font.SANS_SERIF, Font.BOLD, fontSize.toInt())
            while (fontSize > 5f && g.getFontMetrics(font).stringWidth(badge.first) > cell - 5) {
                fontSize -= 0.5f
                font = Font(Font.SANS_SERIF, Font.BOLD, fontSize.toInt())
            }
            g.font = font
            g.color = Color.WHITE
            val metrics = g.fontMetrics
            val textX = x + (cell - metrics.stringWidth(badge.first)) / 2
            val textY = y + (cell - metrics.height) / 2 + metrics.ascent
            g.drawString(badge.first, textX, textY)
        }
        g.dispose()
        val output = generatedBadgeAtlas.get().asFile
        output.parentFile.mkdirs()
        ImageIO.write(image, "png", output)
    }
}

tasks.processResources {
    dependsOn("generateRankBadgeAtlas")
    exclude("assets/resource_pack/font/glyph_E2.png")
    from(generatedBadgeAtlas) { into("assets/resource_pack/font") }
}

tasks.jar {
    archiveBaseName.set("NEXORA")
    archiveVersion.set(project.version.toString())
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE

    // Produce one installable plugin jar containing NEXORA modules and
    // runtime libraries (including SQLite), but not the server API.
    from(configurations.runtimeClasspath.get().map { dependency ->
        if (dependency.isDirectory) dependency else zipTree(dependency)
    })

    exclude("META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA")
}

// Nukkit-MOT discovers plugin resource packs by scanning assets/resource_pack/
// inside plugin JARs. Fail the build if the badge pack is accidentally omitted
// or its Bedrock glyph atlas is no longer a valid square PNG.
tasks.register("verifyRankBadgePack") {
    dependsOn(tasks.jar)
    doLast {
        val archive = tasks.jar.get().archiveFile.get().asFile
        ZipFile(archive).use { zip ->
            check(zip.getEntry("assets/resource_pack/manifest.json") != null) {
                "NEXORA resource pack manifest is missing from the plugin JAR"
            }
            val glyphEntry = zip.getEntry("assets/resource_pack/font/glyph_E2.png")
                ?: error("NEXORA Bedrock glyph atlas glyph_E2.png is missing from the plugin JAR")
            val image = ImageIO.read(zip.getInputStream(glyphEntry))
                ?: error("NEXORA glyph_E2.png is not a readable PNG")
            check(image.width == image.height && image.width >= 256 && image.width % 16 == 0) {
                "NEXORA glyph_E2.png must be a square 16x16 glyph atlas (256px or higher)"
            }
            logger.lifecycle("Verified NEXORA Bedrock rank resource pack: ${image.width}x${image.height} glyph atlas")
        }
    }
}

tasks.named("check") {
    dependsOn("verifyRankBadgePack")
}
