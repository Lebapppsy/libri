# Book-quality line breaking

Pavel asked for this on 2026-11-28, first among the bigger ideas. It is the one thing owning the
engine lets Libri do that a web view never could, and nobody on Android does it well. It is the only
way Libri sets lines: there is no setting for it (decided 2026-11-28, "Remove the simple way").

## What it is

A browser fills each line as full as it will go and moves on (first fit). A printed book is set
differently: all the breaks of a paragraph are chosen together, so that no line is much looser or
tighter than its neighbors. That is why a book's justified text has even spacing and a browser's
has gaps. The idea was published by Knuth and Plass in 1981. We take the idea and write our own
code, as with everything else.

## Where it goes

`engine/layout/TotalFit.kt` is the breaker, **total fit**: pure arithmetic over a paragraph's break
candidates. `engine/layout/Paragraph.kt` gathers the paragraph, cuts it into words, lists the
candidates (the places a line may end, with the paragraph's running width, stretch and shrink at
each, and hyphenation points), runs total fit and makes the rows; first fit stays beside it there as
the fallback. Nothing above or below changes: the pager, the page index, the quick first page and
hit testing all work on rows as before. A word broken at a hyphen becomes two segments; the first
draws the added hyphen and its row has the flag `ChapterLayout.HYPHEN`.

## The model

- **Boxes** are words. **Glue** is a space: its natural width, how far it may stretch (half its
  width) and shrink (a third). **Penalties** are places a line may end at a cost: a hyphen (added by
  hyphenation, or the word's own, as in "well-") costs 50, and the end of the paragraph and a `<br>`
  are free and forced.
- A line's **ratio** says how much its glue must stretch (above 0) or shrink (below 0) to fill the
  measure. A ratio below -1 is not allowed, but for a line that is one word wider than the measure,
  which is set anyway. Its **badness** is 100 times the cube of the ratio.
- A line's **demerits** are (1 + badness + penalty) squared. Added to them: 3,000 when two lines
  in a row end in a hyphen, and 100 when a line's looseness class (tight, fair, loose, very
  loose) is two or more away from the line before.
- The breaks chosen are the ones with the fewest demerits in total, found in one pass over the
  paragraph that keeps a list of the break points still worth extending. The list stays in the
  order the lines start, so the pass stops looking along it at the first line too loose to take: a
  candidate costs about as much as the lines that could end at it. A way into a break dearer by more
  than a class jump than another with no more hyphens in a row is dropped, as it can never win.
- **Three tries.** First with no hyphens and a ratio limit of 1. Then, when the paragraph has
  hyphenation points, with hyphens allowed, limit 1. Then with 1.5 em of extra stretch on every line
  and a limit of 1.5 (2 when the paragraph has no hyphenation points). A paragraph that still fails,
  or one longer than 3,000 words, is set by first fit (with hyphens and hanging marks). On a phone's
  narrow line the first two tries often fail: a line of six spaces stretches by 12 px, and a long
  word can leave 50 free; so the third sets most justified paragraphs, and its limit is what keeps
  it quick.
- **Never more than two hyphens in a row**, as a rule, not a cost: the pass keeps a separate way
  into each break for each count of hyphens in a row. The one exception is a word too long for two
  lines, whose middle lines can end no other way.
- **The last line** is set at its natural width. A last line of one word narrower than a fifth of
  the measure costs 2,000, and one that holds the end of a broken word 3,000, so the breaker pulls
  more down to it when it can.
- **Text that is not justified** (left, right or centered) uses the same pass with glue that does
  not stretch: each line has 3 em of room at its ragged edge instead. It evens out the ragged edge
  and avoids hyphens.

## In the same stage

- **Hanging punctuation.** A mark at the end of a justified or right-aligned line sits partly in the
  margin, so the edge of the text looks straight: half the width of a hyphen (added or the word's
  own), comma, full stop or closing quote (’ ” ' " » ›), a quarter of a colon or semicolon.
- **Hyphenation moves up from stage 6**, because total fit needs it to do its best work. The text
  is hyphenated as its CSS `hyphens` says: `auto` (the reader's Hyphenation setting writes it) uses
  the book's soft hyphens and the hyphenator's points, `manual` (the CSS default) the soft hyphens
  alone, `none` nothing. The engine asks `text/Hyphenator` only for words of five letters or more,
  letters alone, keeps the answer for the session, and keeps two letters before a hyphen and three
  after. On the phone the hyphenator is `app/platform/Hyphens`, starting with the phone test it
  describes; on the desk and in tests there is none, or a test double.
- **Reader's justified text against the book's centering.** The reader's sheet justifies paragraphs
  with `!important`; a paragraph the book itself centers or right-aligns (by a rule of its own or
  its style attribute), or one inside a box it centers, keeps its alignment, as the old app did by
  marking such elements (`css/Styler`, `Style.keepAlign`).

## What must hold

- **Speed.** Line breaking for a chapter takes no more than twice what first fit takes, measured
  with `tools/kc.sh desk bench`, which times both on the same session (`PERFORMANCE.md` has the
  numbers). Page turns and the quick first page keep their budgets.
- **The same input gives the same breaks**, every time, on every thread. `LAYOUT_VERSION` in
  `LayoutSpec` went up (to 3), so saved page starts are made again.
- **Tests, with books built in code** (`TypesettingTest`): a paragraph where first fit leaves one
  very loose line and total fit does not; never more than two hyphens in a row; a word wider than
  the line still gets set; a 5,000-word paragraph falls back to first fit; the breaks are the same
  on a second run, in a new session, and on a page laid out alone.

## How it is judged

By Pavel's eye: he reads books with it on his phone. The stage is done when he says it looks like a
printed page. Worth his look: justified lines whose spaces are closed up to the limit (a third of a
space), and the hyphens the phone's hyphenator gives in English, Romanian, German and French.
