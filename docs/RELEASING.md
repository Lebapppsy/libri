# Making a release

A release has one number, n, used four times: the APK `Libri-<n>.apk`, the git tag `v<n>`, the version name `n`
(About shows "Version n") and the version code `2000 + n`. The number lives in one place, `releaseNumber` at the top
of `app/build.gradle.kts`; the rest follow from it. Android installs an update only over a lower version code, and
updaters such as Obtainium compare the tags, so n only ever goes up.

The numbering began again at 100 with the first release on GitHub (December 2026). The builds before it were private
and ran up to 145 (tags `libri-118` to `libri-145`, version codes up to 2145): a phone with one of them uninstalls it
before 100 installs, and the new tags are named `v<n>` so they never meet the old ones.

## The key

Every release is signed with the project's key, and only with it: a phone with Libri installed takes an update
signed with the same key and no other. The key is a file outside the repository; `keystore.properties` beside
`settings.gradle.kts` names it (`storeFile`, `keyAlias`, `password`). Neither file is ever committed (`.gitignore`
keeps `keystore.properties`, `*.jks` and `*.keystore` out), the password is never printed, pasted or written
anywhere else, and both files are backed up together off the computer. Lost, no update can ever install over Libri
again. Without `keystore.properties` a release build stops at once and says so; debug and shrunk builds use the debug
key and need neither file.

The key's certificate, SHA-256:
`D4:53:76:E3:66:5C:0D:23:4E:F4:9D:BA:87:89:5F:A3:20:F2:D5:28:F5:74:AD:18:3A:88:B9:55:6B:93:B2:C0`

## On GitHub, by itself

`.github/workflows/release.yml` does the steps below on GitHub when a tag `v<n>` is pushed: it builds the release,
checks its signature against the certificate above, and publishes it with `Libri-<n>.apk` attached and the notes of
`docs/releases/<n>.md` (from the default branch); the mapping is kept with the run, 90 days. It needs three secrets
in the repository (Settings › Secrets and variables › Actions): `LIBRI_KEYSTORE`, the key file in base64,
`LIBRI_KEY_ALIAS` and `LIBRI_KEY_PASSWORD`. So a release is: set `releaseNumber`, write `docs/releases/<n>.md`,
commit, push, then push the tag. A tag pushed before its notes can be released from the Actions tab (Release, Run
workflow, the tag's name).

## Steps

From `native/`, on a clean working tree:

1. **The number.** Find the newest tag, `git tag -l "v*" --sort=-v:refname`, and set `releaseNumber` in
   `app/build.gradle.kts` to one more than it (it may already be: the source names the release it makes next).
2. **What's new.** Put the release's changes at the top of `Strings.WhatsNew.RELEASES` (About › What's new), a few
   words a line.
3. **Tests.** `tools/kc.sh test` and `./gradlew.bat :app:lintRelease` pass.
4. **Commit** the number and What's new together.
5. **Build.** `./gradlew.bat :app:assembleRelease`. It is for phones (arm64-v8a); `-Pabis=x86_64` makes one for the
   emulator, never one to publish.
6. **Check the signature.** `apksigner verify --print-certs app/build/outputs/apk/release/app-release.apk` (apksigner is
   in the Android SDK's `build-tools`) prints the certificate SHA-256 above.
7. **Name it.** Copy `app/build/outputs/apk/release/app-release.apk` to `Libri-<n>.apk` at the repository's root
   (git ignores it there), and `app/build/outputs/mapping/release/mapping.txt` to `Libri-<n>-mapping.txt` beside it
   (kept off git too). A crash log from the phone names Libri's classes and functions as written (proguard-rules.pro
   keeps them); its line numbers are the shrinker's own, and the SDK's
   `cmdline-tools/latest/bin/retrace Libri-<n>-mapping.txt crash.txt` gives each its file and line.
8. **Tag** the commit the APK was built from: `git tag v<n>`, then `git push origin v<n>`.
9. **Publish.** A GitHub release for the tag, titled `Libri <n>`, with `Libri-<n>.apk` attached. Its notes are
   printed by `python3 tools/release-text.py ../Libri-<n>.apk`: What's new's newest entry, the same lines the app
   shows, and the APK's SHA-256, so the changelog is written once. Publish it as a release, not a draft or a
   prerelease.

A build given out for testing is a release too: it takes the next number, so no two APKs ever share one.

## Check for updates

About's Check for updates asks GitHub for the newest release of `libri.core.Updates.REPOSITORY`, once per tap and
never by itself, and compares its tag with the version running: `libri-121`, `v121` and `121` all read as 121, and a
tag that is no version offers nothing. A newer one brings a key that opens its page in the browser; Libri downloads
and installs nothing. Drafts and prereleases are never offered, so a release meant for a few testers can be a
prerelease. If the repository is renamed or moved, change `REPOSITORY` in the same release.
