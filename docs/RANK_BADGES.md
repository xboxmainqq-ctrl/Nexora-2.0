# NEXORA Rank Badges

NEXORA chat rank prefixes use Bedrock private-use glyphs from U+E200–U+E212. The resource pack is bundled under `nexora-nukkit/src/main/resources/assets/resource_pack`.

## Included badges

| Code point | Rank |
|---|---|
| U+E200–U+E209 | VIP, PREMIUM, HERO, ELITE, OVERLORD, LEGEND, PHANTOM, TITAN, DIVINE, NEXUS |
| U+E20A–U+E212 | HELPER, BUILDER, MODERATOR, SR.MODERATOR, ADMIN, SR.ADMIN, DEVELOPER, CURATOR, OWNER |

The glyph atlas is stored as `font/glyph_E2.png`. Bedrock maps its 16×16 cells to U+E200–U+E2FF based on the filename; a Java-style `font/default.json` is not used for this Bedrock glyph-page format. E2 is used instead of E0/E1 to reduce conflicts with built-in glyph pages. The atlas is generated during the Gradle build: each assigned cell contains the colored badge background and its rank label, so chat only needs to emit the single matching private-use character. The technique is community-documented but not officially supported by Mojang; validate it against the target Bedrock client.

The badge artwork uses a gradient fill, bright border and static glass-like highlight. This is a static effect; animated playback of bitmap glyphs is not dependable across Bedrock clients.

## Nukkit-MOT delivery

Nukkit-MOT has a built-in `JarPluginResourcePackLoader`. At server startup it scans plugin JARs for `assets/resource_pack/manifest.json` and includes valid packs in the server's resource-pack stack. No custom packet sender or manual pack registration in `NexoraPlugin` is required. The pack is discovered during server startup, so restart the server after replacing the NEXORA JAR.

On startup, check the Nukkit-MOT console for a message that the resource pack inside the NEXORA plugin JAR was loaded. If it is not listed, verify that the installed JAR contains both `assets/resource_pack/manifest.json` and `assets/resource_pack/font/glyph_E2.png`.

## Client compatibility and troubleshooting

The pack version is bumped whenever glyph artwork changes so Bedrock does not keep serving a cached older copy under the same UUID/version. Players must accept/download the server resource pack for the custom badges to render. Without it, private-use code points appear as empty boxes or missing-glyph symbols. If Nukkit-MOT reports the pack as loaded but a player still sees a box, check that the client accepted the pack, reconnect after a full server restart, and test the exact Bedrock 1.26.60 client. Do not enable a required-pack policy until the live client test succeeds.

The Gradle `check` task now verifies that the installable plugin JAR contains the pack manifest and a readable square 16×16 glyph atlas. This validates packaging, not actual in-game rendering.

## Editing

The current atlas is 512×512 px, giving each of its 256 cells a 32×32 px high-resolution tile. Keep each badge fully inside its assigned cell and update `RankDefinition` when assigning a glyph. Code points U+E200–U+E212 are used by the 19 configured ranks.
