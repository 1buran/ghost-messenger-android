# Changelog

All notable changes to this project will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

### Added

- A public F-Droid repository for stable releases ships next to the private
  beta one: the same `fdroid/worker.js` serves reads anonymously when
  `PUBLIC_READS=true` while writes stay behind `ADMIN_TOKEN`, `fdroid/repo.json`
  describes the private beta repository and `fdroid/repo-public.json` the public
  one, and `fdroid publish public`, `fdroid check public` and `fdroid qr public`
  drive it. Both repositories share the app and index signing keys and one
  `versionCode` counter: pre-releases go to beta only, stable releases to both.
- `fdroid/repo-public-qr.png` stores the public repository QR code with its
  fingerprint; the core README hotlinks it.
- The Share button on an invite now opens the Android share sheet through
  `GhostAndroid.share(title, text)`; the web client keeps its own share or copy
  path.
- `ghost://add/...` links open Ghost Messenger, including from other apps and QR
  scanners, and import the contact through the existing `#add` route.
- `ghost://pair/...` links open Ghost Messenger and fill the core's pairing field
  through the `#pair` route, including when scanned outside the app.
- Contacts can carry short tags: add and remove them from the contact menu, and
  see them in the roster row. The core validates and sanitizes them.
- Identity sharing: the Settings screen shows the local name and Ghost ID and
  shares a `ghost://add/...` link with a locally drawn QR code. A saved contact
  can be shared from its roster row, and an invite link or Peer ID can be pasted
  back into the roster. The core release v0.16.0 provides the payload and the QR
  image.
