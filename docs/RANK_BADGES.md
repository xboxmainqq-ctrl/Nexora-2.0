# NEXORA Rank Badges

NEXORA chat rank prefixes use Bedrock private-use glyphs from U+E200 through U+E24B. Each rank badge is built from four adjacent glyph cells, producing a 128×32 pixel horizontal strip. The resource pack is bundled under `nexora-nukkit/src/main/resources/assets/resource_pack`.

## Included badges

There are 19 rank strips in the order used by `RankDefinition`: VIP, PREMIUM, HERO, ELITE, OVERLORD, LEGEND, PHANTOM, TITAN, DIVINE, NEXUS, HELPER, BUILDER, MODERATOR, SR.MODERATOR, ADMIN, SR.ADMIN, DEVELOPER, CURATOR, OWNER. Each strip reserves four consecutive code points, starting at U+E200 and advancing by four.

The atlas is `font/glyph_E2.png`, a 512×512 image divided into 16×16 cells of 32×32 pixels. Each badge is drawn across four adjacent cells in one row. The generated artwork uses a shaded gradient, metallic border, highlight, jewel-like end caps, and larger antialiased lettering. This gives longer rank names enough horizontal space to remain readable.

The font-page technique is community-documented rather than an officially supported custom-font API. It must be validated on the exact Bedrock client version; the build verifies the atlas and packaging but cannot prove client rendering.

## Nukkit-MOT delivery and diagnostics

Nukkit-MOT discovers plugin resource packs by scanning `assets/resource_pack/` inside plugin JARs. NEXORA logs whether the badge pack UUID is present in the server resource stack. Players must still accept/download the pack for glyphs to render on their clients.

The pack version is bumped to 1.0.3 so clients refresh the cached artwork. Restart the server after replacing the JAR. If badges render as missing glyphs, reconnect after a full restart and check the client's resource-pack status and pack priority.

## Validation

The Gradle `check` task verifies that the installable JAR contains the pack manifest and a readable square 16×16 glyph atlas. A live Bedrock 1.26.60 client test is still required to confirm that the four-cell strips render continuously and at the intended scale.
