# The engine

`engine` turns a book file into pages. It is pure Kotlin and all of it is ours.

## The path from bytes to a page

```
ByteSource ─▶ Zip ─▶ Decode ─▶ XmlParser ─▶ Dom ─▶ Styler ─▶ Layouter ─▶ ChapterLayout ─▶ Pager ─▶ PageBuilder ─▶ DisplayList ─▶ Pen
  the file    one     bytes     tolerant    flat    cascade    blocks,      rows and       page      one page's      glyph ids      the
              entry   to text   parser      arrays  to Style   paragraphs   segments       starts    glyphs          + positions    phone
```

One chapter is worked on at a time. Nothing above is kept for the whole book except the page
index (two numbers per page).

| Step | File | What it does | State |
|---|---|---|---|
| Read | `io/ByteSource`, `io/Zip`, `io/Decode`, `io/Paths` | Reads the file in place, one entry at a time, from any thread, each entry held to its size limit as it inflates (against zip bombs; nothing is counted across reads). A file that can no longer be read (the card taken out) is a damaged book, never a crash. Decodes UTF-8, UTF-16 and declared encodings. | Real |
| Parse | `xml/XmlParser`, `xml/Dom`, `xml/Name`, `xml/Entities` | Builds the tree as flat `IntArray`s (no object per node). Tag, attribute and class names become small numbers once. Forgives the mistakes real EPUBs make. Elements nested deeper than 256 levels (`io/Limits.NESTING`) are laid flat, so no walk over a tree overflows a thread's stack. | Real |
| | `xml/HtmlParser`, `book/Book` (`chapterTree`) | Tag soup, as the HTML standard builds it (implied `html`, `head`, `body` and `tbody`, a `p` closed by the next block, formatting elements closed out of order and opened again, text before a table put in front of it), written into the same flat tree in document order. A chapter that is not well-formed XML (or is HTML by its type, or a MOBI's) is read so, as the old app's browser fell back, so its old places count the same nodes. | Real |
| Style | `css/CssParser`, `css/Selector`, `css/StyleSheet`, `css/Styler`, `css/Style`, `css/EngineSheet` | Parses the book's CSS, matches selectors through an index by id, class and tag, cascades in the right order (engine, reader, book; then the `!important` ones) into shared `Style` objects. | Real |
| Shape | `text/Shaper`, `text/WordCache`, `text/FontBook` | Each distinct word is shaped once per font, in em units, and kept. A new type size shapes nothing. | Real |
| Break | `text/BreakFinder`, `layout/Paragraph`, `layout/TotalFit` | Finds where lines may break and chooses all of a paragraph's breaks together, as a printed book is set (total fit, `TYPESETTING.md`), with justification, hanging marks and hyphenation; first fit only for a paragraph total fit cannot set or one past 3,000 words. | Real |
| | `text/Hyphenator` | Where a word may take a hyphen, asked of the platform (the app's `Hyphens`); soft hyphens are the book's own. | Real in the engine; the phone's side stage 2a |
| Lay out | `layout/Layouter`, `layout/ChapterLayout` | Walks the tree once: blocks, margins that collapse, paragraphs, pictures and rules as boxes, list markers hung beside their items' first lines. Output is rows, segments and markers in flat arrays. | Real: blocks, text, pictures (inside lines too, and the one an SVG wraps), rules, list markers; tables (`layout/TableLayout`), floating pictures and drop caps, right-to-left text (`layout/Bidi`) |
| Paginate | `layout/Pager` | Cuts rows into pages: forced breaks, keep-with-next, at least two lines of a paragraph on each side of a cut. | Real |
| Build | `render/PageBuilder`, `render/DisplayList` | One page's glyph ids and x,y positions, grouped in runs of one font, size and color; underlines, lines through and rules as filled rectangles (`Pen.rule`). | Real |
| Open | `epub/EpubBook`, `epub/Protection` | Container, package, manifest, spine, details, cover, contents list (the nav, else the NCX, else each chapter's first heading); says "protected" for locked books. | Real |
| Conduct | `book/BookSession`, `book/Reader`, `book/Work` | The session lays out and builds. The reader keeps three pages ready, hands the first page over after laying out that page alone, drops stale work, keeps the place across a new type size, opens at a saved CFI or a contents entry's anchor, makes the page index on the background threads (`book/PageIndexer`; the reading thread only files each chapter's numbers, and a chapter that cannot be laid out costs the page numbers, not the book), selects words, outlines saved ranges, follows links, reads notes, and searches. A turn passes over a chapter that cannot be laid out (damaged, packed in a way no reader knows, nested too deep) as over an empty one, each tried once; only a file that can no longer be read at all is the book's error. The reader never stands on a chapter with no pages (an empty file, a cover drawn in SVG): it shows the nearest page after it, else before. (Focus mode, one paragraph at a time, was taken out on 2026-11-29: the old app had dropped it long before.) | Real and tested |
| Place | `place/Place`, `place/Cfi`, `place/Progress`, `layout/HitTest`, `place/Search` | Where the reader is, as an EPUB CFI; progress through the book; what is under a finger; search. | Real |
| Fonts | `text/FontBook`, `text/Woff` | A book's fonts: WOFF unpacked to the plain font the phone reads, small capitals from the font when the platform offers them (`Fonts.smallCaps`). | Real; WOFF2 not read (decided) |
| Remember | `cache/PageIndex` | Where every page starts for one book and one set of settings; saved through `MadeStore`. | Real |
| Reflow | `pages/PdfPageText`, `pages/PdfMarks`, `pages/PdfFonts`, `pages/PdfCrypt`, `reflow/PageLayout`, `reflow/ReflowWriter`, `reflow/ReflowBook`, `reflow/ScanPages` | A PDF as a `TextBook`: its words read with their places, its columns put in order, its paragraphs joined, its tables, formulas and figures kept as pictures of the page; numbered by the PDF's own pages, so no page index and nothing made ahead of the reader but a few scanned pages (`REFLOW.md`). | Real; never yet run on a phone |
| Other books | `fb2/Fb2Book`, `mobi/MobiBook`, `book/TextBooks`, `pages/Comic`, `pages/PdfOutline`, `pages/PdfScans` | FB2 and FBZ, MOBI and AZW as a `TextBook` (below); a book of text opened by its first bytes; a comic's pages in order; a PDF's contents list; which pages of a PDF are one photo and can skip the PDF engine. | FB2, MOBI real (stage 6); the rest stages 4 and 5 |

## Why it is fast

These are the ideas the speed rests on. Each was measured in the Rust prototype or the Kotlin
engine before it was kept (`PERFORMANCE.md` has the numbers).

1. **Flat arrays, no objects per node, word or glyph.** The tree, the layout and the display list
   are parallel `IntArray`s and `FloatArray`s that grow and are reused chapter after chapter.
2. **Names are numbers.** `div`, `class`, `chapter-title` are interned once per process; selector
   matching compares integers.
3. **Styles are shared.** Elements with the same computed style point at the same `Style`.
4. **Each word is shaped once.** A novel has about 20,000 distinct words and 200,000 in all. The
   shaper is asked once per distinct word per font, in em units, so the result serves every size.
5. **One page on demand.** With the page index, opening at a saved place lays out from that
   page's first paragraph and stops when the page is full. Without it, the saved place's own
   paragraph is found by its node and laid out from (a page ends where its start says, so the
   page that starts at the saved line is the chapter's own); a jump lays its chapter out from the
   start to two pages past the place. The page shows, then the chapter is laid out in full.
6. **The whole book in the background, on every core.** Chapters are independent, so the index is
   made by several workers at once (`book/PageIndexer`), each a session of its own, the words shaped
   once for all of them (`book/SharedText`). The phone's shaper shapes one word at a time, so while a
   new book's chapters bring many new words one worker lays out at a time; with the words known (a new
   type size, new margins) all of them do (`PERFORMANCE.md`).
7. **The display list is the drawing call.** It stores glyph ids and interleaved x,y exactly as
   `Canvas.drawGlyphs` takes them. Drawing copies nothing.
8. **Color 0 means "the page's text color".** A theme change repaints with no layout.

## CSS the engine reads today

Checked against the code in stage 6 (`css/CssParser`, `css/Styler`, `layout/Layouter`, `layout/TableLayout`,
`layout/Paragraph`, `render/PageBuilder`).

**Acted on:** display (none; block; list-item; table, table-row and table-cell as a table, the row groups
and the caption as blocks, columns as nothing; inline and inline-block as inline), margins and padding, font-size, font-style, font-weight, font-family with `@font-face`
(TrueType, OpenType and WOFF; not WOFF2), line-height, text-align, text-indent, color, word-spacing,
letter-spacing (after every glyph and space), text-transform, break-before and break-after (and the
`page-break-` names; left and right count as always), `@import`, `@media` (all and screen; a
landscape-only query is skipped), `@supports` (its rules are always taken), and:

- vertical-align: `sub`, `super`, `baseline`, lengths and percentages move the baseline (a raised
  word does not make its line taller); in a table cell `top`, `middle` (the default) and `bottom` place the
  cell's content in its row; elsewhere they are taken as baseline.
- position `relative` with `top` or `bottom`: moves the text up or down, as many books set their
  superscripts; nothing else of `position` is read.
- text-decoration (and text-decoration-line): `underline` and `line-through`, drawn through the
  children's text too, and `none` cannot take a parent's away, as CSS says. Overline is not drawn.
- font-variant (and font-variant-caps): `small-caps` and `all-small-caps`, the font's own small
  capitals when the platform says it has them (`Fonts.smallCaps`), else capitals at 70% of the size.
- list-style-type and the `list-style` shorthand: disc, circle, square, decimal, decimal-leading-zero,
  lower- and upper-alpha (and -latin), lower- and upper-roman, lower-greek, none; `<ol start>`, `<ol reversed>`,
  `<li value>` and a list's `type` attribute. list-style-position: outside, the marker hangs a space short of the
  item's text (on its right in right-to-left text); inside, it opens the first line. list-style-image is not read.
- width and height: on `<hr>` (a one-px rule in the text's color, centered), on pictures (their size, kept to the
  page), on tables, cells and `<col>` (the columns' widths).
- direction (and the `dir` attribute; a book in Arabic, Hebrew, Persian, Urdu and their neighbors runs right to
  left unless it says otherwise): start and end, the indent and the last line of justified text go to its side,
  and a line's words are placed by the Unicode algorithm (`java.text.Bidi`) in two levels, a run of the other
  direction kept in its own order. A word with right-to-left letters is shaped right to left.
- float and clear: a floating picture (an `<img>` or an element that holds only one) stands at its side, at most
  half the line wide unless the book sizes it, the lines beside it narrower (set by first fit) until it ends; a
  floating element of one to three letters that opens a paragraph is a drop cap, its baseline on the line it
  reaches down to; one that also holds a picture is no drop cap (its letters are set in the line, the picture on a
  row of its own), so a page laid out alone is the chapter's page. A floating block of text is laid out as a block, not floated.
- border-*-width and border-*-color (and the `border`, `border-top`…, `border-width`, `border-color` and
  `border-style` shorthands): plain lines, at most 3 px, round table cells (and the table), and above and below
  a block. A cell's background-color fills it.
- HTML's presentational attributes, before the book's rules as a browser has them: `dir`, `width`, `height`,
  `valign`, `bgcolor`, `<font size color>`, a list's `type`, and on a table `border`, `cellpadding`,
  `align="center"`, `<col span>`, `colspan` and `rowspan`. (`align` on other elements comes from the reader's sheet.)
- hyphens (and the `-webkit-` and `-epub-` names), per run of text: `auto` breaks words at the
  hyphenator's points and the book's soft hyphens, `manual` (the default) at soft hyphens only, `none`
  never.
- text-align against the reader's sheet: what the book itself centers or right-aligns (a rule of its
  own or its style attribute, or a box around it it centers) keeps that alignment when the reader's
  sheet justifies or start-aligns paragraphs with `!important`, as the old app did by marking such
  elements; the reader's other alignments (its centered titles) still win.

**Cascaded but not yet used by the layout:** break-inside, white-space (every run of white space
is folded into one space), orphans, widows, background-color (but in a table cell), border-left and
border-right of a block.

**Parsed only, not cascaded:** max-width, writing-mode (vertical text is set in horizontal lines, decided).

**Never matched:** `::before`, `::after`, `::first-line`, `::first-letter`, `:hover` and any
pseudo-class the selector does not know.

**Libri's way of setting a book** (`LayoutSpec.libriSetting`, on for every book in the reader; off, the book's way, for the desk and the tests).
Read by the engine, never written into the book's tree:
- A chapter that begins with a heading, or with a number line and a heading under it, or two headings, opens a
  sixth of the page down (an empty row above it), the book's blank lines and margins round it unused; its first
  paragraph two of its lines under it, not set in, with its drop cap.
- Headings at most 1.6, 1.35 and 1.15 times the reader's text (h1, h2, smaller), and anything in them
  (`Style.sizeCap`); one of two lines or more balanced: the narrowest width that keeps its lines.
- Quotes, figures and lists set in by 1.6 em (`EngineSheet.LIBRI`); all of a block's indents never more than a
  quarter of the text's width (not in tables).
- A rule, and a paragraph of only asterisks, dots or a dinkus, are one scene break: a dinkus (* * *) of the font's own
  asterisk, three in a line of its own (`ChapterLayout.SCENE`), a line of space each side, the paragraph after it not
  set in; never a page's first row (the pager starts the page after it) and not drawn as a page's last.

## Places

A place while a book is open is `Place(chapter, node, offset)`: node numbers of the chapter's tree,
which rise in document order. What is saved is its CFI (`place/Cfi`), written from the EPUB CFI
specification's grammar and counted as a browser's tree has it, because that is what the old app's
CFIs count: child elements are 2, 4, 6…, the runs of text between them 1, 3, 5…; a comment does not
split a run; a CR LF is one char; the steps after `!` start at the root element, so `/4` is the body.
The package step `/6/N` names the N/2-th itemref of the spine, counting the ones whose file is
missing (`TextBook.spineStep`); an itemref's id, when a CFI asserts one, wins over its number.

Reading is forgiving: an element whose id a step asserts is found by its id when the number no longer
leads to it; a number past the last child goes to the last child; an offset past its text goes to the
text's end. A place in nothing that is drawn (white space between blocks, an element's start) belongs
to the row that follows it. Range CFIs (`epubcfi(P,S,E)`) are read as their start, or as both ends;
text assertions, side bias and time and spatial offsets are skipped. Writing gives the ids of the
elements on the way as assertions, as the old app's CFIs had them.

## FB2 and MOBI

Both are read as a `TextBook` of XHTML or HTML chapters, made so the old app's saved places (CFIs counted in the
documents foliate-js made of them) open on the same words:

