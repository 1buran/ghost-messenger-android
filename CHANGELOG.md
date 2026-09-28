# Changelog

All notable changes to this project will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

### Added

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
