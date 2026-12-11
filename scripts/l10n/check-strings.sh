#!/bin/sh
# SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
# SPDX-License-Identifier: AGPL-3.0-or-later
#
# Checks the English source strings for Transifex (SPEC §6.5), as nextcloud/android's lint-translations workflow and
# the translation bot's checks (nextcloud/docker-ci):
# - every module's values/strings.xml is a resource in .tx/config (otherwise it is never translated)
# - every <string> is on one line (the bot's merge of stable branches reads them line by line)
# - no "..." (use "…") and no leading or trailing white space in a string
#
#   scripts/l10n/check-strings.sh
set -eu

cd "$(dirname "$0")/../.."
status=0

for file in $(git ls-files '*/src/main/res/values/strings.xml'); do
  if ! grep -qxF "source_file = $file" .tx/config; then
    echo "::error file=$file::$file is not in .tx/config; add a resource for it"
    status=1
  fi
  if grep -P '<string name' "$file" | grep -vqP '</string>'; then
    echo "::error file=$file::Strings over several lines (use \\n):"
    grep -P '<string name' "$file" | grep -vP '</string>'
    status=1
  fi
  if grep -nP '<(string|item)\b[^>]*>[^<]*\.\.\.' "$file"; then
    echo "::error file=$file::Three dots in a string; use … instead"
    status=1
  fi
  if grep -nP '<(string|item)\b[^>]*>(\s|\\n)|(\s|\\n)</(string|item)>' "$file"; then
    echo "::error file=$file::Leading or trailing white space in a string"
    status=1
  fi
done

# Resources in .tx/config whose source file is gone
for file in $(sed -n 's/^source_file = //p' .tx/config); do
  if [ ! -f "$file" ]; then
    echo "::error file=.tx/config::$file is in .tx/config but does not exist"
    status=1
  fi
done

[ $status -eq 0 ] && echo "Source strings are fine for Transifex."
exit $status
