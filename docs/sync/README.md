# Reading and listening at one place

A book of text paired with its audiobook: from a page of the book, Libri goes to the second of the audiobook where that
page is read; from the audiobook, to the page it is reading. Everything is worked out on the phone. Nothing is sent.

## How a place is found

The phone's own offline text-to-speech voice reads a stretch of the book round the place asked for, into memory. The
audiobook's sound round the second guessed for it is decoded. Both become features: 16 kHz mono, a frame every 20 ms,
nine numbers a frame (cepstral coefficients from 20 mel bands up to 3.8 kHz). Windows of the audiobook 30 seconds long,
10 seconds apart, are laid over the voice's reading by dynamic time warping, a cheap first look and then the six best
laid in full. A place is believed only when its window fits under **2.80**; otherwise Libri says it couldn't find the
place. A place found far from its guess, alone, is not believed: another window must agree.

Pairing a book with its audiobook looks for five places spread through the two and keeps the pair once three are found
in order. At the first place found, up to three of the phone's other offline voices for the language read the same
minute, and the pairing goes on with the voice that fits the narrator best; the pair keeps that voice for its jumps.
Where the audiobook's chapters (its chapter marks, or its files) lie over the book's sections and that laying is
trusted, they aim the guesses. Otherwise a guess is the share of the book's body: the front matter a narrator does not
read (a cover, a title page, a contents, a dedication: files marked so by the book, or short ones before the first
chapter) is taken off, and the first place is looked for at 10% first, where that guess is surest, then outward from
there (docs/reviews/2026-12-14/TRIAL-guesses.md). A search starts three minutes each side of its guess and goes at most
fifteen (forty-five once, at pairing, while nothing is known yet). A pairing stops after three minutes, keeping what it
found; the next try goes on from there.

The voice and the decoder run only while a pairing or a jump is under way. Nothing is read ahead in the background.

## The numbers do not change without a new trial

Every number that believes a place (the bar, the window and its step, the nine numbers a frame, the laying, the
agreeing windows, the widths of the search) is the trial's, measured on four pairs of a book and its audiobook. None is
changed without a new trial on pairs like those. A change to which second is looked at, how wide, or in what order is
made in the reference first and run on the pairs before the port follows.

## The reference, and how the port is checked

`reference/` holds the method as it was tried, in Python and C: `voice.py` (the features and the laying, with espeak-ng
standing in for the phone's voice), `dtw.c` (the laying's inner loop), `phone_search.py` (the search exactly as the
phone does it), `real.py` (a book's sentences in reading order, and the characters of its front matter), and two
checks with their expected output.
`search_check.py`'s `ear` mode, from a way of pairing by ear tried and dropped on 2026-12-13, is kept as a record; its
output is not here.

espeak-ng reads a sentence a little differently depending on what it read before it, so a trial's pairing repeats
exactly only when the voice is asked for the same sentences in the same order, and a place more or fewer on a pair whose
fits stand at the bar can come from that alone (docs/reviews/2026-12-14/TRIAL-pace.md). Judge a change on such a pair
by many places found from good guesses, not by one pairing.

The Kotlin port (`core/sync`: Features, Laying, Search, Chapters, SyncFront, SyncText; the voice, the sound and the book's
front matter in `app/audio`) is
held to it by tests made in code, with no book and no sound file:

- `SyncPortTest`: `port_check.py`'s features and one laying, to its printed numbers.
- `SyncSearchTest`: `search_check.py`'s made book of 1,500 sentences and its audiobook: the pairing, the jumps both
  ways, the wrong book refused, the front matter.
- `SyncNumbersTest`: every number that believes a place, read from the Kotlin sources and from the reference, the same.

## What it cannot do

- Music or sound effects over the narrator: the voice's reading has none, and the windows do not fit. Libri says it
  couldn't find the place. A trial of ways round it found none that held.
- An audiobook that is not the book's text read as written: an abridged reading, another translation or edition.
- A language with no offline voice on the phone. Libri downloads no voice data; one is installed from Android's own
  settings.
- Find a place in a stretch it has not decoded and read: each jump costs some seconds, and a pairing up to three
  minutes.
