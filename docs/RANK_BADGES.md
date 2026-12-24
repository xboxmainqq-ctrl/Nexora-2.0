# NEXORA Rank Badges

NEXORA chat rank prefixes use Bedrock private-use glyphs from U+E000–U+E012. The resource pack is bundled under nexora-nukkit/src/main/resources/assets/resource_pack so Nukkit-MOT can discover it as a plugin-provided resource pack.

## Included badges

| Code point | Rank |
|---|---|
| U+E000–U+E009 | VIP, PREMIUM, HERO, ELITE, OVERLORD, LEGEND, PHANTOM, TITAN, DIVINE, NEXUS |
| U+E00A–U+E012 | HELPER, BUILDER, MODERATOR, SR.MODERATOR, ADMIN, SR.ADMIN, DEVELOPER, CURATOR, OWNER |

The glyph atlas contains the complete badge artwork (gradient fill, bright border and a static glass-like highlight). This is intentionally a static shimmer: Bedrock's bitmap font atlas is not a dependable target for animated texture playback across clients.

## Client compatibility

Players must download and accept the NEXORA resource pack for custom badges to render. Without the pack, private-use code points may appear as empty boxes or missing-glyph symbols. Verify pack delivery and chat rendering on the target Nukkit-MOT build and Bedrock 1.26.60 client before enabling a required-pack policy.

## Editing

font/glyph_E0.png is a 16×16 glyph atlas (512×512 px). Each cell maps to one code point in the U+E000 page. Keep new badge artwork inside its assigned cell and update RankDefinition when assigning glyphs.
