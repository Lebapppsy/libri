# Reflow

A PDF read as a book: its columns one after the other in a single column of the reader's own type, its tables,
formulas and figures kept as pictures where they stood, its page numbers and running heads left out. All of it on the
phone. Nothing is sent anywhere.

A PDF opens reflowed. The reader's menu has "Show the PDF's pages" for the pages as they were printed, and the pages'
menu has "Reflow the text" to come back; each lands on the page the other was showing. The choice is kept per book
(`shared/PdfMode`).

## The one rule

**Text is reflowed only when it is plainly prose. Whatever is in doubt is kept as a picture.**

A picture of a table can be read. A table set as a paragraph cannot. So every step below leans the same way: a row
that might be a formula is a formula, a block between rules with cells in it is a table, and a page whose words cannot
be trusted is recognized from its picture.

## How it is made

| Step | Code | What it does |
|---|---|---|
| Read | `pages/PdfObjects`, `pages/PdfCrypt` | The file's objects: Flate, LZW, ASCII85, ASCIIHex and RunLength streams, PNG and TIFF predictors, object streams, and the standard protection opened with the empty password (RC4, AES-128, AES-256), which is what a "printing only" PDF has. A PDF that needs a real password is shown as pages by Android's engine, as before. |
| Fonts | `pages/PdfFonts`, `pages/PdfGlyphs` | Each font's codes as text and widths: Type 1, TrueType, Type 3 and composite fonts, their encodings and `Differences`, `ToUnicode` maps, the encoding built into a Type 1 or CFF font file, the standard fourteen's widths. A glyph with no name anyone can read becomes a small picture in its line. |
| Marks | `pages/PdfMarks` | The page's content run once: every glyph with its box, every filled or stroked path and every image as a box. No pixels are made. |
| Lines | `pages/PdfPageText` | Glyphs into pieces of lines with their size, baseline and look (bold, italic, mono, math, raised, lowered). Ligatures become letters, TeX's accents join their letters, glyphs printed twice for boldness are read once. TeX's large symbols (a sum, a root), which are set from their tops, are put on the line they belong to. What is stacked in a line (a fraction, a root with its bar) is one small picture standing in its place. |
| Layout | `reflow/PageLayout` | Figures from the page's ink; tables from their rules; columns cut at white strips; rows; each row called prose, heading, formula, table or odd; paragraphs from indents and gaps; captions, footnotes, lists; a figure's own words that stand outside its drawing (an axis's name) taken into its picture; words cut at a line's end joined (a compound keeps its hyphen when the book writes it with one elsewhere); page numbers and running heads found by comparing a page with its neighbors. |
| Write | `reflow/ReflowWriter` | The blocks as XHTML. A picture is `crop/p{page}_{left}_{top}_{right}_{bottom}_{width}.png`, sized in ems so a formula stays the size of the text around it; its number goes under it. A paragraph that runs over a page's end, or a column's, is one paragraph. |
| Book | `reflow/ReflowBook` | A `TextBook`: chapters are runs of pages (the whole PDF when it is short, else eight pages, else one for a scan), made when the reader comes to them and kept by `MadeStore`. The book's page numbers are the PDF's own (`TextBook.ownPages`), so no page index is made: nothing of a PDF is read, laid out or recognized before it is wanted. From there the reader is the one every book has: the typesetter, the themes, ink and paper, search, highlights, the contents list from the PDF's outline. |
| Scans | `reflow/ScanPages`, `platform/PdfReflow` | A page with no words in it, or with words that cannot be trusted, is drawn and read by ML Kit's text recognition (its Latin model, shipped in the app). Its lines go through the same layout. What is ink and not text is a figure. A scan that carries its own text layer is used as it is, moved onto the ink where the two do not agree. |
| Pictures | `platform/PdfReflow`, `platform/Pictures` | A table, formula or figure is drawn by Android's renderer straight into a bitmap of the size the page shows it, on the pictures' thread, and only when a page shows it. Tapped, it opens in the picture viewer drawn again at two and a half times the screen, so small print can be pinched open. |

The engine's part is pure Kotlin and knows nothing of Android: `ReflowPlatform` is the three things it asks of the
phone (a picture of a part of a page, a page's recognized words, a page in gray). The desk has the same three from
`pdftoppm` and `tesseract`, so a PDF can be reflowed and looked at on a computer:

```
tools/kc.sh desk pdfpages paper.pdf out 0    chapter 0 of the reflowed book, its pages as PNGs in out/
tools/kc.sh desk pdfreflow paper.pdf 0       chapter 0 as the XHTML the engine is given
tools/kc.sh desk pdflayout paper.pdf 3       page 3's rows and what each was called
tools/kc.sh desk pdftext paper.pdf 3         page 3's lines with their places
tools/kc.sh desk pdfpicture photo.jpg out.pdf   a picture as the PDF the phone makes of it
tools/kc.sh desk pdfbook paper.pdf           the whole book reflowed and laid out: chapters, pages, times
```

## What is text and what is a heading

A heading is told by its size, and that went wrong in two ways that each left a screen holding a single line (the
typesetter keeps a heading with what follows it, so a heading as long as a chapter could be cut nowhere):

- **A book set in two sizes.** A book of sessions or interviews tells its story in one size and sets what was said in
  another, smaller and more of it. The commonest size was the small one, so the telling was all headings. Now the
  largest size that carries text is found too (`ReflowStats.text`: a good share of the letters, in lines that stand one
  under another as a paragraph's do), and a heading by size is larger than that. Where the few pages looked at missed
  it, lines enough of one large size are text all the same (`largeText`).
- **A scan saved large.** A page read from its picture has no type's size, only its lines' heights, in whatever scale the
  file gives its pages (a scanner app may make a dot of the picture a point). Those were measured against ten points,
  the size of a book's text, so a scan saved large was all headings. Now a recognized page is measured against its own
  lines and its neighbors'.

And whatever a book says, the page cutter (`Pager`, Libri's own since 101) does not take a run kept with what follows
over the page when it is longer than half a page or fills the page: it is cut where the page ends.

With that: lines that hang (a speaker's turn starting at the edge and going on set in, an index's entry) are told from
where their lines were broken; a line ended with room to spare is a line of its own (a table of contents, an address);
a paragraph's last line of figures alone ("2007).") is text and no picture.

## Paper mode

A scientific paper read for what it says. A reflowed PDF's menu has "Turn on paper mode"; the choice is kept for that
PDF, and the book opens again at the page it was on. In paper mode (`reflow/PaperClean`) these are left out:

- **The list of references**, from its heading on, over as many pages as it takes, until something to read starts
  again (an appendix, the acknowledgments, a paragraph of prose).
- **The marks that point into it**: "[12]", "[3, 5-7]", "(Smith et al., 2020; Lee 2019)". A bracket its sentence needs
  stays ("as shown in [12]", "[12] proposes"), and so does a year alone ("Smith (2020) found").
- **The publisher's lines on the first two pages**: permission and copyright notices, DOI and ISBN lines, dates received
  and accepted, addresses for correspondence and e-mail, the meeting's name and place, "Preprint. Under review."
- **A running line at a page's head or foot** that its neighbors did not give away (page numbers and running heads that
  repeat are left out of every reflowed PDF, paper mode or not).
- **A margin's line numbers**, as a manuscript for review has them.

Columns become one in every reflowed PDF; headings, the abstract, figures, tables, formulas and captions stay.

Each page is cleaned by itself, from what is on it: a page that starts with entries of a list of references is inside
one. So nothing before a page is read to clean it, a jump into a paper costs what a page costs, and a scanned paper is
cleaned as its pages are recognized. A chapter made in paper mode is kept under its own name, beside the same chapter
read whole.

What it does not do: a raised number as a citation mark (as Nature prints them) stays, since an exponent looks the
same; a highlight or a bookmark made in one mode is not carried to the other (its place is in that mode's text); and
nothing is written out as a file.

## Scans are read near the reader, never whole

Recognizing a page is the one costly thing reflow does (the phone's processor at work for about a second), so it is
rationed (`ReflowBook.near`):

- Opening a scanned book recognizes nothing by itself. The page the reader is on is recognized when it is shown.
- From where the book is opened, the next tenth of its pages is read ahead; after that, a twentieth each side of where
  the reader is. At least 4 pages, at most 40, whatever the book's length.
- One page at a time, the nearest first, on the app's lowest thread (`Threads.scans`), with a breath after each page.
- Not at all while the book is off the screen, after it is closed, or while Android's battery saver is on: a page is
  then recognized when the reader comes to it.
- A recognized page is kept on disk (a few kilobytes), so nothing is recognized twice. A page whose recognizing failed,
  or was cut short by the book closing, is not kept: it is tried again the next time.
- Search and the list of pictures pass over pages not recognized yet; the search says so under its count.

## Pictures

A photo of a page or a screenshot, sent by another app's Share or picked with Add > "Add a picture of text", opens with
its text reflowed (`platform/PictureBooks`). It is made into a PDF whose pages are the picture (`pages/PicturePdf`), and
from there it is a scan like any other: recognized on the phone when it is shown, kept, and "Show the picture" has it as
it was. One shared is read without being added, as a shared book is ("Add to shelf" in its menu keeps it); one picked is
put on the shelf. The shelf's PDFs are in the app's own files and go with their book.

Once, as it comes in: it is turned as its camera noted, made no larger than reading uses (3,200 px), and straightened when
its lines lean, up to twelve degrees (`PhotoPages.lean`). A long screenshot is cut into pages between paragraphs.

As it is read (`PhotoPages`, only for these PDFs): ink is told from the paper round it, so a shadow is no figure; light
words on a dark screen are words; the desk round the paper and a screenshot's status bar are left out. A picture with no
text in it is shown whole.

Not done: a page photographed sideways with no note of it from the camera is not turned, a curved page is not flattened,
and handwriting is not read. Several pictures shared at once are not taken; each is a book of its own.

## What it does not do

- A table's cells are not typeset: the table is a picture, no wider than the page. A wide table's print is small;
  "Show the PDF's pages" has it at full size.
- Formulas inside a sentence are read as text when their glyphs have names; fractions and roots among them are small
  pictures. This is worked out from how TeX sets mathematics; a formula set by another program may still read oddly.
- Recognized text has recognized text's mistakes. Only Latin script is recognized.
- Right-to-left and vertical text are not reflowed.
- A scanned page is recognized once and then kept. How long a page takes on a phone has not been measured yet. A
  jump far into a scanned book waits for that one page.
- A reflowed PDF's page numbers are the PDF's pages, not screens: several screens share a number.
- A PDF with no outline gets a contents list of page ranges.

## Checked how

`ReflowTest` builds its PDFs in code: words and their places, two columns in order, a word cut at a line's end, a
numbered formula, a ruled table, running heads, chapters that lose no word, a page's place and back, a picture's name
and size, recognized lines, a protected file, a fraction in a line, an index under an exponent, a hanging sum, a
figure's label, text set larger than most of a book's, a speaker's turns, a list of chapters, a scan saved large, the
reader counting the PDF's own pages and making only the chapter it is in, and the rationing of
scans (what is read on opening, on a jump, on a page turn; what is kept and what is not; a search that reads nothing). On a computer, twenty-two papers (two columns, Type 1, Type 3 and
composite fonts, scans with and without a text layer) agreed with `pdftotext` on 91 to 100 words in a hundred, and
their reflowed pages were looked at one by one.

## Getting an APK

Every push to the fork builds one (`.github/workflows/apk.yml`): Actions > APK > the newest run > Artifacts >
`libri-apk`. `app-shrunk.apk` is the fast one. On a computer with a JDK 21 and the Android SDK:
`./gradlew :app:assembleShrunk`, then `app/build/outputs/apk/shrunk/app-shrunk.apk`.
