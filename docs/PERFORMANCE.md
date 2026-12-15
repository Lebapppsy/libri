# Speed

"The fastest engine, the most responsive app" is checked with numbers. This file has the budgets,
what has been measured, and the rules that keep the numbers good.

## What it has to fix

Set on 2026-11-28: PDFs and opening books were slow in the old Libri, and Moon+ Reader was the fastest.
Those two things are the measure. Every other number here serves them. The mark to meet is Moon+
Reader on Pavel's phone, timed on the same files.

## Budgets on Pavel's phone

These are **targets**. Libri has run on the emulator and on Pavel's phone since they were set; the sections below say
what was timed where. No budget in the table has been changed since it was set.

| What the reader waits for | Budget | How |
|---|---|---|
| Tap the icon → shelf with covers | 400 ms cold, 150 ms warm | One query for the shelf; first screenful of covers decoded first; nothing else at startup |
| Tap a book opened before → its page | 100 ms | Page index saved; one page laid out alone. Index not saved (new settings, a place from the old app): the saved place's page laid out from its paragraph, the chapter after it shows |
| Tap a new book → its first page | 250 ms | Lay out the first chapter; index the rest in the background |
| Page turn | Every frame on time (8.3 ms at 120 Hz), no dropped frame | Three finished layers; the turn only moves them |
| Next page ready after a turn | 10 ms | Built on the reading thread straight after each turn |
| Jump to a chapter | 50 ms | Lay out that chapter from its start to two pages past the place; the rest after the page shows |
| New type size or margins → the page | 50 ms | Words are already shaped; re-break one chapter |
| Theme change → the page | One frame | Repaint; no layout |
| Whole-book page numbers (100,000-word novel) | 1 s, in the background | Every chapter in parallel |
| Search a novel → its first finds; to its end | 100 ms; 500 ms | Chapter by chapter from the parsed text, on a thread beside the reading one; nothing laid out; finds shown as each chapter gives them |
| A press on any control → it reacts | One frame | Feedback on finger-down, on the main thread, never waiting for work |
| Comic page turn | Every frame on time | Next two pages decoded ahead, at screen size |
| PDF page turn | Every frame on time; sharp within 150 ms | Fit-size picture ahead; sharp tiles after; scanned pages decoded straight from their JPEG |
| Memory while reading a novel | Under 60 MB above the empty app | One chapter in memory; flat arrays; three page layers |

## Measured so far (desktop computer, Moby-Dick, chapter 59: 45,000 letters, 28 pages)

