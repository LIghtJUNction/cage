package io.github.lightjunction.cage;

import android.app.AlertDialog;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import java.util.List;

final class MountDialogs {
    private final MainActivity a;
    MountDialogs(MainActivity activity) { a = activity; }

    void menu() {
        a.choose("目录挂载", new String[]{"挂载到系统文件选择器", "管理文档目录", "挂载到应用路径 · Root", "核验或卸载应用路径"},
                i -> {
                    switch (i) {
                        case 0 -> treeForm();
                        case 1 -> listTrees();
                        case 2 -> pickApp();
                        case 3 -> sessions();
                    }
                });
    }

    private CheckBox writable(LinearLayout box) {
        CheckBox write = new CheckBox(a);
        write.setText("允许修改源文件");
        box.addView(write);
        return write;
    }

    private void treeForm() {
        LinearLayout box = a.form();
        EditText name = a.field("显示名称，留空使用原名");
        box.addView(name);
        CheckBox write = writable(box);
        new AlertDialog.Builder(a).setTitle("挂载文档目录").setView(box)
                .setMessage("选择工作资料中的本地子目录。其他应用可在系统文件选择器中按需获得访问权。")
                .setNegativeButton("取消", null).setPositiveButton("选择目录", (d,w) ->
                        a.pickTree(name.getText().toString(), write.isChecked())).show();
    }

    private void listTrees() {
        a.task(() -> MountStore.list(a), all -> {
            if (all.isEmpty()) { a.info("文档目录", "还没有挂载的文档目录。"); return; }
            String[] labels = new String[all.size()];
            for (int i = 0; i < all.size(); i++) {
                MountStore.Mount m = all.get(i);
                labels[i] = m.name + "  ·  " + (!m.available ? "不可用" : m.writable ? "读写" : "只读");
            }
            a.choose("管理文档目录", labels, i -> {
                MountStore.Mount m = all.get(i);
                a.confirm("卸载 " + m.name + "？", m.root + "\n\n源文件保留。已打开的文件仍可能可用。", "卸载",
                        () -> a.task(() -> { MountStore.remove(a, m.id); return true; }, ok -> a.reloadMounts()));
            });
        });
    }

    private void pickApp() {
        a.task(() -> ProfileApps.installed(a), apps -> {
            if (apps.isEmpty()) { a.info("应用路径", "请先添加并打开目标应用。"); return; }
            String[] choices = new String[apps.size()];
            for (int i = 0; i < choices.length; i++) choices[i] = apps.get(i).packageName;
            a.choose("选择已启动的应用", choices, i -> bindForm(choices[i]));
        });
    }

    private void bindForm(String pkg) {
        LinearLayout box = a.form();
        EditText source = a.field("Download 下的目录，例如 相机/旅行");
        EditText target = a.field("挂载名，例如 Photos");
        box.addView(source);
        box.addView(target);
        CheckBox write = writable(box);
        new AlertDialog.Builder(a).setTitle("应用路径挂载").setView(box)
                .setMessage(pkg + "\n\n挂载到该应用外部 files/Cage/ 下。仅当前主进程可用，重启后需重新挂载。需内核支持。")
                .setNegativeButton("取消", null).setPositiveButton("挂载", (d,w) -> {
                    String path = source.getText().toString();
                    String name = target.getText().toString().trim();
                    boolean rw = write.isChecked();
                    Runnable mount = () -> a.task(() -> BindMounts.mount(a, pkg, path, name, rw),
                            result -> a.info("应用路径", result));
                    if (rw) a.confirm("允许读写？", "该应用可能修改或删除 Download/" + path + " 下的文件。", "允许", mount);
                    else mount.run();
                }).show();
    }

    private void sessions() {
        List<String[]> records = BindMounts.records(a);
        if (records.isEmpty()) { a.info("应用路径", "没有挂载记录。"); return; }
        String[] labels = new String[records.size()];
        for (int i = 0; i < labels.length; i++) labels[i] = records.get(i)[1] + "\n" + records.get(i)[0];
        a.choose("选择挂载记录", labels, i -> {
            String pkg = records.get(i)[0], name = records.get(i)[1];
            a.choose("files/Cage/" + name, new String[]{"核验状态", "卸载此路径"}, j ->
                    a.task(() -> j == 0 ? BindMounts.status(a, pkg, name) : BindMounts.unmount(a, pkg, name),
                            result -> a.info("应用路径", result)));
        });
    }
}
