<!--
  - SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
  - SPDX-License-Identifier: GPL-3.0-or-later
-->
# Nextcloud Photos for Android

Native Android app for Nextcloud Photos. Work in progress: this is a placeholder app; the plan is in
[#1](https://github.com/nextcloud/photos-android/issues/1).

## Build

```sh
./gradlew assembleGenericDebug
```

Flavors: `generic` (F-Droid, no Google services), `gplay` (Google Play), `qa` (CI test builds).
