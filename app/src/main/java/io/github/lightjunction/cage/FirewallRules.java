package io.github.lightjunction.cage;

import java.util.regex.Pattern;

/** Generates the same policy for interactive use and early boot. No Android dependencies. */
public final class FirewallRules {
    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9][A-Za-z0-9_.-]{0,14}");
    static final int USER_RANGE = 100_000;

    private FirewallRules() {}

    static boolean validInterface(String name) {
        // In particular, disallow iptables' trailing '+' wildcard and shell metacharacters.
        return name != null && !"lo".equals(name) && NAME.matcher(name).matches();
    }

    private static String preamble(int userId, String iface) {
        long start = (long) userId * USER_RANGE;
        long end = start + USER_RANGE - 1;
        if (userId <= 0 || end > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("Invalid work profile ID");
        }
        if (iface == null || (!iface.isEmpty() && !validInterface(iface))) {
            throw new IllegalArgumentException("Invalid network interface");
        }
        return "(\nids=" + start + "-" + end + "\niface='" + iface
                + "'\npolicy=CAGE_P" + userId + "\nguard=CAGE_G" + userId + "\n" + COMMON;
    }

    public static String applyScript(int userId, String iface) {
        return preamble(userId, iface) + CHECK + MANAGE + """
                # Block both families before replacing either exception. Never ACCEPT:
                # an allowed interface must still pass the rest of Android's firewall.
                both block || exit 1
                if ! present || ! both stage || ! both activate || ! both verify; then
                    both block || :
                    exit 1
                fi
                """ + END;
    }

    public static String verifyScript(int userId, String iface) {
        return preamble(userId, iface) + CHECK + "present && both verify || exit 1\n" + END;
    }

    public static String removeScript(int userId) {
        return preamble(userId, "") + MANAGE + """
                remove() {
                    erase "$policy" && erase "$guard"
                }
                both remove || exit 1
                """ + END;
    }

    private static final String END = "echo CAGE_OK\n)\n";

    private static final String COMMON = """
            xt() { "$family" -w 2 -t filter "$@"; }
            both() {
                result=0
                for family in iptables ip6tables; do
                    "$1" || result=1
                done
                return "$result"
            }
            jump() { echo "-A OUTPUT -m owner --uid-owner $ids -j $1"; }
            top() {
                output=$(xt -S OUTPUT) || return 1
                first=$(echo "$output" | grep '^-A OUTPUT ' | head -n 1)
                [ "$first" = "$(jump "$1")" ]
            }
            expected() {
                echo "-N $1"
                if [ -n "$2" ]; then echo "-A $1 -o $2 -j RETURN"; fi
                echo "-A $1 -j DROP"
            }
            matches() {
                rules=$(xt -S "$1") && [ "$rules" = "$(expected "$1" "$2")" ]
            }
            """;

    private static final String CHECK = """
            present() {
                [ -z "$iface" ] && return 0
                kind=$(cat "/sys/class/net/$iface/type") && [ -n "$kind" ] && [ "$kind" != 772 ]
            }
            verify() {
                top "$policy" && matches "$policy" "$iface"
            }
            """;

    private static final String MANAGE = """
            create_drop() {
                if ! xt -S "$1" >/dev/null 2>&1; then xt -N "$1" || return 1; fi
                content=$(xt -S "$1") || return 1
                if [ "$content" = "-N $1" ]; then xt -A "$1" -j DROP || return 1; fi
                matches "$1" ""
            }
            attach() {
                xt -I OUTPUT "$2" -m owner --uid-owner "$ids" -j "$1"
            }
            detach() {
                while :; do
                    entries=$(xt -S OUTPUT) || return 1
                    echo "$entries" | grep -Fxq -- "$(jump "$1")" || return 0
                    xt -D OUTPUT -m owner --uid-owner "$ids" -j "$1" || return 1
                done
            }
            # Refuse unfamiliar contents rather than flushing an unrelated chain.
            erase() {
                if ! content=$(xt -S "$1" 2>/dev/null); then
                    all=$(xt -S) || return 1
                    if echo "$all" | grep -Fxq -- "-N $1"; then return 1; fi
                    return 0
                fi
                old=$(echo "$content" | sed -n "s/^-A $1 -o \\([A-Za-z0-9_.-]*\\) -j RETURN$/\\1/p")
                if [ "$content" != "-N $1" ] && [ "$content" != "$(expected "$1" "$old")" ]; then
                    return 1
                fi
                detach "$1" || return 1
                if [ -n "$old" ]; then xt -D "$1" -o "$old" -j RETURN || return 1; fi
                if [ "$content" != "-N $1" ]; then xt -D "$1" -j DROP || return 1; fi
                xt -X "$1"
            }
            block() {
                create_drop "$guard" || return 1
                top "$guard" || attach "$guard" 1 || return 1
                top "$guard"
            }
            stage() {
                top "$guard" && erase "$policy" && create_drop "$policy" || return 1
                if [ -n "$iface" ]; then xt -I "$policy" 1 -o "$iface" -j RETURN || return 1; fi
                matches "$policy" "$iface" && attach "$policy" 2
            }
            activate() {
                output=$(xt -S OUTPUT) || return 1
                pair=$(echo "$output" | grep '^-A OUTPUT ' | head -n 2)
                [ "$pair" = "$(jump "$guard"; jump "$policy")" ] && detach "$guard"
            }
            """;
}
