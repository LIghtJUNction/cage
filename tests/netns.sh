#!/bin/bash
# Linux-only integration test. All packet filtering occurs in a disposable namespace.
set -euo pipefail
cd "$(dirname "$0")/.."
test "$(id -u)" != 0 || { echo 'Run as an unprivileged user with subordinate UIDs.' >&2; exit 1; }
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
javac -d "$work" app/src/main/java/io/github/lightjunction/cage/FirewallRules.java tests/PrintPolicy.java
java -cp "$work" PrintPolicy "$work"
first=$(awk -F: -v who="$(id -un)" '$1 == who && $3 >= 3 { print $2; exit }' /etc/subuid)
test -n "$first"
host=$(readlink /proc/self/ns/net)
unshare --user --map-root-user --map-users=1000000:"$first":1 \
  --map-users=1099999:"$((first+2))":1 --map-users=1010001:"$((first+1))":1 \
  --net --mount --propagation private --fork bash -se -- "$work" "$host" <<'TEST'
set -euo pipefail
cd "$1"
test "$(readlink /proc/self/ns/net)" != "$2"
mount -t sysfs sysfs /sys
for n in 1 2; do
    name=cageqa
    if [ "$n" = 2 ]; then name=other; fi
    ip link add "$name" type dummy
    ip link set "$name" up
    ip addr add "192.0.$n.1/24" dev "$name"
    ip -6 addr add "2001:db8:$n::1/64" dev "$name" nodad
done
send() {
    python3 - "$1" "$2" <<'PY'
import sys, socket, os
os.setuid(1010001)
n, expected = sys.argv[1:]
for family, dst in [(socket.AF_INET, f'192.0.{n}.2'), (socket.AF_INET6, f'2001:db8:{n}::2')]:
    with socket.socket(family, socket.SOCK_DGRAM) as sock:
        try:
            sock.sendto(b'Cage', (dst, 65530))
            state = 'allowed'
        except PermissionError:
            state = 'blocked'
        print(dst, state)
        assert state == expected
PY
}
send 1 allowed
sh block
send 1 blocked
send 2 blocked
sh allow
sh verify
send 1 allowed
send 2 blocked
sh remove
send 2 allowed
for family in iptables ip6tables; do
    test "$("$family" -S OUTPUT)" = "-P OUTPUT ACCEPT"
done
TEST
