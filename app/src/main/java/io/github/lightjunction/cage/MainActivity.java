package io.github.lightjunction.cage;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.CrossProfileApps;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Process;
import android.os.UserHandle;
import android.os.UserManager;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.*;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.function.Consumer;

public final class MainActivity extends Activity {
    static final int TREE = 12;
    private static final int INK = 0xfff4f6fa, MUTED = 0xffabb2be, BLUE = 0xffadcbff;
    private static final int MATCH = -1, WRAP = -2;
    private LinearLayout body;
    private TextView heading, detail, scope, networkRow, treesRow, action;
    private BoundaryView diagram;
    private boolean managed, busy;
    private long profileDeadline;
    private final Runnable checkProfile = this::personal;
    private NetworkControl rules;
    private int treeCount = -1;
    private String treeName;
    private boolean treeWrite;
    private MountDialogs mounts;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (state != null) {
            profileDeadline = state.getLong("profileDeadline");
            treeName = state.getString("name");
            treeWrite = state.getBoolean("write");
        }
        managed = CageAdminReceiver.owns(this);
        mounts = new MountDialogs(this);
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setOnApplyWindowInsetsListener((v, insets) -> {
            Insets b = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            int side = Math.max(dp(24), (v.getResources().getDisplayMetrics().widthPixels-dp(520))/2);
            v.setPadding(b.left+side, b.top, b.right+side, b.bottom);
            return insets;
        });
        getWindow().setDecorFitsSystemWindows(false);
        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(0, dp(20), 0, dp(24));
        scroll.addView(body, MATCH, WRAP);
        setContentView(scroll);

        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text("Cage", 24, INK);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        bar.addView(title, new LinearLayout.LayoutParams(0, WRAP, 1));
        scope = text(managed ? "工作资料  " + Process.myUid()/100000 : "个人空间", 14, MUTED);
        bar.addView(scope);
        body.addView(bar, MATCH, WRAP);
        gap(32);
        heading = text(managed ? "正在核验网络" : "独立的应用空间", 31, INK);
        heading.setAccessibilityHeading(true);
        body.addView(heading);
        gap(10);
        diagram = new BoundaryView(this);
        body.addView(diagram, MATCH, dp(164));
        gap(10);
        detail = text("", 14, MUTED);
        detail.setLineSpacing(dp(3), 1);
        detail.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        body.addView(detail);
        gap(20);
        if (managed) {
            networkRow = row("网络接口", "核验中", this::networkMenu);
            treesRow = row("目录挂载", "管理", mounts::menu);
            row("资料内的应用", "打开", this::apps);
            row("剪贴板", "LSPosed", this::clipboard);
        } else {
            diagram.show(true, false, "", 0);
            row("应用与文件", "分开存储", () -> info("应用与文件",
                    "工作资料有独立的应用数据和共享存储。Cage 复用已安装的应用程序，不复制个人空间的登录状态。两边共用设备硬件和系统版本。"));
            row("网络接口", "默认断网", () -> info("网络接口",
                    "打开工作版 Cage 并授予 Root 后，Cage 会核验 IPv4 和 IPv6 出站规则。你可以只放行一个接口。Cage 不建立 VPN。"));
            row("目录挂载", "默认只读", () -> info("目录挂载",
                    "在工作资料的系统文件选择器中挂载目录。支持新挂载接口的 Root 设备还可把 Download 子目录挂到应用进程中。"));
            row("剪贴板", "LSPosed", this::clipboard);
        }
        body.addView(new Space(this), new LinearLayout.LayoutParams(MATCH, dp(28), 1));
        action = text("", 17, 0xff102644);
        action.setGravity(Gravity.CENTER);
        action.setMinHeight(dp(54));
        action.setPadding(dp(14), dp(10), dp(14), dp(10));
        GradientDrawable pill = new GradientDrawable();
        pill.setColor(BLUE);
        pill.setCornerRadius(dp(40));
        action.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x4490a0cc), pill, null));
        body.addView(action, MATCH, WRAP);
    }

    @Override protected void onResume() {
        super.onResume();
        if (!managed) personal();
        else if (!busy) refresh();
    }

    @Override protected void onPause() {
        action.removeCallbacks(checkProfile);
        super.onPause();
    }

    private void personal() {
        action.removeCallbacks(checkProfile);
        DevicePolicyManager dpm = getSystemService(DevicePolicyManager.class);
        if (getSystemService(UserManager.class).isManagedProfile()) {
            scope.setText(R.string.foreign_scope);
            heading.setText(R.string.foreign_title);
            detail.setText(R.string.foreign_hint);
            action.setText(R.string.close);
            action.setOnClickListener(v -> finish());
            return;
        }
        CrossProfileApps cross = getSystemService(CrossProfileApps.class);
        List<UserHandle> profiles = cross.getTargetUserProfiles();
        if (profiles.size() == 1) {
            profileDeadline = 0;
            heading.setText(R.string.created_title);
            detail.setText(R.string.created_hint);
            action.setText(R.string.open_work);
            action.setOnClickListener(v -> {
                try { cross.startMainActivity(new ComponentName(this, MainActivity.class), profiles.get(0)); }
                catch (RuntimeException e) { info("打开工作资料", "请从桌面工作标签中打开带公文包标记的 Cage。"); }
            });
        } else if (android.os.SystemClock.elapsedRealtime() < profileDeadline) {
            heading.setText(R.string.waiting_title);
            detail.setText(R.string.waiting_hint);
            action.setText(R.string.recheck);
            action.setOnClickListener(v -> personal());
            action.postDelayed(checkProfile, 1000);
        } else if (dpm.isProvisioningAllowed(DevicePolicyManager.ACTION_PROVISION_MANAGED_PROFILE)) {
            heading.setText(R.string.start_title);
            detail.setText(R.string.start_hint);
            action.setText(R.string.create_profile);
            action.setOnClickListener(v -> provision());
        } else {
            heading.setText(R.string.unavailable_title);
            detail.setText(R.string.unavailable_hint);
            action.setText(R.string.recheck);
            action.setOnClickListener(v -> personal());
        }
    }

    private void provision() {
        Intent request = new Intent(DevicePolicyManager.ACTION_PROVISION_MANAGED_PROFILE)
                .putExtra(DevicePolicyManager.EXTRA_PROVISIONING_DEVICE_ADMIN_COMPONENT_NAME,
                        CageAdminReceiver.component(this));
        try { startActivityForResult(request, 11); }
        catch (RuntimeException e) { info("无法创建", "当前系统未提供工作资料设置向导。"); }
    }

    private void refresh() {
        rules = null;
        heading.setText(R.string.checking_title);
        detail.setText(R.string.checking_hint);
        diagram.show(false, false, "", treeCount);
        task(() -> NetworkControl.check(this), result -> {
            render(result);
            reloadMounts();
        });
    }

    private void render(NetworkControl state) {
        rules = state;
        boolean ok = state.ready;
        String label = state.iface.isEmpty() ? "已断网" : "仅限 " + state.iface;
        heading.setText(ok ? label : "网络未确认");
        detail.setText(state.detail);
        networkRow.setText(ok ? (state.iface.isEmpty() ? "全部阻断" : state.iface) : "检查");
        diagram.show(false, ok, state.iface, treeCount);
        action.setText(ok ? "添加应用" : "启用断网并核验");
        action.setOnClickListener(v -> {
            if (ready()) addApp();
            else change("");
        });
    }

    void reloadMounts() {
        task(() -> MountStore.list(this), all -> {
            treeCount = 0;
            for (MountStore.Mount tree : all) if (tree.available) treeCount++;
            treesRow.setText(all.isEmpty() ? "管理" : "文档 " + treeCount + "/" + all.size());
            if (rules != null) diagram.show(false, rules.ready, rules.iface, treeCount);
        });
    }

    private boolean ready() { return rules != null && rules.ready; }

    private void networkMenu() {
        String[] options = {"阻断全部接口", "选择唯一放行的接口", "重新核验", "停用并清理规则"};
        choose("网络接口", options, i -> {
            switch (i) {
                case 0 -> change("");
                case 1 -> task(OfflinePolicy::interfaces, names -> {
                    if (names.isEmpty()) { info("网络接口", "没有找到可用的非回环接口。"); return; }
                    choose("仅放行所选接口", names.toArray(new String[0]), j -> {
                        String name = names.get(j);
                        confirm("放行 " + name + "？", "该规则适用于整个工作资料。仅允许经此接口发出的 IP 流量，"
                                + "不会修改系统路由或已有 VPN。系统代发的请求可能使用其他网络。", "放行", () -> change(name));
                    });
                });
                case 2 -> refresh();
                case 3 -> confirm("停用网络隔离？", "Cage 会删除本资料的防火墙规则并停用开机恢复。已安装应用可通过系统网络联网。",
                        "停用", () -> networkTask(() -> NetworkControl.remove(this), this::render));
            }
        });
    }

    private void change(String name) {
        if (busy) return;
        heading.setText(R.string.changing_title);
        detail.setText(R.string.changing_hint);
        networkRow.setText(R.string.checking_short);
        rules = null;
        diagram.show(false, false, "", treeCount);
        task(() -> NetworkControl.apply(this, name), this::render);
    }

    private void addApp() {
        task(() -> ProfileApps.available(this), available -> {
            if (available.isEmpty()) { info("添加应用", "个人空间中没有可添加的第三方应用。"); return; }
            ListView list = new ListView(this);
            ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, new ArrayList<>(available));
            list.setAdapter(adapter);
            EditText search = field("搜索包名");
            search.addTextChangedListener(new android.text.TextWatcher() {
                public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
                public void onTextChanged(CharSequence s, int start, int before, int count) {
                    String term = s.toString().trim().toLowerCase(java.util.Locale.ROOT);
                    adapter.setNotifyOnChange(false);
                    adapter.clear();
                    for (String pkg : available) {
                        if (pkg.toLowerCase(java.util.Locale.ROOT).contains(term)) adapter.add(pkg);
                    }
                    adapter.notifyDataSetChanged();
                }
                public void afterTextChanged(android.text.Editable s) {}
            });
            LinearLayout box = form();
            box.addView(search);
            box.addView(list, MATCH, dp(310));
            AlertDialog dialog = new AlertDialog.Builder(this).setTitle("添加应用").setView(box)
                    .setNegativeButton("取消", null).show();
            list.setOnItemClickListener((parent, item, pos, id) -> {
                String pkg = adapter.getItem(pos);
                dialog.dismiss();
                confirm("添加到工作资料？", pkg + "\n\n复用程序文件，不复制个人空间的数据。", "添加",
                        () -> networkTask(() -> ProfileApps.install(this, pkg, RestoreReceiver.selection(this)),
                                s -> info("安装结果", s)));
            });
        });
    }

    private void apps() {
        task(() -> ProfileApps.installed(this), entries -> {
            if (entries.isEmpty()) { info("资料内的应用", "尚无可启动的第三方应用。"); return; }
            String[] names = new String[entries.size()];
            for (int i = 0; i < entries.size(); i++) {
                ProfileApps.App app = entries.get(i);
                names[i] = app.label + "\n" + app.packageName;
            }
            choose("打开应用", names, i -> {
                if (!ready()) { info("网络未确认", "请先启用并核验防火墙。"); return; }
                networkTask(() -> {
                    ProfileApps.launch(this, entries.get(i).packageName, RestoreReceiver.selection(this));
                    return true;
                }, ignored -> {});
            });
        });
    }

    private void clipboard() {
        info("进程剪贴板", "在 LSPosed 中启用 Cage，勾选工作资料中的目标应用，再重启目标应用。\n\n"
                + "每个进程只保留最近复制的第一项纯文本，进程退出即清空。不处理文件、链接授权或输入法内部的剪贴板。");
    }

    void pickTree(String name, boolean writable) {
        treeName = name;
        treeWrite = writable;
        try { startActivityForResult(MountStore.picker(writable), TREE); }
        catch (RuntimeException e) { info("无法选择目录", "工作资料内未找到系统文件选择器。"); }
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putLong("profileDeadline", profileDeadline);
        out.putString("name", treeName);
        out.putBoolean("write", treeWrite);
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == 11 && (result == RESULT_OK || !getSystemService(DevicePolicyManager.class)
                .isProvisioningAllowed(DevicePolicyManager.ACTION_PROVISION_MANAGED_PROFILE))) {
            profileDeadline = android.os.SystemClock.elapsedRealtime() + 30000;
        }
        if (request == TREE && result == RESULT_OK && data != null && managed) {
            String name = treeName;
            boolean writable = treeWrite;
            task(() -> MountStore.add(this, data, name, writable), mount -> {
                info("目录已挂载", "在工作资料的文件选择器中打开 " + mount.name + "。");
                refresh();
            });
        }
    }

    int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }

    LinearLayout form() {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(22), dp(10), dp(22), 0);
        return form;
    }

    EditText field(String hint) {
        EditText edit = new EditText(this);
        edit.setHint(hint);
        edit.setSingleLine();
        edit.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        return edit;
    }

    private void gap(int h) { body.addView(new Space(this), MATCH, dp(h)); }

    private TextView text(String value, float size, int color) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextColor(color);
        view.setTextSize(size);
        view.setIncludeFontPadding(false);
        return view;
    }

    private TextView row(String label, String value, Runnable open) {
        View divider = new View(this);
        divider.setBackgroundColor(0xff2a2c32);
        body.addView(divider, MATCH, 1);
        LinearLayout row = new LinearLayout(this);
        row.setMinimumHeight(dp(62));
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackgroundResource(android.R.drawable.list_selector_background);
        row.addView(text(label, 16, INK), new LinearLayout.LayoutParams(0, WRAP, 1));
        TextView subtitle = text(value, 14, MUTED);
        row.addView(subtitle);
        row.setOnClickListener(v -> { if (!busy) open.run(); });
        body.addView(row, MATCH, WRAP);
        return subtitle;
    }

    void info(String title, String message) {
        new AlertDialog.Builder(this).setTitle(title).setMessage(message).setPositiveButton("知道了", null).show();
    }

    void confirm(String title, String message, String yes, Runnable run) {
        new AlertDialog.Builder(this).setTitle(title).setMessage(message).setNegativeButton("取消", null)
                .setPositiveButton(yes, (d,w) -> run.run()).show();
    }

    void choose(String title, String[] items, Consumer<Integer> pick) {
        new AlertDialog.Builder(this).setTitle(title).setItems(items, (d,i) -> pick.accept(i))
                .setNegativeButton("取消", null).show();
    }

    private <T> void networkTask(Callable<T> work, Consumer<T> done) {
        task(work, done, true);
    }

    <T> void task(Callable<T> work, Consumer<T> done) {
        task(work, done, false);
    }

    private <T> void task(Callable<T> work, Consumer<T> done, boolean recheckOnError) {
        if (busy) return;
        busy = true;
        action.setEnabled(false);
        action.setAlpha(.55f);
        RestoreReceiver.IO.execute(() -> {
            try {
                T result = work.call();
                runOnUiThread(() -> { if (idle()) done.accept(result); });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    if (!idle()) return;
                    info("操作未完成", e.getMessage() == null ? "请重新核验当前状态。" : e.getMessage());
                    if (recheckOnError || rules == null) refresh();
                });
            }
        });
    }

    private boolean idle() {
        busy = false;
        if (isFinishing() || isDestroyed()) return false;
        action.setEnabled(true);
        action.setAlpha(1f);
        return true;
    }
}