| | Rust prototype | Kotlin engine (JVM) |
|---|---|---|
| Lay out the chapter, words already shaped | 1.9 ms | 1.16 ms |
| New type size | 2.1 ms | 1.16 ms |
| One page alone | 1.3 ms | 0.51 ms |
| Build one page's glyph list | | 0.015 ms |
| Whole book, warm | 79 ms (56 ms on two threads) | 81 ms |
| Whole book, very first run | | 506 ms (includes Java's shaper and the JIT warming up) |
| A 5.8-million-letter chapter | | 203 ms |
| First visit to the chapter, shaping every word | 5.8 ms (HarfBuzz) | 21 ms (Java's shaper) |

Today's path (the web view with foliate-js) took 10 to 25 times longer for opening and chapter
jumps on the same machine, and both drew the same 28 pages with the same line breaks.

**On a phone:** the table above is the desktop's. The phone was timed by the benchmark inside Libri, on books it
made itself ("The benchmark on the phone", below), not on this chapter. A phone is slower than this desktop, Android's
runtime is slower than the desktop JVM (a guess: two to three times), and Android's shaper is not Java's.
The first-run number (506 ms) is the one to watch: it is why the app ships a startup profile
(stage 11) and why the first chapter is laid out before anything else.

## Line breaking as a book is set (stage 2a, 2026-11-28)

Desktop computer, desktop JVM; Pride and Prejudice (Standard Ebooks), chapter 18 (spine item 19:
34 KB, 77 paragraphs, about 24 pages) in the desk's 335 × 748 px text area at 16 px, Literata.
`lines` is the time inside `Paragraph.layout` for the whole chapter (words cut and looked up, breaks
chosen, rows made), words already shaped, median of 100 runs. `tools/kc.sh desk bench` now times
first fit and total fit in turns on the same session; `LIBRI_CSS` gives the reader's sheet and
`LIBRI_HYPHENS=stand-in` a rough hyphenator, since the desk has no real one.

| | Before: the old engine (first fit, no hyphens) | After: first fit (the fallback) | After: total fit | Total ÷ first fit |
|---|---|---|---|---|
| The book's own alignment (left), no hyphens | 0.58 to 0.68 ms | 0.68 ms | 1.19 ms (0 of 77 paragraphs left to first fit) | 1.74 |
| Justified (`p{text-align:justify !important}`), no hyphens | 0.52 to 0.56 ms | 0.69 ms | 1.01 to 1.03 ms (6 of 77) | 1.47 to 1.49 |
| Justified, stand-in hyphens (the app's defaults) | | 0.86 to 0.94 ms | 1.59 to 1.63 ms (2 of 77) | 1.74 to 1.85 |
| Left, stand-in hyphens | | 0.80 to 0.87 ms | 1.31 to 1.34 ms (0 of 77) | 1.55 to 1.65 |

The whole chapter again, words shaped: 1.0 to 1.3 ms before, 1.5 to 2.1 ms after; one page alone
from a saved place: 0.46 to 0.55 ms before, 0.49 to 0.55 ms after (the quick first page keeps its
budget). First fit itself is about a fifth slower than before: it now runs over the same list of
break candidates as total fit. Against the old engine's first fit, total fit is 1.8 to 2 times.

## FB2 and MOBI (stage 6, 2026-11-28)

Desktop computer, desktop JVM, `tools/kc.sh desk bench <book> <chapter> 60` with the reader's justified text
(`LIBRI_CSS="p{text-align:justify !important}"`), Literata, the desk's 335 × 748 px text area at 16 px. The books are
the two on the emulator's bench shelf: an FB2 of 2.2 MB in windows-1251 (26 chapters, a cover picture in base64) and a
MOBI of 26 MB (Pride and Prejudice, PalmDOC, 85 chapters, mostly pictures). "Opened" is `TextBooks.open`: the file read,
nothing laid out (an FB2 is parsed whole and its chapters written as XHTML then; a MOBI's text is unpacked).

| | FB2, chapter 1 (16 pages) | MOBI, chapter 29 (27 pages) |
|---|---|---|
| Book opened, first time in a new process | 173 ms | 98 ms |
| Book opened, warm | 23 to 28 ms | 9.5 to 11 ms |
| Chapter opened, words not yet shaped | 2.5 to 4.5 ms | 20 to 38 ms (1,722 words shaped by Java's shaper) |
| Same chapter again, words shaped | 0.88 to 0.93 ms (its tree read 0.13 ms) | 2.0 to 3.4 ms (tag soup read 0.6 to 1.4 ms) |
| New type size | 0.91 ms | 2.0 ms |
| One page alone from a saved place | 0.33 to 0.38 ms | 0.94 to 1.67 ms |
| The next page's glyph list | 0.012 ms | 0.019 ms |

The first-time opening of the FB2 is the number to watch on a phone (a 2 MB XML file parsed and every chapter
written): against the 250 ms budget for a new book it leaves room only if the phone is no more than about twice as
slow as this desktop cold. EPUBs: the same chapter of the small bench EPUB measured before and after stage 6 on this
machine gave 1.37 to 2.48 ms before and 1.16 to 1.48 ms after ("same chapter again"; the machine was shared with two
other builds, so the spread is noise): stage 6's tables, floats and right-to-left text cost a plain chapter nothing
measurable.

## The page index on several threads (2026-11-29)

Before, the index was made on the reading thread, a chapter per task; now `book/PageIndexer` lays chapters out on the
background threads, a session per worker, every session sharing the platform's fonts and the words shaped so far
(`book/SharedText`), and the reading thread only files each chapter's numbers. Desktop computer (12 threads), desktop
JVM, the desk's shaper (Java's) with Libron, the desk's 335 × 748 px text area at 16 px, justified, six workers as on an
eight-core phone. Timed from `Reader.open` to the index complete ("new book": a new reader, nothing shaped, the code
warm) and from `Reader.respec` to the index complete ("new type size": the same reader, its words shaped), in ms, rounds
2 to 4 of a run. The third column is the same code with a shaper that says it may shape on several threads
(`Shaper.parallel`, the desk's wrapped for the measure): what the phone gets once `AndroidText` can.

| Book | New book, before | New book, after | After, shaping on several threads | New type size, before | New type size, after |
|---|---|---|---|---|---|
| Moby-Dick (144 chapters, 1,357 pages) | 411 to 456 | 458 to 554 | 152 to 168 | 70 to 78 | 34 to 46 |
| Pride and Prejudice (65, 744) | 200 to 210 | 209 to 215 | 61 to 65 | 41 to 47 | 16 to 21 |
| Frankenstein (38, 466) | 154 to 157 | 155 to 165 | 62 to 74 | 27 to 28 | 13 to 20 |

- **A new book is bound by the shaper.** With a shaper that shapes one word at a time, while chapters bring many new
  words (one in fifty or more) one worker lays out at a time: with all six the workers only queued for it, and
  Moby-Dick took 580 to 750 ms, no faster than before. Shaping on several threads is the change that makes it fast,
  and the phone's shaper now does (`AndroidText.parallel`, 2026-11-29: a Paint and buffers for each thread, its
  tables under a lock). On the phone that was checked on one book only (the same pages as with one thread); the third
  column above is the desktop's measure of it, not the phone's.
- **Known words lay out on every worker**: a new type size or new margins twice as fast or better.
- **Turns.** The reading thread no longer lays the index out: a turn waits behind a chapter's numbers (microseconds),
  not behind a chapter's layout.
- **Memory.** The words are kept once more for the whole book (about 230 bytes a word, a few MB for a novel) while it is
  open; the workers' sessions only during a run, at most 2 MB of chapters laid out at once. With Moby-Dick indexed and
  open, the heap in use was 12.0 MB against 16.3 MB before (the reader's own session no longer holds every chapter's
  words).
- **Not measured on the phone.** The phone's benchmark's "Whole book" lines timed one `BookSession` laying chapters out
  in order, not `Reader`'s index, so they did not show this.

## A page before its chapter (2026-12-06)

A book opened at a saved place with no page index for the settings (new settings, a place from the old app), and a jump
to a chapter not yet visited, laid the whole chapter out before showing anything: on the emulator over 2 s for a book
that is one chapter of 4 MB. Now the reader shows the page first (`Reader.quickAt`: the chapter laid out from the saved
place's paragraph, found by its node, the paragraphs before it walked past without gathering their text;
`Reader.quickTo`: a jump's chapter laid out from its start to two pages past the place) and lays the chapter out in full
after. Desktop computer, desktop JVM, Java's shaper, Literata, the desk's 335 × 748 px text area at 16 px, justified;
`tools/kc.sh desk open` and `desk jump` (a new reader each run, nothing shaped), medians of three rounds, each build
alternately, in ms.

| | First page, before | First page, after | The page with its chapter laid out, before | After |
|---|---|---|---|---|
| 4 MB chapter, saved place 5% in | 193 to 213 | 30 to 40 | 193 to 213 | 200 to 320 |
| the same, 50% in | 188 to 214 | 33 to 39 | 189 to 214 | 211 to 260 |
| the same, 95% in | 197 to 216 | 37 to 40 | 197 to 216 | 206 to 223 |
| the same, first run in a new process | 418 to 783 | 103 to 191 | | |
| Jump, Pride and Prejudice, chapter 19 (first visit) | 23.0 to 25.8 | 3.9 to 4.4 | 27.9 to 31.1 | 29.9 to 33.2 |
| Jump, the small bench EPUB, chapter 15 | 4.7 to 4.8 | 1.4 to 1.5 | 8.0 to 8.3 | 8.4 to 8.9 |

Of the 4 MB first page, reading and parsing the chapter's file is about 18 to 28 ms and laying out from the place's
paragraph 7 to 15 ms (walking past the whole chapter, nothing set: 9 to 10 ms, half what gathering the text cost). The
chapter's full layout still runs on the reading thread straight after, so a turn in that time waits for it, except
the one turn forward the first page brings ready. Since 25647c5e a saved place with at most 40,000 characters before it in
its chapter (some 25 pages) is opened as a jump is, from the chapter's start, so the page shown first is the chapter's
own whatever the settings (Pride and Prejudice, chapter 10: 6.5 to 6.9 ms before, 8.9 to 9.1 after); only deeper in is
it laid out from the place's paragraph, where under other settings the chapter's own page, a few lines up, replaces it
once the chapter is laid out. `desk bench` is unchanged by it (Pride and Prejudice, chapter 19: a first visit 22.2 to
22.9 ms before, 22.3 to 23.1 after; again 1.94 to 2.00, 1.91 to 1.94); one page alone from the saved index 0.55 to 0.59
ms before, 0.49 to 0.52 after (25.2 and 22.4 in the 4 MB chapter). On the phone, the benchmark's "Jump to the biggest
chapter (first visit)" then timed the jump's first page, and the rest of the chapter on a line below.

## Kept books: 16 MB (2026-12-06)

A book closed stays open for ten minutes, two at most (`KeptBooks`, core's `KeptShelf`), so opening it again skips the
document provider and the package. An EPUB kept is a file handle and its zip's directory, some KB; an FB2 kept is its
whole file and every chapter written out, a MOBI its whole unpacked text, up to 64 MB each (`Limits`). The kept books
now hold together at most 16 MB by what each says it holds (`TextBook.heldBytes`); a book over that alone is not kept,
and an FB2 is not read ahead when its file is already larger (an FB2 holds at least its file; a MOBI's pictures stay in
its file, so its size says nothing). Measured (desktop, `heldBytes`): FB2 novels from Standard Ebooks 283 to 624 KB
(files 247 to 589 KB), MOBIs 594 and 883 KB (files 365 KB and 25 MB), Pride and Prejudice as EPUB 15 KB. Why 16: an
FB2 with its pictures as base64 holds a few MB, so two such stay kept; 16 MB beside the reader's own book, its shaped words (a
few MB) and the page view's papers and layers is well inside what a phone gives an app (256 MB on Pavel's, 192 on the
emulator); a 40 MB FB2 of pictures, opened again, is read again (it was read to be shown anyway). No speed is lost for
EPUBs, which hold KBs.

## The ink, a chapter of a whole book, and the new rows (2026-12-06)

**Which ink the budgets are for.** The table's times run to the page's text on screen. With no ink (Clean) that is the
page; with an ink, a page new on screen waits for its inked text up to this phone's own ink time (a quarter over the
middle of the shown page's last bakes in the look, plus 8 ms, 150 ms at most), shows its text clean if the ink is later
still, and the ink fades in when it comes. A bake on Pavel's phone took 52 to 140 ms by look (Libri 119's report), so an
inked page can come up to 150 ms after the budget's time, never later than the text.

**A book that is one huge chapter** (some are one file of 4 MB) shows its first page from the saved place's paragraph in
tens of milliseconds, but its chapter is laid out whole straight after on the reading thread: until that ends (some
200 to 320 ms on the desk for 4 MB, more on a phone) a turn past the one page brought ready waits, and its page numbers
come after it.

**Rows the phone's benchmark gained.** "Jump to the biggest chapter (first visit)" timed the jump's first page, and
"then the rest of that chapter" the rest. Each shaping line said how much of it was the phone's own call, timed only
while the benchmark ran, as a clock read costs a run's shaping on the emulator. After the turns, "Hold for a new page's
ink" said the hold in force. A book kept after it is closed keeps the words its reader shaped: reopened,
its chapter is laid out in about half the time (emulator, Pride and Prejudice: 226 to 307 ms before, 88 to 171 after;
the first page the same, about 70 ms).

## What the look costs

The look (`LOOK.md`) is made of soft shadows, and a soft shadow is the dearest thing an interface
can paint. It is kept from costing anything by seven rules written into the design itself
(`LOOK.md`, "Painting it fast"): nothing in the look runs every frame, one shader with no blur
pass, a screen's fixed parts painted once, a picture for the shadow under each cover on a
scrolling shelf, a press repainting one key, no blur of what lies behind, and two readings taken on
the phone (a fling through 2,000 books with no late frame; a key shown pressed in the first
frame after finger-down). The reading page itself is untouched by the look: its bars are hidden
while reading, and a page turn only moves layers, as before.

## Rules

1. **Measure, then change, then measure.** Engine and page-view changes carry before and after
   numbers in the commit message: `tools/kc.sh desk bench <epub> <chapter>` on a computer.
2. **The main thread only draws.** If a trace shows file, database, layout or decoding work on it,
   that is a bug.
3. **No allocation in hot loops.** Parsing, styling, layout and drawing reuse their buffers. An
   object per word or per glyph is a bug.
4. **Never wait for what could be ready.** The next page, the next comic page, the neighboring
   tab of the library are prepared before they are asked for.
5. **Never draw twice what did not change.** Paper is baked once per theme and size. A page's ink
   is applied once when the page is recorded.
6. **Never block a touch.** A control shows it was pressed on finger-down. Work it starts runs
   elsewhere and reports back.
7. **Stale results are dropped, not queued.** Ten fast page turns lay out one page, not ten.
8. **Decode pictures at the size shown.** Never larger.
9. **A cache has a size and an owner.** Shaped words per book, tiles by bytes, made files by
   folder size. Each is let go when the phone asks (`App.onTrimMemory`).

## The benchmark on the phone

Its pages went with the first public release (13 December 2026); what they measured stays here, with its dates, as the
record.

Settings › Benchmarks ran on books it made itself (an EPUB of a novel's length, an FB2, a MOBI,
a comic and a PDF), so every phone, a new reader's with an empty shelf too, times the same books;
the screen stays on while it runs. Each book of text: a new book's first page, a chapter jump, a
new type size, one page alone, the whole book and its page index, memory, and a search (the first
finds of a word every chapter has, cold; then a word none has, the whole book read: the table's
100 ms and 500 ms). The comic and the PDF: the first page, a turn, a zoom. Then in the reader, on
the book read last, or with none read yet on its own EPUB, opened as a book sent from another app
is (on no shelf, no reading counted, its place and page index cleared after): the turn test, ending
with memory while reading (the app's share of memory, graphics with it, after the turns with the
book open, above the same before it opened: the table's 60 MB), and the ink and paper rows. The
report said which book they read, never its title.