- **FB2** (`fb2/Fb2Book`, FBZ the same in a zip): each child of the first `<body>` (a section, its title, an epigraph,
  a picture) is a chapter, each further body (the notes) one chapter outside the reading order, as the old app had
  them. A chapter is written once, when the book opens, as `<html><head><link/>…</head><body>` + its element +
  `</body></html>`, FB2's tags as the same HTML tags (a section a `section`, a title a `header` of `h1`s, a poem a
  `blockquote`, a stanza a `p` of its lines and `<br>`s, `emphasis` an `em`, a note's link `epub:type="noteref"`),
  the text as it stands in the file. Beyond the old app: a poem's title and a section's annotation are shown, the
  contents list goes as deep as the sections do, and the book's own `<stylesheet>` is read (its type selectors as
  class selectors: each element keeps its FB2 tag as a class). Pictures (`<binary>`, base64) are kept as text and
  decoded when a page needs one. Its look before the reader's settings is `Fb2Book.CSS`.
- **MOBI and AZW** (`mobi/MobiBook`, `mobi/Compression`, `mobi/MobiMarkup`): the Palm database, PalmDOC and
  Huffman/CDIC compression with trailing entries cut, the MOBI header and EXTH (title, authors, language, cover).
  Chapters are the text cut at each `<mbp:pagebreak>`; an empty `<a id="fileposN">` goes before every byte a
  `filepos` link points to, before decoding, as the old app did; then the text is read as tag soup. `filepos` links
  get an `href` to their chapter, `recindex` pictures a `src`, a paragraph's `width` and `height` a first-line indent
  and space above. The contents list is the guide's table of contents, set in as its page sets it in; with none, each
  chapter's first heading. A KF8-only book (AZW3) is refused with BookError Unsupported; a file that carries both is
  read from its MOBI part.

