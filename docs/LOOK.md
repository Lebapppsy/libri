# The look

Libri is drawn as one soft surface. Things you can press stand out of it. The place you are, a
thing that is on, and a value you can read are pressed into it. Edges are eased, never sharp.
Pavel settled this on 2026-11-28 on a design canvas; this page is that design in words and numbers.

The design was first drawn as plain pages, one per screen, every size, color and shadow written in CSS px on a
390 x 844 screen; they are kept with the private notes. This page carries what they say. Read CSS px as dp.

## Rules of the look

1. **One surface.** A theme has one surface color. Bars, cards, keys, sheets and the drawer are
   all that color. Depth alone tells them apart. No hairlines, no outlines, no filled buttons.
2. **Raised means you can press it. Pressed in means where you are, what is on, or a value.**
   The open tab, a switch that is on, the chosen option, the open chapter, the page count, the
   search field and every number are pressed in. Everything else you can tap is raised.
3. **Light comes from the top left.** A raised part throws a dark shadow down and right and a
   light one up and left. A pressed part has the dark inside its top-left edge and the light
   inside its bottom-right edge.
4. **Edges are eased.** A raised part has a thin light line inside its top-left rim and a thin
   shade inside its bottom-right rim, as if the edge were chamfered. A pressed part has a soft
   lip round it.
5. **One accent.** Ink and a quieter ink carry text and icons. One muted red means "now": the
   fill of progress and sliders, the lamp of a switch that is on, the icon of the open tab, the
   play key. A second, gray tone stands for listening in charts and for a lamp that is off.
   Covers bring every other color.
6. **Two themes: Day and Night.** Nothing changes with the clock and the app does not follow the
   phone's dark setting. The interface's Light or Dark is chosen in Settings (Light/Dark Mode); the reading
   page has its own Day and Night paper, which the day-and-night key in the reading bar switches
   (Pavel, after Libri-96: the main settings' themes are for the interface, the Colors tab's for the
   paper only).
7. **One paper color and one text color per theme** for the reading page. The reader sets them
   in the Colors tab. The interface's own colors are not the reader's to set.
8. **Icons are Lucide's, unchanged.** 2 px stroke, round ends, 24 box. The sun is drawn about a
   third larger than its neighbors. A star that is on, a set bookmark and the dark half of the
   day-and-night ball are the same shapes painted solid (`ic_*_filled`). Play and pause are
   Libri's own, sharp (`design/icons/libri`), and so is the target of Go to where you listened and Go to
   where you read (2026-12-13). Unpair's open link is Lucide's `unlink-2`. Look-alikes are one icon: the chapter keys are the
   back and next chevrons, and the shelf's list, a book's contents and justified text share three lines.
9. **Literata for the interface** (Pavel, 2026-12-04), at the line heights of the phone's
   sans-serif the screens were laid out in (`kit/InterfaceFont`). Book titles and the page use
   the book's own face (Literata by default). Numbers that change are tabular: the interface's
   Literata has its tabular figures by default.
10. **Every control is at least 44 dp** in both directions, 48 where there is room.

## Colors

Day is drawn. **Night is proposed and has not been drawn or seen**: build Day first, then show
Pavel Night on the phone before it is called done.

| Role | Day | Night (proposed) |
|---|---|---|
| surface | `#E6E6EA` | `#2A2A2F` |
| ink | `#2A2A2E` | `#E4E4E8` |
| muted | `#5A5A62` | `#A3A3AD` |
| accent | `#3E74C8` (soft blue) | `#D97757` (ember orange) |
| second (listening, lamp off) | `#9C9CA8` | `#6C6C78` |
| shadow, dark | `rgba(150, 150, 165, 0.55)` | `rgba(12, 12, 16, 0.60)` |
| shadow, light | `rgba(250, 250, 253, 0.95)` | `rgba(66, 66, 76, 0.55)` |
| edge, light | `rgba(250, 250, 253, 0.90)` | `rgba(80, 80, 92, 0.50)` |
| edge, shade | `rgba(150, 150, 165, 0.40)` | `rgba(8, 8, 12, 0.50)` |
| dim behind a sheet or the drawer | `rgba(70, 70, 82, 0.28)` | `rgba(0, 0, 0, 0.45)` |
| paper, to start with | `#F4F0E8` | `#1C1C1E` |
| text on the page, to start with | `#2B2620` | `#D8D4CA` |

