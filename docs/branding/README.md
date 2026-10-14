# Venus branding

The Venus mark, "dawn and dusk": a horizon with one arm rising above it and one sinking below, a large planet in the sky and a small one under the horizon. Venus is both the morning and the evening star, so the mark shows the one planet at both ends of the day. The big planet carries the cloud belts of Venus' atmosphere.

| File | Use |
|---|---|
| `venus-logo.svg`, `venus-logo.png` (1024 px) | Colour mark on a transparent background |
| `venus-icon.svg`, `venus-icon.png` (512 px) | App icon: the colour mark on the dark rounded tile |
| `venus-logo-mono.svg` | Single colour; the cloud belts are cut out. Uses `currentColor`, so it takes the colour of the surrounding text |
| `venus-logo-mono-black.png`, `venus-logo-mono-white.png` (1024 px) | Single colour, for light and dark backgrounds |

## Colours

| | Hex |
|---|---|
| Gold | `#F2C27F` |
| Rose | `#E68FA6` |
| Tile | `#13111A` |

The strokes and the small planet shade from gold at the top-left to rose at the bottom-right. The big planet is gold with rose belts.

## Geometry

Everything is drawn in a 120 × 120 unit box centred on the origin, y pointing down. The geometry is defined in [`LogoMark.kt`](../../mod/src/main/kotlin/dev/ilgax/venus/client/ui/render/LogoMark.kt). The in-game shader (`gui_logo.fsh`), the mod's fallback sprite, the mod icon and these files all draw the same shape.