## Marks

Selection, highlights, links, notes and search (stage 3), all through `book/Reader`.

- **Points** are px from the page's text area's top left, as the display list has them. Hit testing
  (`layout/HitTest`) walks the page's rows and segments exactly as `PageBuilder` places them, and
  places a caret inside a word from each char's advance; the two must stay in step.
- **A word** is letters and digits of any script with their marks (so ș ț ă â î, comma or cedilla,
  composed or not), soft hyphens and joiners; a hyphen or apostrophe between two letters joins them
  ("într-o", "dă-mi", "don't"). A word may run over two rows (a line broken after "într-"), never past
  a space, a `<br>` or its paragraph. A long press counts only within 8 px of the word.
- **A handle** moves its end letter by letter to the caret nearest the finger, as the old app's did.
- **Rectangles** are one per row, the row's full height, from the first char's left edge to the last
  one's right edge; a highlight is its range CFI, so the old app's highlights come back as they were.
- **A link** is the `<a href>` around a segment's text node, found through the tree; a tap within
  10 px of a link takes it. A note's mark is told as the old app told it (noteref types and roles, a
  raised or `<sup>` mark, a plain mark like `[3]` or `*`); its note is the block around the target's
  id, as plain text, links back left out. A link with a scheme leaves the book.
- **Search** (`place/Search`) reads each chapter's tree on a background thread with names of its own,
  nothing laid out. Case and accents never count (as the old app's collator at base strength); a
  typed ' finds ’; a find may cross inline elements, never blocks. At most 1000 hits are made, all
  finds counted. Measured: the whole of a 0.8 MB novel (65 chapters) in 70 ms cold, 20 to 35 ms warm,
  on a desktop (`tools/kc.sh desk search book.epub words`).

## What is still to write, by stage

- **Stage 2:** the phone's shaper and pen (`AndroidPen` draws `Pen.rule` for underlines and rules;
  `AndroidText` may answer `Fonts.smallCaps` for fonts with small capitals of their own).
