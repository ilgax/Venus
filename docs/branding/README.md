# Venus branding

The Venus mark is the path Venus traces across the sky as seen from Earth. Every eight years it draws five loops, the "rose of Venus". The mark simplifies that path to one bold line with five loops, turned slightly so it looks like it is moving.

| File | Use |
|---|---|
| `venus-icon.svg`, `venus-icon.png` (512 px) | App and mod icon: the white mark on the gold tile. Mod sites round the corners themselves |
| `venus-logo.svg`, `venus-logo.png` (1024 px) | Gold mark on a transparent background |
| `venus-logo-mono.svg` | Single colour. Uses `currentColor`, so it takes the colour of the surrounding text |
| `venus-logo-mono-black.png`, `venus-logo-mono-white.png` (1024 px) | Single colour, for light and dark backgrounds |

The PNGs are rendered straight from the SVGs (Chromium). The mod's own icon is `mod/src/main/resources/assets/venus/icon.png`, `venus-icon.svg` rendered at 128 px.

## Colours

| | Hex |
|---|---|
| Gold, top | `#E89628` |
| Gold, bottom | `#EEB364` |
| Mark on the tile | `#FFFFFF` |

The tile and the gold mark shade from the darker gold at the top to the lighter gold at the bottom.

## Geometry

The line is the curve `z(t) = e^(it) + 0.42·e^(-4it)` for `t` in `0..2π`, scaled so its widest point reaches 28% of the canvas from the centre (the mark covers the middle 56%). One loop points right (+x), which turns the mark 18° from upright. The stroke is 7.5% of the canvas wide, with round ends and joins.
