# Libri on an e-reader

What Libri does for an e-ink screen, as built in Part 6 of the work after the reviews of 2026-12-04. The e-readers that
can install Libri run Android 15 or newer: the newest black-and-white and color ones, 6 to 10 inches. An e-ink panel
shows 16 grays (only black and white in its fast modes), paints slowly and leaves a ghost of anything that fades or
moves. Libri was judged on the emulator through a dev page that showed it as e-ink (gone with the first public
release); no e-reader has run it yet.

## The one switch: Settings › Screen › E-ink

`AppSettings.stillScreen`, read in the kit as `Tokens.still`. `Tokens.calm` is true when it is on or when Android's own
animations are off; `Tokens.ms(duration)` is 0 then, and every animation asks one of the two.

With E-ink on:
- Nothing fades, slides, glides or springs: screens, sheets, the drawer, toasts, the Day and Night change, a book's
  opening, the paper's and the ink's fade-in, menus, the scroll bar, the rating stars.
- Pages turn with no animation, in books, PDFs and comics, whatever Settings › Navigation says.
- Scrolled text, scrolled PDF and comic pages and the shelf do not follow the finger: a drag, when it ends, moves them a
  screenful (most of one for the shelf). A zoomed page still pans under the finger.
- A page is shown once, complete: a turn waits for the next page's ink, or for a PDF's or comic's picture (4 s at most).
- By day the app's surface is white, quieter text is drawn in the text's color, there is no grain and no dim under a
  sheet. The reading bar has no Light key (an e-reader has its own front light; the night light's warmth cannot show).
- Turning it on sets the day page to Clean ink on a plain white page at full strength, puts the day page on, and turns
  Keep screen on off. Each can be changed again.
- The player shows its place and times every 15 seconds while it plays (at once on a pause, a skip, a new file or
  speed), a held skip once a second, and no game behind the cover.
- No words under 12 sp in the kit's labels and drawn words.

## Keys

Page Down and Space turn on, Page Up and Shift+Space back, the D-pad's right and left by their side (a right-to-left
book the other way), always, beside the volume keys; Settings › Navigation says which volume key goes forward. A key is
given back to Android while a sheet or the drawer is open, and while a selection or a picture is up. With E-ink on, the
same keys move the shelf a screenful. Libri asks the panel for no refresh: no vendor library, no hidden calls.

## PDFs and comics

- View › Contrast › More: the paper's gray to white and the print's to black (a levels matrix on the paint the pages
  are drawn with), kept for every PDF and comic.
- The zoom is kept from page to page, from the page's top.
- View › Fit page to › Screen shows the whole page (a wide page no longer runs off the sides).
- The look-ahead asks for no more pictures than the cache holds.
- Search starts at the page shown and wraps.
- Not done yet: crop margins, page labels, links from the engine's own reader, mixed page sizes on a first open, long
  pages' sharpness at 1×, protected PDFs, the rest of PD9 (the reviews of 2026-12-04, notes file 4).

## Waiting for a choice

- What 16 grays lose: a key that is on, chosen and not chosen, disabled, and the highlight colors, each as today and two
  proposals, shown on a dev page before the first public release. Nothing changes until one is chosen.
- Ink for e-ink: the paper felt and not drawn, hard letters (each pixel inked or bare), no bleed, dent, carved edge or
  hairline, the weight a little up, by day pure black. Tried as a dev switch before the first public release, and taken
  out with it.

## Wide screens

A 10-inch reader is about 990 dp wide. Sheets, settings pages and the Stats page keep a column of 600 dp, centered
(kit `Widest`); a book's text keeps one of 720 dp, as the old app did. The Columns switch in Aa lays out nothing in the
native reader (a question for Pavel: a two-page spread in landscape, or no switch).

## Words under 12 sp, by design (held at 12 with E-ink where they go through the kit)

`Tokens.TINY` (11): a well's name (Numbers), the stars' and letters' marks in Stats, Stats' small labels, the shelf's
cell tags (BookCell, AudioCell: set straight on their view, so not held). 10: a labeled key's word (Widgets), the
selection bar's place. 9: the player's small numbers.

## Not done

- A touch target of 48 dp with the drawn shape left at 44: `Tokens.TOUCH` is the drawn height in 51 places of the kit.
- ML Kit's translation without Google's services is not settled; the dictionary is online only.
