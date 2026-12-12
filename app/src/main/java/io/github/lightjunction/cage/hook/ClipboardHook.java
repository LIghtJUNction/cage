package io.github.lightjunction.cage.hook;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ClipboardManager.OnPrimaryClipChangedListener;
import android.os.Handler;
import android.os.Looper;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/** Covers the public ClipboardManager API, including the deprecated text methods. */
final class ClipboardHook extends XC_MethodHook {
    private final LocalClipboard local = new LocalClipboard(new Handler(Looper.getMainLooper())::post);

    static void install() {
        ClipboardHook hook = new ClipboardHook();
        List<Unhook> installed = new ArrayList<>();
        try {
            for (String name : new String[]{"getPrimaryClip", "getPrimaryClipDescription",
                    "clearPrimaryClip", "hasPrimaryClip", "getText", "hasText"}) {
                installed.add(hook.attach(name));
            }
            installed.add(hook.attach("setPrimaryClip", ClipData.class));
            installed.add(hook.attach("setText", CharSequence.class));
            installed.add(hook.attach("addPrimaryClipChangedListener", OnPrimaryClipChangedListener.class));
            installed.add(hook.attach("removePrimaryClipChangedListener", OnPrimaryClipChangedListener.class));
            XposedBridge.log("Cage: process-local text clipboard enabled.");
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            for (Unhook entry : installed) entry.unhook();
            XposedBridge.log("Cage: clipboard API incompatible, hooks removed.");
        }
    }

    private Unhook attach(String name, Class<?>... types) throws NoSuchMethodException {
        return Objects.requireNonNull(
                XposedBridge.hookMethod(ClipboardManager.class.getDeclaredMethod(name, types), this));
    }

    @Override
    protected void beforeHookedMethod(MethodHookParam param) {
        String text = local.read();
        // Short-circuit before touching app-supplied data. Never coerce a URI to text.
        param.setResult(null);
        try {
            switch (param.method.getName()) {
                case "setPrimaryClip" -> {
                    ClipData clip = (ClipData) param.args[0];
                    local.write(clip == null || clip.getItemCount() == 0
                            ? null : clip.getItemAt(0).getText());
                }
                case "setText" -> local.write((CharSequence) param.args[0]);
                case "clearPrimaryClip" -> local.write(null);
                case "getPrimaryClip" -> {
                    if (text != null) param.setResult(ClipData.newPlainText(null, text));
                }
                case "getPrimaryClipDescription" -> {
                    if (text != null) param.setResult(ClipData.newPlainText(null, text).getDescription());
                }
                case "hasPrimaryClip" -> param.setResult(text != null);
                case "getText" -> param.setResult(text);
                case "hasText" -> param.setResult(text != null && !text.isEmpty());
                case "addPrimaryClipChangedListener" -> {
                    OnPrimaryClipChangedListener listener = (OnPrimaryClipChangedListener) param.args[0];
                    if (listener != null) local.listen(listener, listener::onPrimaryClipChanged);
                }
                case "removePrimaryClipChangedListener" -> local.remove(param.args[0]);
            }
        } catch (RuntimeException e) {
            // An exception escaping a before-hook can cause Xposed to invoke the original method.
            param.setThrowable(e);
        }
    }
}
