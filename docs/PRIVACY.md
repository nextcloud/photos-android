<!--
  - SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
  - SPDX-License-Identifier: AGPL-3.0-or-later
-->
# Privacy policy (draft)

> **Draft for review.** Nextcloud GmbH has to approve the wording before it is published (store listings link to it).
> The facts below describe what the app does (SPEC §1.2, §12); keep them in sync with the code.

Nextcloud Photos ("the app") is a client for **your own Nextcloud server**. Nextcloud GmbH does not run a service behind
the app and does not receive your photos, account data or usage data from it.

## What the app stores and where it sends it

- **Your Nextcloud server.** The app talks to the Nextcloud server(s) you sign in to: it reads and changes your photos,
  albums, tags, shares and settings there, and uploads photos and videos you choose or that automatic backup uploads.
  What happens on the server is governed by that server's operator and its privacy policy.
- **On your device.** The app keeps an index of your library, previews, copies you made available offline, the backup
  ledger, search and on-device recognition results, and its settings. App passwords are encrypted with a key in the
  Android Keystore. None of this goes into Android's cloud backup. Removing an account deletes its data from the device.
- **No analytics, no ads, no trackers, no crash reporting services** in any version of the app. Diagnostics (logs) only
  leave the device when you export and share them yourself.

## Third parties the app contacts

| Service | When | What is sent | Versions |
|---|---|---|---|
| Your Nextcloud server | always | everything the app does with your photos (see above) | all |
| OpenFreeMap (map tiles) | when you open a map (places, a photo's location) | the requested map area, your IP address | all |
| Nextcloud push proxy (`push-notifications.nextcloud.com`) and Google Firebase Cloud Messaging | when push notifications are on for an account | an encrypted device token; notifications themselves are encrypted for the device and only say that something changed | Google Play |
| Your UnifiedPush distributor (for example ntfy) | when push notifications are on and a distributor app is installed | the endpoint your server pushes to | F-Droid / generic |
| Google ML Kit (on device) | photo search by content and text, editor masks | **no photos**: recognition runs on the device with models in the app. ML Kit may send Google anonymous metrics about the use and performance of its APIs and download updates | Google Play |
| Google Cast | when you cast to a TV | the photo or video is streamed from your phone to the Cast device in your network | Google Play |
| Wear OS Data Layer (Google Play services) | when a Wear OS watch with the app is paired | a small digest of photos (thumbnails) from the phone to your watch, over Google Play services | Google Play |

The F-Droid version contains no Google Play services, Firebase, ML Kit or Cast code.

## Permissions

Photos and videos on the device (also partial access) and the location stored in them, only for backup and "on this
device" features; notifications for backup progress and push; the camera only to scan a login or TV QR code; network
access. The location of a photo comes from the photo's own metadata; the app never asks for your location.

## Children

The app is not directed at children and collects no data about anyone for Nextcloud GmbH.

## Contact

Nextcloud GmbH, Hauptmannsreute 44A, 70192 Stuttgart, Germany — privacy@nextcloud.com (to be confirmed).
