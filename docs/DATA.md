# Data

## What is kept, and where

| What | Where | Notes |
|---|---|---|
| Library records | SQLite, one table per store | JSON text under a key. Same stores and keys as the old app. |
| Covers | Files, `files/covers/<id>.jpg` | Made once when a book is added. Not in the database. |
| Made files | `cache/made/<kind>/<key>` | Page indexes and the like. The phone may clear them. |
| The player's position | A small file owned by the service | So it survives without the screens. |
| Backups | `files/backup/` and wherever the reader saves one | `library.json` plus covers. |
| The Sync log | `files/sync-log.txt` | The Sync log (Report a problem copies the last ten): the last twenty pairings and jumps of reading and listening at one place, each its numbers on a line (tab between them) and its lines under it: whether a pairing was aimed by the audiobook's chapters, each look, each audiobook file read by its kind, the voice's name and counts, the book's counts. No book text and no file name, but a failure's message is kept as Android gave it, and that may name a file. |
| A pairing's or a jump's sound and readings | `cache/sync-sound-*.pcm`, `cache/sync-voice/` | For reading and listening at one place: the audiobook's stretches decoded, and the voice's readings of the book's sentences. Only while a pairing or a jump runs: deleted when it ends, and at the next start when Libri ended in the middle of one (2026-12-12). |
| Each voice's last band number | The `settings` store, key `pairBands` | For reading and listening at one place: by the name of each of the phone's voices a pair was made with, the band number the last pair kept with that voice ended with (0.8 to 1.3). The next pairing with that voice tries it first. It outlives the pair, and goes with the settings into a backup. A voice's name and a number, nothing of a book. |

Books and audiobooks stay where the reader keeps them. Libri holds a lasting permission and reads
them in place.

## Stores

`books`, `positions`, `bookmarks`, `highlights`, `settings`, `folders`, `audiobooks`
(`libri.core.platform.Storage`). The old app also had `covers` (now files) and `dictionaries`
(now files under `files/dictionaries/`, listed in `settings`).

A store added later gets a table of its own, the database's version raised (`app/store/SqlStorage.kt`); none is changed
or taken away. That keeps a newer Libri's database open to an older one put back by hand, which reads the tables it
knows and leaves the rest (2026-12-12).

Records of one book use keys of the form `<bookId>:<id>`. The shapes are in
`core/model/Records.kt`, field for field as the old app wrote them.

## Ids

A book's id is the FNV-1a 64-bit hash of its file's URI, taken over UTF-16 code units and written
as 16 hex digits (`libri.core.util.Hash`). It must stay exactly this, or the old library's
positions, highlights and reviews would lose their books. The tests pin it: the empty string
gives `cbf29ce484222325`, and "a" gives `af63dc4c8601ec8c`.

## Reading old records

A record read from storage may have been written by any version of Libri. Code never trusts its
shape: every field is checked and a missing or wrong one gets its default
(`libri.core.util.Record`). The old app's `parse…` functions and their tests are ported with each
record.

Theme ids changed over time. The old source lists eight app themes; the native app has two, Day
and Night (`LOOK.md`). A stored id of a light theme (White, Salt, Ivory, Dawn) maps to Day and one
of a dark theme (Black, Pepper, Ebony, Dusk) to Night. Each theme keeps one paper color and one
text color for the reading page; the old app's page and text colors for the theme that was in
use become Day's or Night's. Stage 1 reads the old `app-theme.ts` for the full list of ids ever stored and writes the map
with a test.

## Moving the library from the old app

Releases are signed with a key of their own (since 2026-12-04), so the native app
never installs over the old one: Android refuses an update signed with another key. The library
moves as it moves between two phones, by a library file. Both apps write the same format (`kind`
`libri-library`): Settings › Backup › Export in the old app, uninstall it, install Libri, then
Settings › Backup › Import (`importLibrary` in `core/library/Backup.kt`).

| What | Comes over |
|---|---|
| Every store (books, covers, positions, bookmarks, highlights, settings with the stats, folders, audiobooks) | Yes: the file holds them |
| Lasting permissions for folders and files | No: they belong to the app they were given to. Books and audiobooks cannot be opened until their folder (or file) is chosen again through the picker |
| Books the old app found by their paths (`file://`: its Download folder, folders walked with All files access) | No: Libri reads only what the picker gives it, so their folder is chosen again through the picker |
| The old app's preferences (`booksmith_audio`, `libri-launch`, `booksmith_files`) | No: they are not in the file |
| Fonts | The folder's record comes with the settings; the folder is chosen again for its permission |

## File types

| Kind | Types |
|---|---|
| Books | `epub`, `fb2`, `fbz`, `mobi`, `azw`, `cbz`, `pdf` |
| Audio | `m4b`, `m4a`, `mp3`, `aac`, `ogg`, `oga`, `opus`, `flac`, `wav` (whatever the phone's player plays) |
| Fonts the reader adds | `ttf`, `otf`, `woff` |
| Fonts inside a book | `ttf`, `otf`, `woff`. Not `woff2` (decided 2026-11-28). |
| Dictionaries | None: the dictionary is online only (decided 2026-11-28). StarDict files are no longer read. |
| Not read | `cb7` (decided 2026-11-27); a `cbr` only when it is really a ZIP, no RAR (2026-12-11). `azw3` (decided 2026-11-28; `mobi` and `azw` came back the same day). |

A book already on the shelf in a type that is no longer read stays on the shelf, marked, with a
line saying how to convert it.
