#!/bin/bash
# Prints the text of the release page: release-page.md with this version and its changelog.
set -euo pipefail
version=$(sed -nE 's/.*versionName = "([^"]+)".*/\1/p' app/build.gradle.kts)
code=$(sed -nE 's/.*versionCode = ([0-9]+).*/\1/p' app/build.gradle.kts)
changelog="fastlane/metadata/android/es-ES/changelogs/$code.txt"
test -n "$version" && test -s "$changelog"
sed -e "s/@VERSION@/$version/g" -e "/@NOVEDADES@/{
r /dev/stdin
d
}" .github/release-page.md < <(sed -E 's/^• /- /' "$changelog"; echo)