- The Android app and the private F-Droid repository it ships through moved here
  from [ghost-messenger](https://github.com/1buran/ghost-messenger), which is the
  messenger core now: the Gradle project, the fastlane listing, the Worker, the
  repository description and the icon, and the `versionCode`/`versionName` of the
  app.
- The core is consumed as `ghost.aar` from a release of that repository, pinned
  in `ghost.version`, with its sha256 checked before the APK is assembled.
- The Gradle wrapper is committed, so a fresh clone builds without Android Studio
  having been there first.
- The `fdroid` tasks install the standalone publisher
  [fdroidrepo](https://github.com/1buran/fdroidrepo) and run it against this
  repository; the credentials stay in `~/.config/ghost-messenger/publish.env`.
- An incoming message now shows up in the notification shade: the service
  listens to the node through the new core hook and posts a heads-up
  notification with the sender and the message text. It pops up over the shade
  and the platform takes it away after eight seconds unless it is tapped, and
  messages from one peer replace each other while different peers stack. Nothing
  is posted while the app is on screen — it is already showing the message — and
  the notices are dropped when the app is opened or the node stops.
- The web client can ask to quit: `GhostAndroid.confirmExit()` opens the dialog
  the Back gesture ends with, and the quit button in the client header uses it.
  One prompt covers both ways out; the bridge no longer exits on its own and the
  dialog's own buttons are the only thing that leaves.

### Changed

- The app pins core v0.49.1: log rows use the full width with left padding
  only, and log timestamps are dimmed to 60% opacity without extra right
  margin.
- The app pins core v0.48.0: bot messages can carry an interactive line chart
  with a legend, grid and tooltip on hover and tap.
- The app pins core v0.47.0: bot commands can be admin-only, and the bot menu
  groups them at the end under an `ADMIN COMMANDS` heading in red with a
  `shield-cog-corner` icon while hiding them from regular users.
- The app pins core v0.46.0: deleting any message of a direct chat now removes
  it on both sides, and a message whose DELETE arrives before it is kept as a
  deleted placeholder without its content.
- The app pins core v0.45.3: inline chat images are sized in CSS, keeping
  their natural width up to 75% of the chat column and shrinking proportionally
  above that without script measuring or refitting.
- The app pins core v0.45.2: Settings device rows place the revoke button on
  the device ID line in the top-right corner and keep the copy button attached
  to the wrapped ID.
- The app pins core v0.45.1: the web client keeps its previous icon spacing
  and alignment inside buttons, message controls and Settings device rows while
  icons render as CSS masks.
- The app pins core v0.45.0: chat icons render as generated CSS masks without
  runtime DOM scanning while keeping their sizes, colors and thin strokes, bot
  HTML icons use the client's `gi-*` classes instead of `data-lucide`
  placeholders, and sync log lines pair incoming request and outgoing response
  wording.
- The app pins core v0.44.1: sync log messages show the actual frame direction
  for received responses and served pages or certificates.
- The app pins core v0.44.0: paired devices sync contact device certificates
  and message history sync limits each response page by the sync frame size,
  so large inline images no longer block later messages; sync logs share one
  format.
- The app pins core v0.43.2: quick forward from All Chats keeps the attached
  message when the Quick Reply recipient changes and sends both the forward and
  its comment to the selected contact.
- The app pins core v0.43.1 with updated Go and web dependency stacks,
  including libp2p v0.55.0 and Vite v8.4.5.
- The app pins core v0.43.0: text messages support syntax-highlighted code
  blocks opened with a `[lang]` line and closed with `[/]`, clicking log lines
  copies them to the clipboard, and pending MEET requests retry in the
  background with backoff.
- The app pins core v0.42.1: message history sync filters connections from
  unknown peers and stops flooding the log, and a contact with a configured
  relay remains reachable directly on the same LAN instead of dialling only the
  relay.
- The app pins core v0.42.0: the log screen keeps the scroll position while
  reading earlier entries and counts new logs on a button at the bottom, is
  titled System Logs, and Settings → Network is called Network Options; the
  default quick reaction row uses 🚀, and DHT announcements drop localhost
  addresses with backoff on failed reconnects.
- The app pins core v0.41.0: Settings shows a copy button next to each paired
  device peer ID with a fading confirmation, Network Settings checkboxes are
  restyled, and the port range hint clarifies that it is independent of
  NATPortMap.
- The app pins core v0.40.0: Settings → Network now configures IPv6,
  NATPortMap, the listen port range and optional static relay multiaddrs, with
  automatic hole punching and relay reservation state in the log.
- The app pins core v0.39.1: pending contacts and MEET requests recover through
  known peer addresses instead of failing with `routing: not found`, nodes
  request UPnP/NAT-PMP port mappings, and explicit IPv6 listen addresses are
  advertised for direct connections.
- The app pins core v0.39.0: the global chat view is now called All Chats
  everywhere, the local unified feed of the account's direct conversations
  rather than an IRC-like channel.
- The `fdroid` publisher is pinned to `fdroidrepo` v0.2.0, which adds public
  repositories; the private repository is renamed to Ghost Messenger Beta and
  its credentials stay in `publish.env`, while the public repository uses
  `publish-public.env` without reader credentials.
- The app pins core v0.38.0: bot HTML messages can carry quick-command buttons
  with default, success, danger and neutral accents; the buttons stay muted at
  rest and restore their accent on hover.
- The app pins core v0.36.0: the bot command menu filters by prefix, supports
  Up/Down and Enter selection, stays closed once a manifest is stored, hides its
  scrollbar, and rejects an empty `/` command; startup logs list stream
  protocols as separate lines.
- The app pins core v0.35.0: bots use the typed bot protocol with a
  server-rendered command menu, MEET accepts retry for offline peers, and sharing
  contacts uses v2 account links; legacy v1 invites, the v1 message envelope and
  the old MEET type are removed.
- The app pins core v0.32.1: replication progress is visible in the log for
  device certificates, device lists, contacts, nodes and message log pages.
- The app pins core v0.32.0: a newly paired device syncs the account's message
  history, delivery and edit statuses, deletions and reactions converge between
  linked devices, and the account owner can revoke another device from Settings.
- The app pins core v0.29.0: one account can pair several devices, a new device
  joins an existing account through onboarding, and Settings lists the account
  devices.
- The app pins core v0.21.0: messages to an away contact wait for the peer and
  are delivered when it returns, with a 15-day expiry and local send guards.
- The app pins core v0.20.0: message reactions with a configurable quick row.
- The app pins core v0.19.0.
- The app pins core v0.17.0: the roster gets a compact name form, a contact
  actions menu and the shared neon scrollbar.
- The foreground service owns the messenger node: it starts it, hands the
  loopback port out to the activity, and stops the node when it goes away. The
  activity no longer calls the core, so a slow node boot (storage, migrations,
  DHT) cannot delay `startForeground` past the deadline the system gives it.
- The service is declared as `connectedDevice` instead of `dataSync`, matching
  what it does — talking to phones on the local network — and avoiding the
  six-hours-a-day cap `dataSync` gets once `targetSdk` reaches 35.
- The notification explains itself: a status-bar glyph and a tap target that
  brings the running app to the front without recreating it;
  `POST_NOTIFICATIONS` is requested on Android 13+, without which the
  notification was invisible.
- The core artifact carries its version: core releases publish `ghost-vX.Y.Z.aar`
  with its digest, and the `core` task fetches that name — falling back to the
  plain `ghost.aar` of releases cut before that — so the library cached under
  `android/app/libs` says which core version it is. The task also reads the
  version the library declares about itself, from the build info inside
  `libgojni.so`, and stops when it is not the pin: the digest only proves the
  bytes are the published ones.
- Swiping the app from the recents screen no longer stops the messenger: the
  service drops `stopWithTask` and keeps running in the foreground, so the node
  goes on receiving and announcing messages in the background, and a tap on a
  notification brings the app back to the front. Leaving for real is what the
  Back dialog's Exit and the client's quit button are for; they stop the service
  and the process, as before.
- The app comes back to the screen the user left. The page puts the open screen
  into its URL fragment (`#chat/<peer>`, `#roster`, `#logs`, `#settings`), and the
  activity remembers the fragment and loads the page with it: a swipe that
  destroys the WebView, and a cold start, no longer drop the user back on the
  roster. The core that serves the page is v0.7.0.
- Leaving the app forgets the screen. `Exit` and `Restart` drop the remembered
  route before the process goes, so the next launch is a first launch — the boot
  console, the welcome glow, the roster — and not a return to wherever the app was
  left. Swiping the task away is a pause, not an exit, and still comes back to the
  screen it left.

### Fixed

- Swiping the app from the recents screen ends it now: `stopWithTask` and
  `START_NOT_STICKY` stop the service and the process instead of leaving a node
  running behind an empty task, which used to leave the app unlaunchable until
  it was force-stopped from the system settings. Superseded later, when the
  messenger learned to work in the background: the service survives the swipe
  now, and a node without a UI is the point — the activity only binds to the
  service and waits for its port.
- The `MulticastLock` is acquired and released by the service instead of being
  taken on every activity creation and never given back.
- mDNS registration and discovery happen once per node and are unregistered
  when it stops: a second registration with the same name failed with
  `FAILURE_ALREADY_ACTIVE` and silently killed discovery.
- The Back gesture walks the WebView history first and offers Exit/Restart
  otherwise, and the front-end can ask for the same through the
  `GhostAndroid` bridge. The page screens now have a history entry each (core
  v0.4.0), so the gesture returns to the previous screen and the dialog is left
  for the root of the app.
- The node notification carries no action button: leaving the app is what the
  Back dialog is for, and the notification can be swiped away.
- Tapping the node notification brings the running app back to the front instead
  of recreating it. The intent carried `FLAG_ACTIVITY_CLEAR_TOP`, and with the
  default `standard` launch mode that finishes the activity and starts a new one,
  so the WebView reloaded the page and the app looked like it had reset itself;
  the intent is now the launcher's own, with `ACTION_MAIN` and
  `CATEGORY_LAUNCHER`.
- `Restart` is handed over to a tap on a "Ghost Messenger stopped" notice. Since
  Android 14 an app cannot start an activity from the background — the allowed
  triggers are a visible window, the launcher and system-sent PendingIntents, and
  an alarm is not among them — so the scheduled relaunch could not land. The
  alarm is still tried as a best-effort fast path and the notice is cleared when
  the app comes back.
- Incoming messages are announced for real now. The listener the service hands
  to the core called the wrong method: inside the inner class the name
  `onIncomingMessage` resolved to the listener's own method, so every message
  was re-posted to the main thread forever and no notification was ever built.
  The service method is now `showIncomingMessage` and the call is qualified with
  `this@P2PService`.
- Only the page the node serves may load in the WebView. The check asked whether
  the URL *string* starts with `http://127.0.0.1` or contains `localhost`, which
  `http://127.0.0.1@evil.com/` and `http://127.0.0.1.evil.com/` both pass while
  they load another host — and a link like that fits in a message. Since the
  bridge is injected into every frame, a foreign page would have run with
  `window.GhostAndroid` in reach, inside the app's own UI. The gate now compares
  the parsed host and pins the node's port, and subframe navigations are refused
  outright.
- The contact list no longer comes up empty after the app is swiped away and
  reopened. The core pushed the roster over the stream only when it changed, so
  the rebuilt WebView saw none of it, and a remembered screen naming a chat could
  not be opened — the app sat on the boot console. The list is asked for when the
  page loads now, and comes from the core v0.7.1. The activity also logs the
  screen it remembers and the one it opens with, under the `GHOST` tag.
- No more flash of the contacts screen on a cold start before the boot console
  settles. The page has carried the `x-cloak` attribute from the start, but the
  stylesheet had no rule behind it, so the sections were painted in document order
  until Alpine hid all but the open one. The rule comes with the core v0.7.2.
- The welcome glow carries the boot console to the roster again. The page skipped
  it for any remembered screen, the console included, so a launch that came back
  to the console stayed there. The core v0.7.3 keeps it for every screen but a
  chat, which is the one waiting for the roster to bring its peer in.
- No second copy of the app any more. A tap on a notification while the app was
  open could land on a fresh instance of it — a new page with no logs sliding over
  the old one. Two things caused it: a restart armed an inexact alarm that started
  the activity with `CLEAR_TASK`, and it landed whenever the system felt like it,
  even into a running app; and the activity ran in the default `standard` launch
  mode, so a second launch intent could stack another copy. The alarm is gone —
  a restart ends with the notice, and its tap is the way back — and the activity
  is `singleTask`, so every tap brings the running app to the front and the page
  keeps its state.
