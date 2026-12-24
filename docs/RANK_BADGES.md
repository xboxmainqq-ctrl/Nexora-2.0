# NEXORA Rank Badges

NEXORA chat rank prefixes use Bedrock private-use glyphs from U+E200–U+E212. The resource pack is bundled under nexora-nukkit/src/main/resources/assets/resource_pack so Nukkit-MOT can discover it as a plugin-provided resource pack.

## Included badges

| Code point | Rank |
|---|---|
| U+E200–U+E209 | VIP, PREMIUM, HERO, ELITE, OVERLORD, LEGEND, PHANTOM, TITAN, DIVINE, NEXUS |
| U+E20A–U+E212 | HELPER, BUILDER, MODERATOR, SR.MODERATOR, ADMIN, SR.ADMIN, DEVELOPER, CURATOR, OWNER |

The glyph atlas is stored as font/glyph_E2.png. E2 is used instead of E0/E1 to avoid overwriting Bedrock's built-in controller and UI glyphs. The badge artwork uses a gradient fill, bright border and static glass-like highlight. This is a static shimmer: animated playback of bitmap font glyphs is not dependable across Bedrock clients.

## Client compatibility

Players must download and accept the NEXORA resource pack for custom badges to render. Without the pack, private-use code points may appear as empty boxes or missing-glyph symbols. Verify pack delivery and chat rendering on the target Nukkit-MOT build and Bedrock 1.26.60 client before enabling a required-pack policy.

## Editing

font/glyph_E2.png is a 16×16 glyph atlas (512×512 px). Each cell maps to one code point in the U+E200 page. Keep new badge artwork inside its assigned cell and update RankDefinition when assigning glyphs.
