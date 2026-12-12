package io.github.lightjunction.cage;

import android.app.admin.DevicePolicyManager;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.UriPermission;
import android.database.Cursor;
import android.net.Uri;
import android.os.UserManager;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/** One persisted local tree per mount, in the managed profile only. */
public final class MountStore {
    private static final int READ = Intent.FLAG_GRANT_READ_URI_PERMISSION;
    private static final int WRITE = Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
    private static final String STORAGE = "com.android.externalstorage.documents";

    private MountStore() {}

    public static final class Mount {
        public final String id, name;
        public final boolean writable, available;
        final Uri tree;
        final String root;

        private Mount(String id, String name, boolean writable, Uri tree, boolean available) {
            this.id = id;
            this.name = name;
            this.writable = writable;
            this.available = available;
            this.tree = tree;
            this.root = DocumentsContract.getTreeDocumentId(tree);
        }

        Uri document(String source) {
            return DocumentsContract.buildDocumentUriUsingTree(tree, source);
        }
    }

    static String authority(Context context) {
        return context.getPackageName() + ".documents";
    }

    public static Intent picker(boolean writable) {
        return new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
                .putExtra(Intent.EXTRA_LOCAL_ONLY, true)
                .putExtra(DocumentsContract.EXTRA_EXCLUDE_SELF, true)
                .addFlags(READ | (writable ? WRITE : 0) | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
                        | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);
    }

    private static boolean managed(Context context) {
        UserManager users = context.getSystemService(UserManager.class);
        DevicePolicyManager policy = context.getSystemService(DevicePolicyManager.class);
        return users != null && users.isManagedProfile() && policy != null
                && policy.isProfileOwnerApp(context.getPackageName());
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("mounts", Context.MODE_PRIVATE);
    }

    // Accept the local storage provider only. User-qualified, remote and recursive trees
    // must never turn Cage into a bridge to another user, network or document provider.
    private static boolean local(Uri tree) {
        return tree != null && ContentResolver.SCHEME_CONTENT.equals(tree.getScheme())
                && STORAGE.equals(tree.getAuthority()) && DocumentsContract.isTreeUri(tree)
                && tree.getPathSegments().size() == 2 && tree.getQuery() == null
                && tree.getFragment() == null && !DocumentsContract.getTreeDocumentId(tree).endsWith(":");
    }

    private static int granted(List<UriPermission> grants, Uri tree) {
        for (UriPermission grant : grants) {
            if (grant.getUri().equals(tree)) {
                return (grant.isReadPermission() ? READ : 0) | (grant.isWritePermission() ? WRITE : 0);
            }
        }
        return 0;
    }

    private static boolean directory(ContentResolver resolver, Uri tree, boolean writable) {
        Uri uri = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree));
        try (Cursor cursor = resolver.query(uri, new String[]{Document.COLUMN_MIME_TYPE,
                Document.COLUMN_FLAGS}, null, null, null)) {
            return cursor != null && cursor.moveToFirst()
                    && Document.MIME_TYPE_DIR.equals(cursor.getString(0))
                    && (!writable || (cursor.getInt(1) & Document.FLAG_DIR_SUPPORTS_CREATE) != 0);
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    private static Mount read(Context context, String id, List<UriPermission> grants, boolean probe) {
        String entry = preferences(context).getString(id, null);
        if (entry == null) return null;
        try {
            JSONObject json = new JSONObject(entry);
            Uri tree = Uri.parse(json.getString("tree"));
            if (!local(tree)) return null;
            boolean writable = json.getBoolean("write");
            int needed = READ | (writable ? WRITE : 0);
            boolean available = (granted(grants, tree) & needed) == needed
                    && (!probe || directory(context.getContentResolver(), tree, writable));
            return new Mount(id, json.getString("name"), writable, tree, available);
        } catch (JSONException | IllegalArgumentException malformed) {
            return null;
        }
    }

    static Mount lookup(Context context, String id) {
        if (!managed(context)) return null;
        return read(context, id, context.getContentResolver().getPersistedUriPermissions(), false);
    }

    /** Includes expired and temporarily unavailable trees so users can still unmount them. */
    public static List<Mount> list(Context context) {
        List<Mount> mounts = new ArrayList<>();
        if (!managed(context)) return mounts;
        List<UriPermission> grants = context.getContentResolver().getPersistedUriPermissions();
        for (String id : preferences(context).getAll().keySet()) {
            Mount mount = read(context, id, grants, true);
            if (mount != null) mounts.add(mount);
        }
        mounts.sort(Comparator.comparing(item -> item.name));
        return mounts;
    }

    public static synchronized Mount add(Context context, Intent data, String name, boolean writable)
            throws IOException {
        if (!managed(context)) throw new IOException(context.getString(R.string.mount_profile));
        Uri tree = data == null ? null : data.getData();
        if (!local(tree)) throw new IOException(context.getString(R.string.mount_local));
        int required = READ | (writable ? WRITE : 0);
        ContentResolver resolver = context.getContentResolver();
        if ((data.getFlags() & required) != required || !directory(resolver, tree, writable)) {
            throw new IOException(context.getString(R.string.mount_permission));
        }
        String root = DocumentsContract.getTreeDocumentId(tree);
        String title = name == null ? "" : name.trim();
        if (title.isEmpty()) {
            title = root.substring(Math.max(root.lastIndexOf('/'), root.indexOf(':')) + 1);
        }
        if (!MountPath.validName(title) || title.length() > 48 || title.matches("(?s).*[\\p{Cc}\\p{Cf}].*")) {
            throw new IOException(context.getString(R.string.mount_invalid_name));
        }
        for (Mount mount : list(context)) {
            if (mount.name.equalsIgnoreCase(title) || MountPath.overlaps(root, mount.root)) {
                throw new IOException(context.getString(R.string.mount_duplicate));
            }
        }
        String id = UUID.randomUUID().toString();
        try {
            String json = new JSONObject().put("name", title).put("tree", tree.toString())
                    .put("write", writable).toString();
            resolver.takePersistableUriPermission(tree, required);
            if ((granted(resolver.getPersistedUriPermissions(), tree) & required) != required
                    || !preferences(context).edit().putString(id, json).commit()) {
                preferences(context).edit().remove(id).apply();
                resolver.releasePersistableUriPermission(tree, required);
                throw new IOException(context.getString(R.string.mount_save_failed));
            }
        } catch (JSONException | RuntimeException failure) {
            throw new IOException(context.getString(R.string.mount_save_failed), failure);
        }
        resolver.notifyChange(DocumentsContract.buildRootsUri(authority(context)), null, 0);
        return new Mount(id, title, writable, tree, true);
    }

    public static synchronized void remove(Context context, String id) throws IOException {
        Mount mount = lookup(context, id);
        if (mount == null) return;
        ContentResolver resolver = context.getContentResolver();
        String authority = authority(context);
        try {
            int flags = granted(resolver.getPersistedUriPermissions(), mount.tree);
            if (flags != 0) resolver.releasePersistableUriPermission(mount.tree, flags);
            if (!preferences(context).edit().remove(id).commit()) {
                throw new IOException(context.getString(R.string.mount_remove_failed));
            }
            context.revokeUriPermission(DocumentsContract.buildTreeDocumentUri(authority, id), READ | WRITE);
            context.revokeUriPermission(DocumentsContract.buildDocumentUri(authority, id), READ | WRITE);
        } catch (RuntimeException failure) {
            throw new IOException(context.getString(R.string.mount_remove_failed), failure);
        } finally {
            resolver.notifyChange(DocumentsContract.buildRootsUri(authority), null, 0);
        }
    }
}
