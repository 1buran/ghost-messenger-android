# Ghost Messenger Android

The Android app of [Ghost Messenger](https://github.com/1buran/ghost-messenger)
and the private beta and public F-Droid repositories it ships through.

The messenger core is a separate Go module: this repository does not build it. It
takes the core as a signed artifact, `ghost-vX.Y.Z.aar`, from a release of that
repository — the version is pinned in `ghost.version` — and packs it into the APK.

## Requirements

- Android Studio, or the Android SDK 11 (api version 30) with the NDK
- Java OpenJDK 17
- `gh` (GitHub CLI, authenticated) to fetch the core artifact
- `xc` to run the tasks below, and `qrencode` for the QR codes

## Tasks

These are tasks of [xc](https://github.com/joerdav/xc) runner.

The step-by-step release runbook — the core tag, the app version and the F-Droid
publish — lives in the core repository:
[ghost-messenger/RELEASING.md](https://github.com/1buran/ghost-messenger/blob/main/RELEASING.md).

### core

Fetch the messenger core at the version pinned in `ghost.version`

```
VERSION=$(tr -d '[:space:]' < ghost.version)
ARTIFACT="ghost-${VERSION}.aar"
# The build picks up every *.aar in libs, so the previous one goes first.
rm -f android/app/libs/ghost*.aar android/app/libs/ghost*.aar.sha256
gh release download "$VERSION" --repo 1buran/ghost-messenger \
    --pattern "${ARTIFACT}*" --dir android/app/libs --clobber \
  || {
    # Releases cut before the assets carried the tag published ghost.aar.
    ARTIFACT="ghost.aar"
    gh release download "$VERSION" --repo 1buran/ghost-messenger \
        --pattern "${ARTIFACT}*" --dir android/app/libs --clobber
  }
(cd android/app/libs && sha256sum -c "${ARTIFACT}.sha256")
# The digest proves the bytes are the published ones; this proves the library was
# built from the pinned tag. The core release writes the tag into its build info,
# and `-s -w` does not strip that: without this check a release cut from the wrong
# commit, or uploaded under the wrong name, would pass on the digest alone.
DECLARED=$(unzip -p "android/app/libs/${ARTIFACT}" 'jni/*/libgojni.so' \
    | grep -a -o -E -m1 'ghost-messenger\.Version=v[^ "]+' | cut -d= -f2)
if [ "$DECLARED" != "$VERSION" ]; then
    echo "❌ the library declares ${DECLARED:-no version}, the pin is ${VERSION}"
    exit 1
fi
echo "✅ core ${VERSION} in place as ${ARTIFACT}, declared by the library"
```

The digest travels with the artifact, so a truncated download or a replaced
asset is caught before an APK is built around it. The artifact keeps the name it
was published under, `ghost-vX.Y.Z.aar`, so the cached library says which core
version it is — and the version it declares about itself has to be the pinned
one, which the task checks inside `libgojni.so`.

### build
req:  core

Build the signed release APK

```
cd android && ./gradlew --quiet assembleRelease
```

### fdroid version
Inputs: VERSION

Bump versionCode and versionName for a release

```
GRADLE="android/app/build.gradle"
CODE=$(grep -m1 -E "^[[:space:]]*versionCode[[:space:]]+[0-9]+" "$GRADLE" | grep -oE "[0-9]+")
if [ -z "$CODE" ]; then
    echo "❌ no versionCode in $GRADLE"
    exit 1
fi
NEXT=$((CODE + 1))
sed -i -E "s/^([[:space:]]*)versionCode[[:space:]]+${CODE}$/\1versionCode ${NEXT}/" "$GRADLE"
sed -i -E "s/^([[:space:]]*)versionName[[:space:]]+\".*\"$/\1versionName \"${VERSION}\"/" "$GRADLE"
git --no-pager diff -- "$GRADLE"
echo "✅ versionCode ${CODE} → ${NEXT}, versionName → ${VERSION}"
echo "✍️  write fastlane/metadata/android/en-US/changelogs/${NEXT}.txt, then run xc [fdroid publish]"
```

### fdroid install

Install the publisher, which is a separate command and not part of this repository

```
go install github.com/1buran/fdroidrepo@v0.2.0
```

### fdroid publish
req:  build

Index the built APK and publish it to the private beta F-Droid repository

```
fdroidrepo -env ~/.config/ghost-messenger/publish.env
```

### fdroid publish public
req:  build

Index the built APK and publish it to the public F-Droid repository

```
fdroidrepo -config fdroid/repo-public.json -env ~/.config/ghost-messenger/publish-public.env
```

### fdroid check

Check the private beta repository through its Worker: the password, the admin token and every file the index names

```
fdroidrepo -check -env ~/.config/ghost-messenger/publish.env
```

### fdroid check public

Check the public repository through its Worker: anonymous reads, the admin token and every file the index names

```
fdroidrepo -check -env ~/.config/ghost-messenger/publish-public.env
```

### fdroid qr

Draw the QR codes that add the private beta repository to a phone right in the terminal: one carries the credentials and the fingerprint, the other only the address (needs `qrencode`)

```
fdroidrepo -qr -env ~/.config/ghost-messenger/publish.env
```

### fdroid qr public

Draw the QR codes that add the public repository to a phone right in the terminal: one carries the fingerprint, the other only the address (needs `qrencode`)

```
fdroidrepo -qr -env ~/.config/ghost-messenger/publish-public.env
```

### fdroid serve
req:  build

Serve the private beta repository locally with the same Basic auth, for a pre-flight check over adb reverse

```
fdroidrepo -no-publish -serve :8080 -env ~/.config/ghost-messenger/publish.env
```

## The messenger core

`ghost.version` is the tag of the core release this app is built against; the
`core` task downloads the library of that release, `ghost-vX.Y.Z.aar`, together
with its digest, and `xc build` assembles the APK around it. Bumping the core is:
change the file, run `xc build`, and — if the app release is being cut — bump the
app version with `xc "fdroid version"`. The version of the core that ended up
inside the app is written to the UI log by the core itself (`Version …`).

## TODO

Known limits of the hybrid design — a native shell around the core's WebView
client — and what would close them.

1. **SSE replays what the client missed** (core). The stream carries no event
   ids, so a reconnecting client silently loses the frames of the gap and the log
   tab starts empty after every reload. Give the frames an `id:` and answer
   `Last-Event-ID` from a bounded ring buffer: the same buffer hands the log tab
   its tail on connect, and most of the `409 events stream is already open` races
   around the single-client gate go away.
2. **A notification opens the chat the message came from.** The screen is a route
   in the page's URL fragment now and `#chat/<peer>` carries the peer, so what is
   left is to put it into the notification's intent and load the page with that
   fragment. That lands on the messages screen with the reply aimed at the peer,
   not on a conversation: the per-peer screen with its history is what the core's
   own list is waiting for.
3. **The remembered route has no test.** `rememberRoute` and `savedRoute` in the
   activity are the kind of thing Robolectric covers without a device: load a
   fragment into the WebView, destroy the activity, and assert the URL the next
   one is given.

### Tried and rejected

- **A stable `https` origin for the WebView.** Serving the page through
  `WebViewAssetLoader`, with `shouldInterceptRequest` proxying the API calls to
  the loopback port, would give `localStorage` a stable key and let
  `usesCleartextTraffic` go. It cannot work here: Chromium buffers an intercepted
  response in full before the renderer sees it, so `/events` — the SSE stream the
  whole UI is built on — would stop streaming and the screen would freeze on the
  last frame. The cleartext flag could not go either way: message bodies may embed
  `http://` images from arbitrary hosts, so the front end has to upgrade those
  first. The route lives in the URL fragment instead, and the app remembers it.

## F-Droid

The app ships through two F-Droid repositories: the private beta repository and
the public stable one. Each is a Cloudflare Worker in front of its own R2 bucket.

The private beta repository guards reads with HTTP Basic auth and needs a
separate admin token for writes. The public repository serves reads without
credentials and keeps the same admin token on writes. Both addresses are
`*.workers.dev` subdomains, because Cloudflare Pages cannot host the APK (25 MiB
per file) and GitHub Pages cannot ask for a password.

The F-Droid client is the consumer: it speaks HTTP Basic auth and nothing else,
so a password is what protects the private repository, while a public one relies
on the signed index to protect the phone from a swapped APK. Both repositories
share the APK signing key and the index signing key, so a beta user can move to
the public repository as an ordinary update once its `versionCode` is higher.

### What lives where

```
fdroid/
├── worker.js            the Worker: private Basic auth or public reads, admin token on writes
├── repo.json            private beta repository description
├── repo-public.json     public repository description
├── repo-public-qr.png   QR code that adds the public repository with its fingerprint
└── icon.png             1024x1024, the repository and listing icon
fastlane/metadata/android/en-US/
├── title.txt, short_description.txt, full_description.txt
├── changelogs/<versionCode>.txt
└── images/phoneScreenshots/*.png
```

The publisher is not here: it is the standalone command
[fdroidrepo](https://github.com/1buran/fdroidrepo), which builds, indexes, signs
and uploads the repository. It treats this project as any other, installs with
`go install` (the `fdroid install` task) and is pinned at a version there, so
the knowledge of what the F-Droid client wants lives in its repository.

Nothing secret is in the tree. The keys and the keystore properties live in
`~/.config/ghost-messenger/` (with `android/keystore.properties` gitignored),
and the publishing credentials in `~/.config/ghost-messenger/publish.env` for
the private beta repository and `~/.config/ghost-messenger/publish-public.env`
for the public one; all are outside the repository. The tasks pass those paths
explicitly, because the command defaults to its own
`~/.config/fdroidrepo/publish.env`.

### The APK size budget

The upload goes through the Worker, and Cloudflare refuses a request body above
100 MB, so the APK has to stay below that — with room to grow:

| Build | APK |
| --- | --- |
| four ABIs, debug information, unsigned | 174 MB |
| arm64-v8a only (`ndk.abiFilters` in `android/app/build.gradle`) | 50 MB |
| arm64-v8a and the core bound with `-ldflags="-s -w"` | **37 MB** |

Almost all of it is the Go core: one `libgojni.so` per ABI, about 40 MB each with
debug information and 28 MB without. The core is published as an arm64-v8a-only
artifact and bound with `-ldflags="-s -w"`, and the `ndk.abiFilters` line here
keeps the other ABIs out of the APK: both are load-bearing for publishing, not
just tidiness, because the four-ABI APK cannot be uploaded at all. If a future
change pushes the APK back over ~100 MB, either drop more from it or move the
upload to the R2 S3 API instead of the Worker.

Should the app ever have to run on 32-bit or x86 devices, add those ABIs back —
in the core release build and in the `abiFilters` line — and switch the upload
path rather than the other way round.

### Replacing the icon

`fdroid/icon.png` (1024×1024) carries three roles: the repository icon in the
F-Droid client, the app icon in the listing, and the source of the launcher
mipmaps. Any square PNG fits — generated art, a drawing, a mock-up screenshot —
as long as it is at least 512×512, because the largest mipmap is 192×192:

```sh
magick <new-icon>.png -resize 1024x1024! fdroid/icon.png
for d in mdpi:48 hdpi:72 xhdpi:96 xxhdpi:144 xxxhdpi:192; do
    density=${d%%:*}; size=${d##*:}
    magick fdroid/icon.png -resize ${size}x${size} \
        android/app/src/main/res/mipmap-$density/ic_launcher.png
done
```

Keep the subject inside the central 60% of the canvas: an Android launcher masks
the corners of a square icon, and F-Droid draws it at a few dozen pixels.

The current art is a rounded square whose corners are transparent, so a launcher
crops it without showing a light square behind the rounding. A generator that
draws a rounded square on a light background leaves either opaque corners or a
faint film of them, and both are a one-liner away from being right. Opaque
corners, the first attempt of this icon, are flood-filled from the four corners:

```sh
magick <new-icon>.png -alpha set -fuzz 12% -fill none \
    -draw "color 0,0 floodfill" -draw "color 1023,0 floodfill" \
    -draw "color 0,1023 floodfill" -draw "color 1023,1023 floodfill" \
    fdroid/icon.png
```

A faint film, which is what the current file arrived with (`alpha` around 4 of
255 outside the rounding), is pushed to zero while the anti-aliased edge is kept:

```sh
magick <new-icon>.png -channel A -level 4%,100% +channel \
    -strip fdroid/icon.png
```

Check both with `magick fdroid/icon.png -format '%[pixel:p{0,0}]' info:`; the
corner should read `srgba(0,0,0,0)` and the pixels inside the art should stay
opaque.

Then republish to both repositories, so the new digests reach both indexes.

### One-time setup

The private beta repository and the public repository are two separate Workers
with their own R2 buckets; both use the same `fdroid/worker.js` and the same
signing keys.

1. Create the R2 bucket of the private beta repository
   (`ghost-messenger-fdroid`) in the Cloudflare dashboard. Do not enable its
   public `r2.dev` address: the objects are served only through the Worker, which
   is what enforces the password.

2. Create the private beta Worker, paste `fdroid/worker.js` and add:

   | Binding       | Type      | Value                                      |
   | ------------- | --------- | ------------------------------------------ |
   | `REPO`        | R2 bucket | `ghost-messenger-fdroid`                   |
   | `BASIC_USER`  | secret    | the reader name, for example `ghost`       |
   | `BASIC_PASS`  | secret    | a long password (this is the only lock)    |
   | `ADMIN_TOKEN` | secret    | a second long random value, for publishing |

   Leave `PUBLIC_READS` unset: without it the Worker keeps requiring Basic auth
   on reads. The Worker answers at `https://<worker>.<account>.workers.dev`, and
   the repository address is that URL with `/repo` appended.

   Add them in the **Production** environment and press **Deploy** afterwards:
   settings changes create a new version, and the running one keeps its old
   `env` until it is deployed. A Worker that is missing the `REPO` binding
   answers `500` with the names it does see, which is what tells a typo in a
   binding name apart from a version that was never deployed.

3. Create the public R2 bucket (`ghost-messenger-fdroid-public`) and the public
   Worker the same way: paste the same `fdroid/worker.js` and add:

   | Binding        | Type                | Value                                     |
   | -------------- | ------------------- | ----------------------------------------- |
   | `REPO`         | R2 bucket           | `ghost-messenger-fdroid-public`           |
   | `PUBLIC_READS` | plain text variable | `true`                                    |
   | `ADMIN_TOKEN`  | secret              | a fresh long random value, for publishing |

   Do not add `BASIC_USER` or `BASIC_PASS`: the public Worker serves reads
   without credentials, while `ADMIN_TOKEN` remains the only way to write. Its
   repository address is `https://<public-worker>.<account>.workers.dev/repo`.

4. Create the signing keys. Both aliases live in one keystore, because that is
   what the Android build reads; `ghost-messenger` signs the APK and `fdroid`
   signs the index. The same keys sign both repositories, so moving from beta to
   public is an update rather than a reinstall:

   ```sh
   mkdir -p ~/.config/ghost-messenger
   keytool -genkeypair -keystore ~/.config/ghost-messenger/release.keystore \
       -alias ghost-messenger -keyalg RSA -keysize 4096 -validity 10000
   keytool -genkeypair -keystore ~/.config/ghost-messenger/release.keystore \
       -alias fdroid -keyalg RSA -keysize 4096 -validity 10000
   ```

   Then write `android/keystore.properties` (gitignored):

   ```properties
   storeFile=/home/<user>/.config/ghost-messenger/release.keystore
   storePassword=<password>
   keyAlias=ghost-messenger
   keyPassword=<password>
   indexKeyAlias=fdroid
   ```

   **Back up the keystore and its password.** Without them the published app can
   never be updated, only reinstalled.

5. Write the publish files and `chmod 600` them. `publish.env` is for the private
   beta repository:

   ```properties
   REPO_URL=https://<worker>.<account>.workers.dev/repo
   BASIC_USER=ghost
   BASIC_PASS=<the reader password>
   ADMIN_TOKEN=<the admin token>
   ```

   and `publish-public.env` is for the public one:

   ```properties
   REPO_URL=https://<public-worker>.<account>.workers.dev/repo
   ADMIN_TOKEN=<the public admin token>
   ```

   Omitting `BASIC_USER` and `BASIC_PASS` is what tells `fdroidrepo` that the
   repository is public: reads are anonymous, `-check` expects open reads and
   `-qr` draws codes without credentials.

   The values are read literally: nothing is expanded, `$` and `\` included, and
   only quotes that wrap the whole value are dropped. So write a secret exactly
   as the dashboard holds it — no surrounding quotes, no escaping, no trailing
   space — or the Worker answers `403` on every upload. The reliable way to
   write such files is a quoted heredoc, which expands nothing:

   ```sh
   cat > ~/.config/ghost-messenger/publish.env <<'EOF'
   REPO_URL=https://<worker>.<account>.workers.dev/repo
   BASIC_USER=ghost
   BASIC_PASS=<the reader password>
   ADMIN_TOKEN=<the admin token>
   EOF
   cat > ~/.config/ghost-messenger/publish-public.env <<'EOF'
   REPO_URL=https://<public-worker>.<account>.workers.dev/repo
   ADMIN_TOKEN=<the public admin token>
   EOF
   chmod 600 ~/.config/ghost-messenger/publish.env \
       ~/.config/ghost-messenger/publish-public.env
   ```

### Publishing a release

A release is a version bump, its release notes and a publish. Nothing is tagged
here: `versionCode` is what the client compares, and the only tag in play is the
core's `vX.Y.Z` that `ghost.version` pins. Both repositories share one
`versionCode` counter: every published build takes the next number. A
pre-release goes only to the private beta repository; a stable release goes to
both. The stable build follows the pre-releases, so its number is higher and
beta users receive it as an ordinary update. The task names carry a space, so
quote them, or run `xc` with no arguments and pick from the list.

Pre-release, private beta repository only:

```sh
xc "fdroid install"                 # once per machine: go install fdroidrepo@v0.2.0
xc "fdroid version" 1.42.0-beta.1   # versionCode + 1, versionName 1.42.0-beta.1
$EDITOR fastlane/metadata/android/en-US/changelogs/2.txt   # the new versionCode
xc "build"                          # the pinned core AAR, then the signed APK
git add ghost.version android/app/build.gradle \
    fastlane/metadata/android/en-US/changelogs/2.txt
git commit -m "chore: release 1.42.0-beta.1" && git push
xc "fdroid publish"                 # the signed APK + index + upload to beta
xc "fdroid check"                   # the password, the admin token and every published file
```

Stable release, both repositories:

```sh
xc "fdroid version" 1.42.0          # versionCode + 1, versionName 1.42.0
$EDITOR fastlane/metadata/android/en-US/changelogs/3.txt   # the new versionCode
xc "build"
git add ghost.version android/app/build.gradle \
    fastlane/metadata/android/en-US/changelogs/3.txt
git commit -m "chore: release 1.42.0" && git push
xc "fdroid publish"                 # the private beta repository
xc "fdroid publish public"          # the public repository
xc "fdroid check"                   # beta: the password lock and every published file
xc "fdroid check public"            # public: anonymous reads and every published file
```

The commit is part of the release, not bookkeeping: a `versionCode` left
uncommitted goes back to the old number on the next build, and the client then
offers nothing. The changelog file is named after the new `versionCode`, which is
what the client reads as the release notes; write it before the publish, or the
listing keeps showing the previous notes.

Keep the notes to a concise `Release Changes:` list: one lowercase
`added`/`changed`/`fixed` line per user-visible change, without prose or a core
version footer:

    Release Changes:
    - added contact device certificate sync between paired devices
    - fixed message history sync stalling on large inline images

`fdroid publish` and `fdroid publish public` require `build`, which requires
`core`: the pinned library `ghost-vX.Y.Z.aar` is fetched and checked, and only
then is the APK assembled — an APK built from a stale artifact would ship an old
client.

`fdroid check` is the phone-free verification: it reads the private beta
repository like a client (401 without a password), `fdroid check public` expects
anonymous reads on the public one, and both walk `entry.json`, the index digest
and every file the index names, then write and delete a probe object. A wrong
admin token, a missing R2 binding or a half-uploaded release is reported by name.
It prints one line per file and exits non-zero on the first surprise.

Useful flags of the publisher:

```sh
fdroidrepo -no-publish                             # build the repository locally only
fdroidrepo -no-publish -serve :8080                # and serve it with the same read auth
fdroidrepo -apk <path>                             # index an APK you built already
fdroidrepo -check                                  # what the fdroid check tasks run
```

The command reads `versionCode` and `versionName` from the APK itself, so they
cannot drift away from `android/app/build.gradle`; everything else comes from
`fdroid/repo.json` for the private beta repository, `fdroid/repo-public.json` for
the public one, and the `fastlane` listing. It writes `index-v1.json`,
`index-v1.jar`, `index-v2.json`, `entry.json` and `entry.jar`, signs both jars
with `jarsigner` (the JDK the Android build already needs) and uploads the APK
first and `entry.jar` last, so a client never sees an index that points at a file
that is not there yet. Afterwards it reads every uploaded file back the way the
phone will — with the Basic credentials for the private repository, anonymously
for the public one — so a truncated upload is noticed before the index goes out.

### Adding the repository to the phone

For the private beta repository, the QR task draws both codes in the terminal:

```sh
xc "fdroid qr"
```

The first one carries the address, the reader name, the password and the
fingerprint of the index certificate, so one scan sets the repository up and the
client asks nothing: the `fdroidrepos://` scheme is the client's own, and it
moves the credentials into its username and password fields. The second one
carries the address alone, for letting the client ask for the credentials.

For the public repository, the same task uses the public publish file:

```sh
xc "fdroid qr public"
```

Its first code carries the address and the fingerprint without credentials, and
the second carries the address alone. Both are safe to share. Scan the code from
the phone: **Settings → Repositories → Add repository → the camera button**.

Nothing is written to disk, but the private password does end up in the
scrollback of the terminal, so clear it if someone else uses that screen. Drawing
needs `qrencode` and a terminal that renders ANSI colours, which any modern one
does.

By hand instead, one line with the credentials included — the client strips them
out and stores them, and the `/repo` suffix is part of the address:

```
https://ghost:<password>@<worker>.<account>.workers.dev/repo
```

The public repository needs no credentials:

```
https://<public-worker>.<account>.workers.dev/repo
```

Paste either into **Settings → Repositories → Add repository** and check the
fingerprint it shows against the `fdroid` alias of the keystore — it is the same
for both repositories:

```sh
keytool -list -v -keystore ~/.config/ghost-messenger/release.keystore -alias fdroid
```

### Checking a publish without a phone

`xc "fdroid check"` and `xc "fdroid check public"` are the first answer: they walk
the deployed repository the way a client does — the password lock for beta or
anonymous reads for public, `entry.json`, the digest of the index it names, the
size of every file the index lists — and write and delete a probe object to prove
the admin token and the R2 binding still work.

A desktop F-Droid client is the second opinion, because it parses `index-v1.jar`
with its own code. Against the deployed Workers, or against `-serve :8080` with
`adb reverse tcp:8080 tcp:8080`:

```sh
go run mvdan.cc/fdroidcl@latest repo add beta 'https://ghost:<password>@<worker>.<account>.workers.dev/repo'
go run mvdan.cc/fdroidcl@latest repo add public 'https://<public-worker>.<account>.workers.dev/repo'
go run mvdan.cc/fdroidcl@latest update
go run mvdan.cc/fdroidcl@latest show com.ghost.messenger
```

`fdroidcl` reads `index-v1.jar` and never checks its signature, so a green run
there says the repository layout and the JSON are right; the signatures are what
the phone checks, and `jarsigner -verify` on the two jars covers that locally.

### Caveats

- Moving between this repository and the official F-Droid one means
  uninstalling the app first: the official build is signed with F-Droid's key,
  and Android refuses to update an app whose signature changed.
- The private beta and public repositories share the app signing key, so moving
  from beta to public is an ordinary update once the public `versionCode` is
  higher. Keep only one of the two repositories enabled on a device: with both,
  the client sees the same app from two sources.
- `-serve` exists for pre-flight checks over `adb reverse`; it mirrors the read
  auth of the chosen publish file (Basic for beta, none for public), but plain
  HTTP, so it is not for anything else.
