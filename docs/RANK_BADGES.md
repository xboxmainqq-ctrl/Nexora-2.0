# NEXORA Rank Badges

NEXORA chat rank prefixes use Bedrock private-use glyphs from U+E200–U+E212. The resource pack is bundled under `nexora-nukkit/src/main/resources/assets/resource_pack`.

## Included badges

| Code point | Rank |
|---|---|
| U+E200–U+E209 | VIP, PREMIUM, HERO, ELITE, OVERLORD, LEGEND, PHANTOM, TITAN, DIVINE, NEXUS |
| U+E20A–U+E212 | HELPER, BUILDER, MODERATOR, SR.MODERATOR, ADMIN, SR.ADMIN, DEVELOPER, CURATOR, OWNER |

The glyph atlas is stored as `font/glyph_E2.png`. Bedrock maps its 16×16 cells to U+E200–U+E2FF based on the filename; a Java-style `font/default.json` is not used for this Bedrock glyph-page format. E2 is used instead of E0/E1 to avoid replacing built-in controller and UI glyphs. The atlas is generated during the Gradle build: each assigned cell contains the colored badge background and its rank label, so chat emits one private-use character.

The badge artwork uses a gradient fill, bright border and glass-like highlight. This is static artwork; animated playback of bitmap glyphs is not dependable across Bedrock clients. The method is community-documented and not officially supported by Mojang, so it must be validated on the exact Bedrock client version.

## Nukkit-MOT delivery and diagnostics

Nukkit-MOT's `JarPluginResourcePackLoader` scans plugin JAR files in the server's `plugins/` directory and extracts the pack rooted at `assets/resource_pack/`. The NEXORA plugin checks the server resource-pack stack on enable and logs whether the badge pack UUID was found. If it is missing, chat automatically uses readable colored text prefixes rather than outputting private-use characters as tofu or unknown symbols.

The pack version is bumped whenever its artwork or glyph data changes so Bedrock refreshes the cached pack. Restart the server after replacing the NEXORA JAR. A successful Gradle build verifies packaging, not client-side rendering. On startup, look for the NEXORA log line confirming the pack is present in the server resource stack.

## Client compatibility and troubleshooting

Players must accept/download the server resource pack for custom badges to render. If the server log confirms the pack is loaded but the client still shows missing-glyph boxes, the client did not apply that pack or another higher-priority pack overrides the same glyph page. Reconnect after a full server restart and check the resource-pack status on the client. Do not enable a required-pack policy until the live client test succeeds.

The Gradle `check` task verifies that the installable plugin JAR contains the pack manifest and a readable square 16×16 glyph atlas. This validates packaging only; it cannot prove that a live Bedrock client renders the badges.

## Editing

The atlas is generated at 512×512 px, giving each of its 256 cells a 32×32 px tile. Keep each badge fully inside its assigned cell and update `RankDefinition` when assigning a glyph. Code points U+E200–E212 are used by the 19 configured ranks.