Muted text on the surface is 5.5 to 1 by day. Keep every text at 4.5 to 1 or better when a color
is tuned.

## Depth

One number, the lift `n` in dp, sets a part's depth.

- **Raised:** dark shadow at `(n, n)` blurred `2.5 n`; light shadow at `(-n, -n)` blurred `2.5 n`;
  eased edge: light inside at `(2, 2)` blurred 3, shade inside at `(-2, -2)` blurred 4.
- **Pressed:** dark inside at `(n, n)` blurred `2.4 n`; light inside at `(-n, -n)` blurred `2.4 n`;
  lip: light outside at `(1, 1)` blurred 1, shade outside at `(-1, -1)` blurred 1.

| Lift | Used for |
|---|---|
| 1 | The grabber on a sheet |
| 2 | Wells for numbers, tracks of sliders and charts, the icon dish in a settings row |
| 3 | Wide keys, tracks of choices (segments, tabs, wheels), slider knobs, small covers; pressed: search, open tab, chosen option, count well |
| 4 | Round keys, a group of settings rows |
| 5 | Cards, the long pill, covers |
| 6 to 7 | The dictionary card, the play key, the frame round the player's cover |

`kit/Surface.kt` paints all of it with one shader. Its numbers are these.

## Shapes and sizes

| Thing | Size |
|---|---|
| Round key | 44; 46 in the long pill; minus and plus in the player 96; play 132 (16 between them) |
| Wide key, option, switch, number well | 44 high, ends fully round |
| Long pill at the foot | 66 high, 10 from each side, 8 above Android's strip; inner pad 10; corner 33. An end that holds a count well is squarer: corner 22 at the top and bottom of that end, which is the well's corner plus the pad |
| Count well in the pill | 76 x 46, corner 12: a rounded square, not a pill |
| Sheet tabs | track 44 high raised, pad 4, the open tab pressed in (Chosen) |
| Card | corner 24, pad 16, 16 between cards |
| Sheet | corners 30 at the top, pad 18 at the sides, grabber 44 x 6 |
| Drawer | 312 wide, corners 30 on the right |
| Cover | 98 x 146 on the shelf (three across, 32 apart), corner 10; 54 x 80 in Reviews, corner 5 |
| Shelf top row | 64 high: search pressed in, then three round keys 10 apart |
| Reader top row | 68 high; player top row 60 |
| Android's strip | 48 high, no band of its own: its buttons stand on what is under them, the screen's own background, or the foot frame under a long pill (a solid band of the surface from above the pill down through the strip, mirroring the top bar: in a book with its bars up, and on the library's pages); while a book is read it hides, and shown for a moment its buttons stand on the paper (Pavel, after Libri-96 and 97) |

Type, in sp: 11 the name inside a number well; 12 to 12.5 labels and small text; 13 to 13.5 keys;
14 to 15 body and list rows; 15 semi-bold card titles; 18 a screen's title; 22 and 30 semi-bold
for the large numbers on Stats.

## Parts

Each is one class in `kit/Widgets.kt`. A screen that needs something new adds it to the kit.

- **Key.** A raised circle with an icon. Sinks while pressed.
- **Wide key.** A raised pill with words. Three uses: it opens something (chevron at the right:
  Margins, Status bar, More fonts); it is one of several options (the chosen one pressed in: Day or
  Night, the Paper or the Text color); it is a switch.
- **Switch.** A wide key with a small lamp at its left. Off: raised, lamp an empty gray ring. On:
  pressed in, lamp filled with the accent. There are no toggle switches anywhere in the app.
- **Stepper.** Minus key, a well with the setting's name over its number, plus key. Holding a key
  repeats, faster the longer it is held.
- **Number row.** One minus and one plus serve several numbers: the numbers are wells in a row,
  the picked one pressed in (Strength, Size, Edges).
- **Wheel.** For the font, and for the ink and the paper texture (two wheels side by side on
  the Colors tab, each under its name; they go round, so the first choice follows the last).
  Every wheel is small: the picked one is pressed in as a chosen option, 44 high, and its neighbors
  only peek, as quiet words above and below it; pad 4, corner 26. Ink and paper: peeks 20 high,
  92 in all. The font: peeks 23 high, 98 in all, so it stands level with the two steppers
  beside it (44 + 10 + 44); each font name is set in its own face.
  A pressed well three rows high, the chosen font raised in the
  middle in its own face, its neighbors above and below.
- **Field.** The search box: a pressed pill with the search icon and the words.
- **Sheet tabs.** A raised track; the open tab is pressed in inside it, its inset box its one frame, as every
  track's chosen option (Text, Colors; Contents, Bookmarks, Highlights).
- **Shelf tabs.** Read, Listen and Stats in a raised frame 44 high at the screen's foot, on Android's strip: each
  tab a word in spaced capitals, the open one in the ink at the chosen weight and pressed in, its inset box 4 inside the
  frame (Chosen), the others gray; no lines between the tabs.
- **Long pill.** The foot of the reader, the PDF view and the player. (On the shelf, while books
  are selected, the foot is the bar Reviews docks there: a raised box for each action.) In the reader and the PDF
  view it holds a count well at the left and four round keys at the right. In the player it holds
  only its four round keys, spread evenly, and both its ends are round.
- **Count well.** The page number, a short groove, the last page under it. It is a key: it
  opens Go to page. The player has none.
- **Card.** A raised panel with a title, sometimes a quiet "See all" at the right.
- **Slider.** A pressed track, the played part filled with the accent, a raised round knob.
  Color bars (H, S, B) show what they change inside the track. Each is one row, 44 high, built
  like a stepper: minus key, the letter, the track, the number, plus key. The keys move it one
  step; the knob is for a rough place. Rows are 8 apart.
- **Charts.** Pressed grooves with flat fills: accent for reading, the second tone for listening.
- **Cover.** A raised picture with a faint light line inside its top-left edge and a faint dark
  one inside its bottom-right. The book being read carries a dark pill along its foot with a
  play mark and the percent.
- **Sheet, drawer, card over the page.** The surface color, raised by a large soft shadow. A
  sheet and the drawer dim what is behind them; the dictionary card does not.

## Screens

**Shelf.** Top row: search, add, sort and filter (one key, `arrow-down-wide-narrow`), settings.
Under it the shelf tabs: Read, Listen, Stats. Covers three across with the title and author under
each, down to Android's strip.

**Stats.** Same top row and tabs. Three cards: Reviews (count line, three small covers with
stars or a Rate key), Insights (hours this week, days, a bar a day), Library (books, audiobooks,
authors). The pages behind them (Insights, Library, Reviews) are not drawn in this look: build
them from the same parts.

**Settings.** A page of its own: title and back. Light/Dark Mode at the top, a sun and a moon.
Then its pages as keys, one to a row, in three groups told apart by the air between them, with no
headings: Navigation, Screen; Library, Fonts, Dictionary, Translation, Backup; Support,
About. A key is an icon, the name, a chevron. The pages behind the keys are built
from the same parts.

**Reading.** Top row: back, title over chapter, bookmark, more. The page. Long pill: count well,
then Contents (`menu`), Text, Day or night, Light. A tap in the middle of the page hides and
shows both rows, as now.

**Dictionary.** The picked word gets a wash of the accent and a handle under each end: the
"house" shape (a box with a pointed top) in the surface color with a thin ink outline. The card:
Copy, Search the web, Translate, Share, Highlight as round keys along the top; the word and its
sound; the part of speech; the meaning; and under the meaning, More as a raised wide key the
width of the card (the word and a chevron, centered).

**PDF.** Top row as in the reader. Pages on white, one under the other. Long pill: count well,
Contents, Navigation (`sliders-vertical`), Day or night, Light.

**Contents.** A drawer from the left over the dimmed page. Title, author and percent, a progress
track, sheet tabs (Contents, Bookmarks, Highlights), chapters with number and page, the open one
pressed in, previous and next at the foot.

**Reading settings.** One sheet, two tabs.
- *Text*, every row two columns of the same width, so the steppers on the right stand one under
  another (Pavel, 2026-11-28: "Align these vertically"): the font wheel at the left with Size over Weight beside it; More fonts beside Line;
  Word and Letter; Paragraph and Indent; switches Justified, Hyphens, Drop caps, Columns; keys Margins and
  Status bar.
- *Colors*: Day or Night; Paper and Text as two keys, each with its color, the picked one
  pressed in; H, S, B bars for the picked one, each between a minus and a plus key; Ink (Clean, Press, Carbon, Aged) and Paper (Plain,
  Dusk, Onionskin, Felt, Laid) as two wheels side by side; one number row for Strength, Size, Edges.
The settings themselves, their ranges and steps are the old app's. Only their arrangement and
their controls are new. The Light sheet is not drawn: two sliders, built from the same parts.

**Player.** Top row: back, title over reader's name, more. The cover in a raised frame. Previous
chapter, the chapter (a key that opens the chapter list), next chapter. Times over the slider.
Minus, play, plus, with air round them: 38 between the slider and play, 46 between play and the
pill; the cover's frame is 240 to pay for it. Long pill: Chapters (`menu`), Sleep, Speed, Bookmark, and nothing else. Under
the pill, one centered line of text: the percent played and the time left ("28.9% · 21h 48 left");
the pill sits 40 higher than on other screens to make room for it. The player's working parts are carried over untouched; only its face changes.

Not drawn in this look, to be built from the same parts when their stage comes: Add, Sort and
filter, a book's own sheet, Search in the book, the highlight colors bar, the footnote card,
PDF Navigation, comics, the audiobook shelf, Run Libri Run, Finished, Rate, Share,
every Settings page.

## Motion

A key should feel like a key.

| Move | How |
|---|---|
| Press | On finger-down, within one frame: depth goes from raised to pressed in 90 ms, ease-out; the key shrinks to 0.965; its icon moves 1 dp down and right |
| Release | Back to raised in 180 ms with a small overshoot (`OvershootInterpolator`, tension about 1.3). The action runs on finger-up, not after the animation |
| Switch | Sinks like a press and stays down; the lamp fills in 160 ms |
| Shelf tabs | The open tab's inset box follows the swipe between pages, or slides to a tab tapped (200 ms); the words' weight and color cross over as it passes |
| Sheet tabs | The raised thumb slides the same way |
| Count well | Deepens while pressed |
| Stepper | Each step swaps the number at once; holding repeats, starting at 3 a second and speeding up |
| Wheel | Follows the finger; settles on a row with a small overshoot |
| Sheet, drawer, card, screen | Slide in 160 ms, follow the finger back out; a screen fades in as it comes |
| Page turn | Slide 180 ms, Curl 250 ms, or none; day and night cross over in 200 ms |
| Touch | A light tick from the phone on every press (`HapticFeedbackConstants.KEYBOARD_TAP`), a firmer one when a switch latches or the wheel settles |
| Less motion | If the phone asks for reduced motion, every move above is instant. Depth still changes |

## Painting it fast

A soft shadow is the most expensive thing in this look, so nothing here may paint one more often
than it must. These rules are part of the design, not an afterthought.

1. **Nothing in the look runs every frame.** A screen at rest repaints nothing. While a page
   turns, the bars are hidden or are layers that only move.
2. **One shader, no blur passes.** `Surface.kt` works a shadow out from the shape's distance
   field. It never draws to an offscreen picture and blurs it.
3. **A screen's fixed parts are painted once.** Bars, cards and the long pill are recorded once
   per theme and size and reused until something in them changes.
4. **On a scrolling shelf, a cover's shadow is a picture.** One picture per cover size and theme,
   made once and drawn under every cover. A fling never runs the shader per cell.
5. **A press repaints one key.** Only the pressed key's own rectangle (with its shadow margin) is
   redrawn while it moves.
6. **No blur of what is behind.** Sheets dim with a flat tint. There is no frosted glass.
7. **Measured, not assumed.** Two readings were taken on the phone before the first public
   release: a shelf of 2000 books flung at the screen's full rate with no late frame, and the time
   from finger-down to the first frame that shows the key pressed (one frame).

## What changed from the plan before

- Six themes become two. The page gradient, the hairline and the one-button fill are gone from
  the palette; shadow and edge colors come in.
- Tabs moved from the top of the library to the long pill at its foot, and back under the search
  row as a thin bar on 2026-12-04.
- The reading sheet's tabs are Text and Colors. Paper and ink settings live under Colors.
- Wheels are only for the font, the ink and the paper texture. Numbers are steppers.
- Icons are Lucide's, as vector drawables made by `tools/lucide.py`, not hand-drawn path data.
- Android's three-button strip is drawn on every screen but a book's page while it is read.
