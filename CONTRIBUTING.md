# Contributing to Libri

Thank you for looking. A few rules hold for every change, and they are never broken:

1. **MIT, written here.** Everything in the repository is written for Libri, under its MIT license.
2. **Nothing copied.** No code copied or translated from another project, not even a snippet from an answer site.
   Reading other projects for ideas is fine.
3. **One dependency.** ML Kit, and no others (upstream Libri has Media3 too, for the audiobooks this fork leaves out). `engine` and `core` have none and stay pure Kotlin.
4. **Nothing leaves the phone unasked.** No account, no tracking, no analytics, no crash reporting; the network only
   for the four uses About › Privacy names.
5. **No real books.** Tests build their books in code. No book, audiobook or dictionary file goes in the repository.
6. **American spelling**, in strings, docs, comments and names. Every string the reader sees lives in
   `libri.app.kit.Strings`.
7. **The main thread only draws.** Reading, layout and storage run off it; a change that touches speed shows the
   numbers before and after.

**Before a change larger than a fix, ask in an issue.** Some things were decided against on purpose:
[docs/NOT-PLANNED.md](docs/NOT-PLANNED.md) lists them. A fix comes with the test that shows the fault.

**Running the tests:**

    tools/kc.sh test                  # engine, core and the desk tool, no Android SDK needed
    ./gradlew test                    # the same through Gradle
    ./gradlew :app:lintDebug          # the app's lint

A change to the engine carries the numbers of `tools/kc.sh desk bench <book> <chapter>` before and after in its
pull request.