- **Stage 6, done:** tag soup, FB2 and FBZ, MOBI and AZW, tables, floating pictures, drop caps, right-to-left
  text (`java.text.Bidi` for the order, the shaper for the shapes), borders as lines, cell backgrounds, SVG that only
  wraps a picture, a book's scrambled fonts (`epub/FontKeys`). **Left:** a block's background and its side borders
  (they would cross pages: rows have no frame), a floating block of text (laid out as a block), the HTML standard's
  rarer entity names (HTML 4's and the common ones are in), a MOBI's NCX index (its guide's table of contents is read,
  as the old app read it), SVG drawn for itself.

## What the engine will not do

- WOFF2 fonts inside a book (decided): the book shows in the reader's font. WOFF (the older kind)
  is unpacked with `java.util.zip` and works.
- Locked (DRM) books: it says so and stops.
- JavaScript in books, audio and video in books, MathML.
- AZW3 (decided): the app says the format is not read and suggests converting to EPUB. MOBI and
  AZW are read (stage 6; "Also mobi stays in").
- Fixed-layout EPUBs (decided): the book still opens, as ordinary flowing pages with its pictures,
  and the app says once that its fixed layout is not kept.
- Vertical text (decided): a vertical book is set in horizontal lines.
- Manga and comics packed as picture-only EPUBs are not opened as comics, for now (decided
  2026-11-28: apps made for manga, such as Mihon, do that better). They open like any other
  fixed-layout EPUB.

## Odd books

Real EPUBs break rules. The engine already forgives: wrong case in file names, percent-encoded and
NFC/NFD names, missing `mimetype`, a byte-order mark, HTML entities in XHTML, unclosed `<br>` and
`<img>`, CSS that never closes a brace, and encodings other than UTF-8. Every new oddity found gets
a test in `engine/src/test` that builds the odd book in code.

And it survives books built to break it (`RobustnessTest`): a chapter of 10,000 nested `<div>`s, closed or never
(laid flat past 256 levels, read in time), tables nested two dozen deep (each measured once, not once more per
level), a chapter in a compression no reader knows (it costs the page numbers only), a file taken away while the
book is open (a damaged book, never a crash), a paragraph that is only a `<br>` (MOBI's way between paragraphs).
