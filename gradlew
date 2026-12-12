#!/bin/sh
# Text-only Gradle bootstrap for Linux/macOS. Verify the pinned distribution before unpacking.
set -eu
version=8.10.2
sha=31c55713e40233a8303827ceb42ca48a47267a0ad4bab9177123121e71524c26
home=${GRADLE_USER_HOME:-"$HOME/.gradle"}
base="$home/wrapper/dists/gradle-$version-bin"
for bin in "$base"/*/gradle-"$version"/bin/gradle; do
    if [ -x "$bin" ]; then exec "$bin" "$@"; fi
done
mkdir -p "$base"
temp=$(mktemp -d "$base/.tmp.XXXXXXXX")
trap 'rm -rf "$temp"' EXIT
zip="$temp/gradle.zip"
curl -fsSL --proto '=https' --proto-redir '=https' "https://services.gradle.org/distributions/gradle-$version-bin.zip" -o "$zip"
if command -v sha256sum >/dev/null; then hash=$(sha256sum "$zip"); else hash=$(shasum -a 256 "$zip"); fi
[ "${hash%% *}" = "$sha" ] || { echo 'Invalid Gradle checksum' >&2; exit 1; }
unzip -q "$zip" -d "$temp"
mkdir -p "$base/cage"
mv "$temp/gradle-$version" "$base/cage/"
"$base/cage/gradle-$version/bin/gradle" "$@"
