<!--
  - SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
  - SPDX-License-Identifier: AGPL-3.0-or-later
-->
# Releasing

## Version

`photos.version` (major.minor.patch) and `photos.versionBuild` in `gradle.properties` are the version of the phone, TV
and Wear apps. The version code follows nextcloud/android (build-logic `Release.kt`):

```
versionCode = major × 10 000 000 + minor × 10 000 + patch × 100 + build
```

`build` is 0–89 for betas and release candidates and 90–99 for the final release: 1.0.0 RC 1 = 10 000 001, 1.0.0 final
= 10 000 090. The Wear OS app has the phone's application id, so on Google Play it needs codes of its own: it adds
1 000 000 000. QA builds use the pull request number (the QA workflow sets it in the `qa` flavor).

## Steps

1. Raise `photos.version` / `photos.versionBuild`, add `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt`
   (at most 500 characters, plain text), and merge.
2. Tag the merge commit `v<version>` (`v1.0.0`, or `v1.0.0-rc1` for a release candidate) and push the tag.
3. The workflow [Release](../.github/workflows/release.yml) builds the signed release:
   - generic (F-Droid flavor) phone and TV APKs, attached to a **draft** GitHub release with `SHA256SUMS`;
   - gplay phone, TV and Wear OS app bundles (AAB) and APKs, in the workflow artifact `release-<tag>`.
4. Check the draft release and publish it. Upload the AABs to Google Play (phone and TV to the app's tracks, the Wear
   OS bundle to the Wear OS track) by hand.
5. F-Droid builds the generic flavor itself from the tag (fdroiddata metadata, with `fastlane/fdroid.init.gradle`); the
   listing comes from `fastlane/metadata/android/`.

## Secrets

Set in the repository's `release` environment (never in the repository):

| Secret | Content |
|---|---|
| `RELEASE_KEYSTORE_BASE64` | the keystore with the upload/signing key, `base64 -w0 release.jks` |
| `RELEASE_KEYSTORE_PASSWORD`, `RELEASE_KEY_ALIAS`, `RELEASE_KEY_PASSWORD` | its passwords and alias |
| `FIREBASE_APP_ID`, `FIREBASE_API_KEY`, `FIREBASE_PROJECT_ID`, `FIREBASE_SENDER_ID` | the Photos app's Firebase app (push in gplay, SPEC §7.21) |

Locally the same Gradle properties work (`photos.signing.storeFile`, `photos.signing.storePassword`,
`photos.signing.keyAlias`, `photos.signing.keyPassword`, `photos.firebase.*`) in `~/.gradle/gradle.properties`.
Without them release builds are unsigned.

## Store listing

The texts are strings of the app, so Transifex translates them:

- **Title:** "Nextcloud Photos" (`fastlane/metadata/android/en-US/title.txt`)
- **Short description** (≤ 80 characters): `store_short_desc` in `app/src/main/res/values/strings.xml`
- **Full description** (≤ 4000 characters): `store_full_desc`

`scripts/metadata/generate_metadata.py` writes them to `fastlane/metadata/android/<locale>/` (the translation bot runs
it after each pull; the workflow "Translations" checks that the English files match). Screenshots come from the
Roborazzi goldens: `scripts/metadata/screenshots.sh` copies them to `fastlane/metadata/android/en-US/images/`.

Google Play console (by hand):

- **Category:** Photography. **Tags:** photo gallery, cloud backup. **Contact:** android@nextcloud.com,
  https://nextcloud.com
- **Privacy policy:** [PRIVACY.md](PRIVACY.md) once approved and published on nextcloud.com
- **Data safety:** no data collected, no data shared (SPEC §12). Data is encrypted in transit (TLS; `http://` only
  after the user confirms). Users can delete their data (remove the account in the app; server data on their own
  server). Note: the gplay build contains Firebase Cloud Messaging and ML Kit (see PRIVACY.md); their device token and
  ML Kit's API metrics are "processed ephemerally / for app functionality".
- **Content rating:** no user-generated content shared with others through the app beyond the user's own server.
- **Form factors:** phone and tablet, Chromebook, Android TV (app `com.nextcloud.android.photos.tv`, its own listing),
  Wear OS (same listing as the phone).
