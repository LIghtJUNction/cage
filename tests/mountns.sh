#!/bin/bash
# Run the native helper on Linux against an isolated tmpfs and a disposable test process.
set -euo pipefail
cd "$(dirname "$0")/.."
test "$(id -u)" != 0 || { echo "Run as an unprivileged user." >&2; exit 1; }
work=$(mktemp -d "$PWD/tests/build.XXXXXXXX")
trap 'rm -rf "$work"' EXIT
# Substitute only the Android storage prefix. Never mount anything on host storage.
sed -e 's#"/storage/emulated/#"/tmp/emulated/#g' -e 's#"storage", false#"tmp", false#g' native/bind.c > "$work/helper.c"
gcc -std=c17 -Os -Wall -Wextra -Werror "$work/helper.c" -o "$work/helper"
first=$(awk -F: -v who="$(id -un)" '$1 == who && $3 >= 1 {print $2; exit}' /etc/subuid)
test -n "$first"
unshare --user --map-root-user --map-users=1010001:"$first":1 --mount --propagation private \
    --pid --fork --mount-proc bash -se -- "$work/helper" <<'TEST'
set -euo pipefail
test "$$" = 1
mount -t tmpfs tmpfs /tmp
cd /tmp
files=/tmp/emulated/10/Android/data/test.cage/files
mkdir -p emulated/10/Download/Example "$files"
echo original > emulated/10/Download/Example/example.txt
# The dummy app owns a separate, private mount namespace.
unshare --mount --propagation private python3 -c '
import os
os.setuid(1010001)
os.execv("/usr/bin/sleep", ["test.cage", "80"])
' &
target=$!
trap 'kill "$target" 2>/dev/null || :' EXIT
for i in {1..50}; do
    if grep -aq '^test.cage' /proc/$target/cmdline; then break; fi
    sleep .05
done
helper=$1
run() { "$helper" "$1" 1010001 test.cage Source "$2"; }
for mode in ro rw; do
    receipt=$(run "$mode" 4578616d706c65)
    echo "$receipt"
    test "$receipt" = "$(run status "$receipt")"
    test ! -f "$files/Cage/Source/example.txt"
    base=/proc/$target/root$files/Cage/Source
    test "$(cat "$base/example.txt")" = original
    if [ "$mode" = ro ]; then
        if touch "$base/write" 2>/dev/null; then exit 1; fi
    else
        touch "$base/write"
        test -f emulated/10/Download/Example/write
    fi
    test "$(run unmount "$receipt")" = detached
    test ! -e "$base/example.txt"
done
echo "Mount isolation, read-only, read-write and detach passed."
TEST
