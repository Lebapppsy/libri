# Ink and paper

The reading page should look like a printed page: ink that sits in the paper's texture, not letters
on a screen. In the old app this was CSS backgrounds and an SVG filter over live text. Natively the
ink is a small program for the graphics chip (`app/ink/Shaders.kt`) and the paper the old app's own
noise baked into a picture once per theme and size (`app/ink/PaperPainter.kt`); neither costs
anything while reading.

## The layers of a page, from the back

| Layer | What | Drawn |
|---|---|---|
| Paper | The page color with the paper's texture | Once per theme and page size, into a bitmap; the reading theme's baked ahead while the shelf is idle |
| Marks | Highlights and search hits | When they change |
| Text | The page's glyphs with the ink effect | On the ink thread when the page is first needed; again only when what the ink reads changes (the page's text, the type size, the ink, the paper the ink reads) |
| Selection | Tint, handles, magnifier | While selecting |

A page turn moves these layers, and the main thread runs no shader. A page that comes in before it is inked is sent to
the ink thread from the turn's first frame and shows clean until its ink comes, which fades in; a bake no longer wanted
when the ink thread comes to it is not drawn (S12). While a page is simply shown nothing is inked.

## Papers

| Name | Old id | Character |
|---|---|---|
| Dusk | `dusk` | Soft, slightly clouded |
| Onionskin | `onion` | Thin, fine fibers |
| Felt | `press` | Toothy, soft |
| Laid | `laid` | Faint ribs across the sheet |
| None | `none` | The flat page color |

Pavel's own papers (2026-12-04, `libri-ink-paper-handover/SPEC.md`), after the ones above on the wheel. Each is a
gray tile shipped with the app (`app/src/main/assets/papers/*.webp`), read as height and added to the
page color, signed (`page + dev × depth × tint`): the tile's highlights added and its shadows taken away, light only on
a page all but black. The tile covers 384 CSS px at Size 100%.

| Name | Id | Depth day / night / black | With it |
|---|---|---|---|
| Papyrus | `papyrus` | 9 / 9 / 24 | page light |
| Fiber | `fiber` | 9 / 15 / 26 | nothing |
| Pique | `pique` | 5 / 6 / 12 | page light, gutter |

Rag, Tissue, Wool, Crumpled and Brushed came with them and went after Libri-111; their ids read as Felt, Felt,
Onionskin, Plain and Plain (Themes.kt) and are never given to another paper.

The tiles and their recipes are Pavel's: made in his own lab page, generated in code for Libri; nothing scanned or
copied. MIT like the rest.

The paper (not a shader: baked once, `PaperPainter`) lays tooth, clouds, fibers and ribs over the page color, then a little light
toward the top and a soft darkening at the edges. On dark pages the same layers lighten instead,
far more gently. The amounts per paper come from the old `paper-ink.ts` (`paperLayers`), ported to
`libri.core.reader.Papers`.

## Inks

| Name | Old id | Character |
|---|---|---|
| Press | `press` | Ink squeezed to a darker rim with a lighter middle; uneven from word to word; a touch thinner than clean type since Libri-111 |
| Carbon | `carbon` | Thinner and lighter; fine grain through the strokes; a fibrous edge |
| Aged | `faded` | Rough soft edge; many small breaks, like cracks |
| Clean | `none` | Type as the font draws it |

On dark pages Press takes the "carved" finish (a lit lower rim) and Aged the "worn" finish (specks),
as in the old app. An ink never sets a color: the text color is the theme's. Strength runs 0 to
100; 60 is the look as tuned and 0 is clean type.

Pavel's own inks (`libri-inks-handover/SPEC.md`), after the ones above on the wheel, have a shader of their own
(`Shaders.LAB`, numbers in `libri.core.reader.LabInks`), baked once per page, and three sets of numbers each: for
a light page, a dark one (luminance under 0.18) and a true-black one (every channel under 12), picked by the page's own
color. On true black all their light stays inside the letters.

| Name | Id | Character |
|---|---|---|
| Typed | `typed` | Soft, rough-edged and gone dry into grain, thinner than Pavel's lab had it; letters straight on the line |
| Worn | `worn` | Thin letters pressed into the page with a dent; by night and on black the carved edge inside them |

Chalk was a third, removed after Libri-114 (Pavel: "Remove chalk effect."); a theme that had it reads as Typed. With it
went what only it used: the tone letter by letter and word by word, the pen running dry and the second strike.

What the lab knew and the app works out once per page: the page's lines (toward the foot), from the page's display
list (`FootStrip`). Never under 4.5:1, per pixel.

The numbers for each old ink (`FINE_INKS`, `DARK_INKS`, `inkFor`, `inkAmount`, `scaledInk` in the old
`ink-filter.ts`) are ported to `libri.core.reader.Inks` with their tests. The shader's steps mirror
the old filter's: a rough edge, a rim-and-middle curve, density drift, holes, and the paper's
grain showing through.

## Looks

A look is a paper and an ink chosen together: Folio, Carbon and Letter, as in the old `LOOKS`
table. The reader picks a look, or a paper and an ink separately under Fine-tune.

## What "premium" has to mean here

1. The ink follows the paper: where the paper's tooth is high, the ink is a little thinner.
2. No two pages have the same specks in the same places (a seed per page).
3. Text stays as sharp as the screen allows at reading sizes. The effect roughens edges by a
   fraction of a pixel; it never blurs a word.
4. Contrast stays readable: `readableOpacity` from the old app is ported and still applies.
5. It is free while reading: the budgets in `PERFORMANCE.md` hold with the strongest look on.

## How it is judged

By Pavel's eye, on his phone. Stage 7 gave him an APK with a comparison page: each look next to
the same text as the old app drew it, at three type sizes, on a light and a dark theme. The looks
were approved, and the old app's half went with the web view it needed (2026-12-06): the page then
showed each look as the reader draws it, until the dev pages went with the first public release.
The shaders in this folder were written without a phone; expect to tune them over several rounds.
Nothing in stage 7 is finished until he says it looks right.
