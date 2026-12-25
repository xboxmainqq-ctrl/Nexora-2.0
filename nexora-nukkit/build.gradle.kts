import java.awt.BasicStroke
import java.awt.Color
import java.awt.Font
import java.awt.GradientPaint
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.util.zip.ZipFile
import javax.imageio.ImageIO

repositories {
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
    implementation("org.xerial:sqlite-jdbc:3.49.1.0")
    compileOnly("com.nukkit-mot:nukkit-mot:1.26.70-R1")
}

// Four adjacent 32px glyph cells form one 128px-wide badge. This lets
// long rank names render as clean custom bitmap lettering instead of tiny text.
val generatedBadgeAtlas = layout.buildDirectory.file("generated/rank-badges/font/glyph_E2.png")
tasks.register("generateRankBadgeAtlas") {
    outputs.file(generatedBadgeAtlas)
    doLast {
        val size = 512
        val cell = size / 16
        val badgeWidth = cell * 4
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
            val x = (index % 4) * badgeWidth
            val y = (index / 4) * cell
            val light = Color(badge.second)
            val dark = Color(badge.third)

            // Dark outer shadow, metallic frame and glossy gradient body.
            g.color = Color(0, 0, 0, 180)
            g.fillRoundRect(x + 2, y + 5, badgeWidth - 3, cell - 8, 13, 13)
            g.paint = GradientPaint(x.toFloat(), (y + 3).toFloat(), light, x.toFloat(), (y + cell - 4).toFloat(), dark)
            g.fillRoundRect(x + 2, y + 3, badgeWidth - 5, cell - 8, 13, 13)
            g.color = Color(255, 255, 255, 235)
            g.stroke = BasicStroke(1.7f)
            g.drawRoundRect(x + 2, y + 3, badgeWidth - 5, cell - 8, 13, 13)
            g.color = Color(255, 255, 255, 75)
            g.stroke = BasicStroke(1.0f)
            g.drawLine(x + 10, y + 8, x + badgeWidth - 12, y + 8)

            // Symmetric jewel-like end caps, kept inside the 4-cell strip.
            val midY = y + cell / 2
            val diamond = intArrayOf(x + 7, midY, x + 12, midY - 5, x + 17, midY, x + 12, midY + 5)
            val xs = intArrayOf(diamond[0], diamond[2], diamond[4], diamond[6])
            val ys = intArrayOf(diamond[1], diamond[3], diamond[5], diamond[7])
            g.color = Color(255, 230, 150, 235)
            g.fillPolygon(xs, ys, 4)
            val right = intArrayOf(x + badgeWidth - 7, midY, x + badgeWidth - 12, midY - 5,
                    x + badgeWidth - 17, midY, x + badgeWidth - 12, midY + 5)
            g.fillPolygon(
                intArrayOf(right[0], right[2], right[4], right[6]),
                intArrayOf(right[1], right[3], right[5], right[7]), 4
            )

            var fontSize = 17
            var font = Font(Font.SANS_SERIF, Font.BOLD, fontSize)
            while (fontSize > 10 && g.getFontMetrics(font).stringWidth(badge.first) > badgeWidth - 34) {
                fontSize--
                font = Font(Font.SANS_SERIF, Font.BOLD, fontSize)
            }
            g.font = font
            val metrics = g.fontMetrics
            val textX = x + (badgeWidth - metrics.stringWidth(badge.first)) / 2
            val textY = y + (cell - metrics.getHeight()) / 2 + metrics.getAscent()
            g.color = Color(0, 0, 0, 150)
            g.drawString(badge.first, textX + 1, textY + 1)
            g.color = Color.WHITE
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
    from(configurations.runtimeClasspath.get().map { dependency ->
        if (dependency.isDirectory) dependency else zipTree(dependency)
    })
    exclude("META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA")
}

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
            logger.lifecycle("Verified NEXORA rank badge atlas: ${image.width}x${image.height}, 4 glyphs per badge")
        }
    }
}

tasks.named("check") {
    dependsOn("verifyRankBadgePack")
}
