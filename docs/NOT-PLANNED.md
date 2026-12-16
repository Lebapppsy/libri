# Not planned

What was decided against, each with the date it was decided. An issue asking for one of these is answered with this
page. A decision can change, but only by its author, and then here first.

## Formats

- AZW3, fixed-layout EPUBs and vertical text are not read (2026-11-28). A MOBI that carries a KF8 copy is read from its
  older copy.
- WOFF2 fonts inside books are not read (2026-11-28).
- RAR archives and CB7 are not read; a CBR that is really a ZIP is (2026-11-27, 2026-12-11).
- Manga EPUBs are not shown as comics, for now (2026-11-28).
- No PDF engine of Libri's own for drawing: a PDF's pages are drawn by Android's (2026-11-28). Its text is read by
  Libri's own code, to reflow it (`REFLOW.md`, 2026-12-16).
- A reflowed PDF's tables are pictures: their cells are not typeset (2026-12-16).
- No dictionary files (StarDict and the like): a word is looked up in Wiktionary or Dexonline (2026-11-28).

## Reading

- No notes on highlights. Highlights and bookmarks only (2026-11-28).
- No printed page numbers from the book (2026-12-04, 2026-12-06).
- No old-style figures (2026-12-04).
- No hanging punctuation: no mark hangs into a margin (2026-12-07).
- No picture of the last page shown while a book opens ("Instant Continue") (2026-12-07).
- No reading aloud of a book by the phone's voice (2026-12-04).

## The library

- No editing of a book's or an audiobook's details, no choosing its cover, no deleting its file from the phone
  (2026-12-06).
- No sync between devices (2026-12-04).

## Audiobooks, and reading and listening at one place

- No skipping of silence (2026-12-04).
- No cover on the lock screen (2026-12-04).
- No place given as "about here": a jump lands on a sentence or says it couldn't find the place (2026-12-06,
  2026-12-11).
- Nothing read ahead in the background for it: the voice and the sound are read only while a pairing or a jump runs
  (2026-12-11).
- No pairing by ear: no speech recognition and no microphone (2026-12-06, 2026-12-13).
- No voice data downloaded by Libri: an offline voice is installed from Android's own settings (2026-12-11).

## The app

- Android 15 or newer only; no phones before it (2026-12-04). Android only: no other systems (2026-11-28).
- No account, no ads, no tracking, no analytics, no crash reporting. The network is used for four things only, said in
  About › Privacy (2026-11-28, 2026-12-06).
- No update downloaded or installed by Libri: Check for updates says when a new one is out, and the browser fetches it
  (2026-12-06).
- No dependency but Media3 and ML Kit (2026-11-28).
