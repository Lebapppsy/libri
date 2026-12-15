# Screens

How the app looks is in `LOOK.md`. This file says how the screens are built natively and lists them. For what each
one shows and does, the old web app was the reference while it was ported.
Where the old app and `LOOK.md` disagree about arrangement or controls, `LOOK.md` wins; where
they disagree about what a setting does, its range or its step, the old app wins.

## How screens are built

- One activity. A stack of `Screen` objects; at most one `Sheet` open. No fragments.
- Views are plain `android.view` classes built in Kotlin. No XML layouts.
- Every control is one of the kit's (`app/kit/Widgets.kt`). A screen that needs something new adds
  it to the kit; it does not draw a one-off.
- Every size comes from `Tokens`, every color from the `Palette`, every icon from `Icons`, and
  every raised or pressed shape is painted by `Surface`.
- Every string the reader sees is in `libri.app.kit.Strings` (stage 1), in plain English.
- Two themes, Day and Night. The app does not change with the clock or follow the phone's dark
  setting; the day-and-night key switches. The reader sets one paper color and one text color
  for each theme.
- Android's three-button strip is always shown, in the surface color. Sheets and the drawer
  stop above it.

## The feel

- A press shows within one frame, on finger-down: the key sinks. It comes back with a small
  spring when let go. No ripple, no delay. `LOOK.md` has every move and its timing.
- One transition between screens and one for sheets, both about 220 ms, both interruptible.
- Lists and grids scroll at the screen's full rate with thousands of items; a cell never waits for
  its picture.
- A shelf scrolls down to Android's strip (to the bar docked at the foot while books are selected). Nothing is drawn under Android's strip.
- Nothing shifts when the keyboard opens. Page numbers use the app's own number pad.

## The screens

| Screen | Class | Stage |
|---|---|---|
| Library: search, add, sort and filter, settings; Read, Listen, Stats in a thin bar under them | `LibraryScreen`, `ShelfTabs` | 1 |
| Book shelf: grid or list, raised covers, the Continue pill on the book in hand | `ShelfPage`, `BookCell` | 1 |
| Add, Sort and filter, a book's own sheet | `AddSheet`, `SortFilterSheet`, `BookSheet` | 1 |
| Reading a book of text | `ReaderScreen`, `ReaderBars`, `StatusLine` | 2 |
| Contents: chapters, bookmarks, highlights | `ContentsSheet` | 2, 3 |
| Reading settings: two tabs, Text and Colors; Light is a sheet of its own | `ReadingSheet` | 2, 7 |
| Selection: bar, handles, dictionary card, translation, footnote card | `SelectionBar`, `SelectionLayer`, `DictionaryCard`, `TranslationCard`, `FootnoteCard` | 3, 10 |
| Search in the book | `SearchSheet` | 3 |
| Reading a comic or a PDF | `PagedScreen`, `ViewSheet` | 4, 5 |
| Focus mode (one paragraph at a time): taken out on 2026-11-29, as the old app had dropped it | — | — |
| Audiobook shelf | `AudioShelfPage` | 8 |
| Now playing, chapters, sleep, speed, bookmarks | `PlayerScreen` and its sheets | 8 |
| Run Libri Run | `GameView` | 8 |
| Stats tab, Reading, Your library | `StatsPage`, `ReadingStatsScreen`, `LibraryStatsScreen` | 9 |
| Finished, Rate, Share | `FinishedScreen`, `RateSheet`, `ShareScreen`, `SharePictures` | 9 |
| Settings and its pages | `SettingsScreen` and the rest of `screens/settings` | 10 |
| Report a problem | `ReportPage` | — |

## What the old app has that the native one drops

- The read-along page inside the player (decided 2026-11-22).
- Anything that existed only to work around the web view.

## TalkBack and large text

The page view draws its own text, so TalkBack cannot read it unless the app tells it what is
there. `PageView` gives it a node per paragraph of the shown page, in reading order, each where
its lines are (`page/PageAccess.kt`, from `HitTest.pieces` over the layout the engine already
has); a picture is a node with its alt text; a page of a PDF is one node with its words, a comic's
page one with its number. The page is a scrolling container named "Page 12 of 300": TalkBack's
scrolling turns it, its reading from the top goes on over the turn, and a turn says the new page.

Kit controls: a `Part` is a button under its content description, and its action runs from
`performClick`, so TalkBack's double tap does what a finger's tap does (before stage 11 it did
nothing). Ticks are checkboxes, a `Switch` a switch, a `Choice`'s options radio buttons, `Slider` a
seek bar whose value is said in the screen's words and moved by a swipe up or down, the font
`Wheel` a number picker. Views that draw several targets (the foot pill's tabs, the sheet tabs,
the choice boxes) give each its own node
(`kit/DrawnTargets.kt`). A sheet with a title is a pane, said by name as it opens. The shelf
grid scrolls by a screenful for TalkBack. The app's own text follows the phone's font-size
setting through `Tokens.sp`.
