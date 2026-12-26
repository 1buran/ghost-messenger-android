# AGENTS.md

Instructions for AI agents working in this repository.

## Agent-Specific Instructions

- After changes to the build, the release flow or the repository layout, add a
  note to `~/worklogs/ghost-messenger-android.txt` (the maintainer's local notes,
  outside the repo) describing what changed and why. Write new entries at the
  beginning of the file (newest first) using the `@date`, `@title` and `@pt`
  markers.
- Update `CHANGELOG.md` under `[Unreleased]` only immediately before a commit,
  never during review, testing or intermediate iterations. Describe the final
  state and the net change against the previous commit or release; do not log
  each intermediate fix or rework. Keep the section compact.

## Language policy

- All project files: code, comments, README, and this file: English only.

## About the project

The Android app of Ghost Messenger and the private beta and public F-Droid
repositories it ships through. The messenger core is a separate Go module,
[ghost-messenger](https://github.com/1buran/ghost-messenger), which this
repository consumes as a signed artifact — `ghost-vX.Y.Z.aar` from a GitHub
release, pinned in `ghost.version` — and never builds. The step-by-step release
runbook, across both repositories, lives there as
[RELEASING.md](https://github.com/1buran/ghost-messenger/blob/main/RELEASING.md).

## Layout

| Path                                  | What it is                                                                                                                                                                                                              |
| ------------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `android/`                            | The Gradle project. The wrapper (`gradlew`, `gradlew.bat`, `gradle/wrapper/`) is committed on purpose: a fresh clone has to build without Android Studio having been there.                                             |
| `android/app/libs/ghost-vX.Y.Z.aar`   | The core artifact, fetched by the `core` task, gitignored.                                                                                                                                                              |
| `android/keystore.properties`         | Gitignored; points at the keystore in `~/.config/ghost-messenger/`.                                                                                                                                                     |
| `fastlane/metadata/android/<locale>/` | The listing the F-Droid client shows: title, descriptions, screenshots and `changelogs/<versionCode>.txt`.                                                                                                              |
| `fdroid/worker.js`                    | The Cloudflare Worker that serves a repository: Basic auth on reads for private, anonymous reads with `PUBLIC_READS=true` for public, admin token on writes, an R2 bucket behind it. Deployed by hand in the dashboard. |
| `fdroid/repo.json`                    | The facts the private beta index carries that the APK cannot say: licence, author, links, categories, locale, first-publish date, icon paths.                                                                           |
| `fdroid/repo-public.json`             | The same facts for the public stable repository.                                                                                                                                                                        |
| `fdroid/repo-public-qr.png`           | QR code that adds the public repository and carries its fingerprint; hotlinked from the core README.                                                                                                                    |
| `fdroid/icon.png`                     | 1024×1024, and three things at once: the repository icon, the listing icon and the source of the launcher mipmaps under `android/app/src/main/res/mipmap-*`.                                                            |
| `ghost.version`                       | The tag of the core release this app is built against.                                                                                                                                                                  |

## Commands

```sh
xc "core"                   # fetch the core library at the pinned version, check its sha256
xc "build"                  # core, then ./gradlew --quiet assembleRelease
xc "fdroid version" <name>  # bump versionCode and versionName
xc "fdroid publish"         # core + APK + index + upload to private beta
xc "fdroid publish public"  # core + APK + index + upload to public stable
xc "fdroid check"           # verify the private beta repository
xc "fdroid check public"    # verify the public repository
xc "fdroid qr"              # the QR codes for the private beta repository
xc "fdroid qr public"       # the QR codes for the public repository
xc "fdroid serve"           # build and serve private beta locally for a pre-flight check
```

## Rules that must not be broken

- **The core is a third-party artifact.** Do not add the core sources here, do
  not build them here, and do not touch `ghost.version` without a matching
  release in that repository. `gh release download` and the sha256 check in the
  `core` task are what keep the APK reproducible.
- **`versionCode` must strictly increase** for every published build, and each
  one needs its `fastlane/metadata/android/<locale>/changelogs/<versionCode>.txt`
  or the client keeps showing the previous release notes. `versionName` is read
  from the APK, so `android/app/build.gradle` is the single source of truth.
  Both repositories share one `versionCode` counter: pre-releases go to private
  beta only, stable releases go to both, and a stable build follows the
  pre-releases with a higher number. Both repositories share the app signing
  key and the index signing key.
- **The APK must stay under the host's request body limit** (100 MB on the
  reference Cloudflare plan). That is why `ndk.abiFilters` keeps only
  `arm64-v8a` and why the core is published as an arm64-only artifact with
  `-ldflags="-s -w"`. Do not add ABIs back silently.
- **The publisher is external**: [fdroidrepo](https://github.com/1buran/fdroidrepo),
  installed with `go install` and pinned in the `fdroid install` task. Never
  write an index here, and never reintroduce `fdroidserver`, Python or a shell
  wrapper. What the F-Droid client requires of the index — the v1 field order,
  the rooted paths of the v2 index, the signature with `META-INF/FDROID.SF` and
  `entry.jar` published last — lives in that repository.
- **Secrets stay outside the repo.** The keystore is in
  `~/.config/ghost-messenger/`, the publishing credentials in
  `~/.config/ghost-messenger/publish.env` for private beta and
  `~/.config/ghost-messenger/publish-public.env` for public (no `BASIC_*` keys
  there: that is what marks it public). The tasks pass `-env` explicitly,
  because the publisher defaults to `~/.config/fdroidrepo/publish.env`. Back the
  keystore up: losing it means the app can only be reinstalled, never updated.
- **The icon is one file with three roles.** A replacement is a PNG (at least
  512×512, subject inside the central 60%, transparent corners) and the mipmaps
  must be regenerated from it, or the app keeps the old launcher icon. The
  procedure is in `README.md`.
- **The Worker is the single source of truth for the host.** The same file is
  pasted into both Cloudflare dashboard Workers by hand: the private one binds
  `REPO`, `BASIC_USER`, `BASIC_PASS` and `ADMIN_TOKEN`; the public one binds its
  own `REPO`, `ADMIN_TOKEN` and `PUBLIC_READS=true`.

## Commit & Pull Request Guidelines

- Never commit or push without explicit approval from the user. Prepare the
  changes, show what was done, and wait for the user's go-ahead.
- Commit messages follow [Conventional
  Commits](https://www.conventionalcommits.org/en/v1.0.0/#specification):
  `type: description`, lowercase and imperative.
- Keep the commit subject within 50 characters.
- Wrap the commit body at 72 characters: hard-wrap every line at a word
  boundary, so no body line is longer than 72 characters.

## Changelog & Releases

- `CHANGELOG.md` follows [Keep a
  Changelog](https://keepachangelog.com/en/1.1.0/) and the project follows
  [Semantic Versioning](https://semver.org/spec/v2.0.0.html).
- Keep the `[Unreleased]` section at the top. Assemble its entries immediately
  before the commit from the final diff; do not append during review or testing.
  Describe the net change, not every iteration. Categories, in this order:
  `Backward Incompatible Changes`, `Added`, `Changed`, `Deprecated`, `Removed`,
  `Fixed`, `Security`.

An app release is a version bump, its release notes and a publish — there is no
tag in this repository. `versionCode` is the marker the client compares, and the
only tag in play is the core's `vX.Y.Z` that `ghost.version` pins. A pre-release
is published to private beta only; a stable release is published to both. In
order:

1. `xc "fdroid version" X.Y.Z` — bumps `versionCode` and `versionName` in
   `android/app/build.gradle`.
2. Write `fastlane/metadata/android/en-US/changelogs/<new versionCode>.txt`: the
   release notes the F-Droid client shows. The file is named after the code, not
   the name. Keep it to a short `Release Changes:` bullet list, one lowercase
   `added`/`changed`/`fixed` line per user-visible change, with no prose or
   core version line.
3. `xc "build"` — the signed APK, assembled from the pinned core.
4. Commit `ghost.version`, `android/app/build.gradle` and the changelog file as
   `chore: release X.Y.Z`, and push. Without that commit the next release starts
   from the old `versionCode` and clients never see the update.
5. `xc "fdroid publish"` and `xc "fdroid check"` for private beta; for a stable
   release also run `xc "fdroid publish public"` and `xc "fdroid check public"`.
   The repositories carry the release only after the publish, and the client
   shows the new notes only if step 2 came before it.

The core keeps its own release line, its own tags and its own repository; the two
move independently. The runbook with every command, and what each failure means,
is the core's `RELEASING.md`.
