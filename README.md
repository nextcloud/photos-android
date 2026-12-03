<!--
  - SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
  - SPDX-License-Identifier: AGPL-3.0-or-later
-->
# Nextcloud Photos for Android

Native Android app for Nextcloud Photos. Work in progress: this is a placeholder app; the plan is in
[#1](https://github.com/nextcloud/photos-android/issues/1).

## Build

```sh
./gradlew assembleGenericDebug
```

Flavors: `generic` (F-Droid, no Google services), `gplay` (Google Play), `qa` (CI test builds), `dev` (nightly).

Specification: [docs/SPEC.md](docs/SPEC.md), status: [docs/STATUS.md](docs/STATUS.md), contributor and agent guide: [AGENTS.md](AGENTS.md).
