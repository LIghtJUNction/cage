package io.github.lightjunction.cage;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Process;
import java.io.IOException;

/** Accessed from the same single-thread executor as boot restoration. */
final class NetworkControl {
    final String iface;
    final boolean ready;
    final String detail;

    private NetworkControl(String iface, boolean ready, String detail) {
        this.iface = iface;
        this.ready = ready;
        this.detail = detail;
    }

    static NetworkControl check(Context c) {
        SharedPreferences p = RestoreReceiver.preferences(c);
        if (!p.contains("restore")) return apply(c, "");
        if (!p.getBoolean("restore", false))
            return new NetworkControl("", false, "规则已停用。点击网络接口，重新启用断网。");
        String iface = RestoreReceiver.selection(c);
        OfflinePolicy.Status status = OfflinePolicy.status(c, iface);
        if (!status.locked) {
            NetworkControl block = apply(c, "");
            if (block.ready && !iface.isEmpty()) {
                return new NetworkControl("", true, "原网卡或规则不可用，已切回断网。需要联网时请重新选择接口。");
            }
            return block;
        }
        return new NetworkControl(iface, true, status.message);
    }

    static NetworkControl apply(Context c, String iface) {
        if (!CageAdminReceiver.owns(c))
            return new NetworkControl("", false, "当前资料不受 Cage 管理");
        SharedPreferences p = RestoreReceiver.preferences(c);
        // Until the new rules have been verified, the only restorable policy is offline.
        if (!p.edit().putString("interface", "").putBoolean("restore", true).commit())
            return new NetworkControl("", false, "无法保存网络策略");
        OfflinePolicy.Status status = OfflinePolicy.apply(c, iface);
        if (!iface.isEmpty() && (!status.locked || !p.edit().putString("interface", iface).commit())) {
            OfflinePolicy.Status block = OfflinePolicy.apply(c, "");
            return new NetworkControl("", block.locked, block.locked
                    ? "未能放行所选网卡。当前已阻断 IPv4 和 IPv6。" : block.message);
        }
        return new NetworkControl(iface, status.locked, status.message);
    }

    static NetworkControl remove(Context c) throws IOException {
        if (!CageAdminReceiver.owns(c)) throw new IOException("当前资料不受 Cage 管理");
        if (!RootShell.run(FirewallRules.removeScript(Process.myUid()/100000)).trim().endsWith("CAGE_OK"))
            throw new IOException("未能核验清理结果");
        if (!RestoreReceiver.preferences(c).edit().putBoolean("restore", false)
                .remove("interface").commit()) throw new IOException("无法保存停用状态");
        return new NetworkControl("", false, "防火墙已停用，工作资料内的应用可以使用系统网络。");
    }
}
