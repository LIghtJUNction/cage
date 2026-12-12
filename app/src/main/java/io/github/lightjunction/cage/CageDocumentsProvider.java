package io.github.lightjunction.cage;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Binder;
import android.os.CancellationSignal;
import android.os.OperationCanceledException;
import android.os.ParcelFileDescriptor;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import android.provider.DocumentsContract.Root;
import android.provider.DocumentsProvider;

import java.io.FileNotFoundException;

/** Exposes each explicitly selected folder as a separate SAF root, with no raw file paths. */
public final class CageDocumentsProvider extends DocumentsProvider {
    private static final String[] ROOT_COLUMNS = {
            Root.COLUMN_ROOT_ID, Root.COLUMN_DOCUMENT_ID, Root.COLUMN_TITLE,
            Root.COLUMN_SUMMARY, Root.COLUMN_FLAGS, Root.COLUMN_ICON
    };
    private static final String[] DOC_COLUMNS = {
            Document.COLUMN_DOCUMENT_ID, Document.COLUMN_MIME_TYPE, Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_FLAGS, Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED
    };

    @Override public boolean onCreate() {
        return true;
    }

    private interface Action<T> {
        T run() throws FileNotFoundException;
    }

    // DocumentsProvider enforces the caller's SAF grant. Access the selected backing tree
    // with Cage's own grant only inside these callbacks and always restore Binder identity.
    private <T> T asProvider(Action<T> action) throws FileNotFoundException {
        long identity = Binder.clearCallingIdentity();
        try {
            return action.run();
        } catch (OperationCanceledException cancelled) {
            throw cancelled;
        } catch (RuntimeException | FileNotFoundException unavailable) {
            // Never include the source tree URI or its absolute path in client exceptions.
            throw new FileNotFoundException(requireContext().getString(R.string.mount_unavailable));
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
    }

    @Override public Cursor queryRoots(String[] projection) throws FileNotFoundException {
        return asProvider(() -> {
            Context context = requireContext();
            MatrixCursor result = new MatrixCursor(projection == null ? ROOT_COLUMNS : projection);
            for (MountStore.Mount mount : MountStore.list(context)) {
                if (!mount.available) continue;
                int flags = Root.FLAG_LOCAL_ONLY | Root.FLAG_SUPPORTS_IS_CHILD;
                if (mount.writable) flags |= Root.FLAG_SUPPORTS_CREATE;
                result.newRow()
                        .add(Root.COLUMN_ROOT_ID, mount.id)
                        .add(Root.COLUMN_DOCUMENT_ID, mount.id)
                        .add(Root.COLUMN_TITLE, context.getString(R.string.mount_title, mount.name))
                        .add(Root.COLUMN_SUMMARY, context.getString(mount.writable
                                ? R.string.mount_rw_summary : R.string.mount_ro_summary))
                        .add(Root.COLUMN_FLAGS, flags)
                        .add(Root.COLUMN_ICON, context.getApplicationInfo().icon);
            }
            return result;
        });
    }

    private final class Source {
        final ContentResolver resolver = requireContext().getContentResolver();
        final MountStore.Mount mount;
        final MountPath path;
        final Uri document;

        Source(String id) throws FileNotFoundException {
            path = MountPath.parse(id);
            mount = MountStore.lookup(requireContext(), path.mount);
            if (mount == null || !mount.available) throw new FileNotFoundException();
            document = mount.document(path.source(mount.root));
            if (!path.relative.isEmpty() && !DocumentsContract.isChildDocument(
                    resolver, mount.document(mount.root), document)) {
                throw new FileNotFoundException();
            }
        }

        boolean contains(String id) throws FileNotFoundException {
            MountPath child = MountPath.parse(id);
            return child.below(path) && DocumentsContract.isChildDocument(
                    resolver, document, mount.document(child.source(mount.root)));
        }

        Cursor query(String[] projection, boolean children) throws FileNotFoundException {
            MatrixCursor result = new MatrixCursor(projection == null ? DOC_COLUMNS : projection);
            Uri source = children ? DocumentsContract.buildChildDocumentsUriUsingTree(
                    mount.tree, path.source(mount.root)) : document;
            try (Cursor cursor = resolver.query(source, DOC_COLUMNS, null, null, null)) {
                if (cursor == null) throw new FileNotFoundException();
                while (cursor.moveToNext()) {
                    String raw = cursor.getString(0);
                    String id = MountPath.encode(mount.id, mount.root, raw);
                    if (children && !MountPath.parse(id).below(path)) continue;
                    if (!children && !raw.equals(path.source(mount.root))) throw new FileNotFoundException();
                    int flags = cursor.getInt(3);
                    int allowed = Document.FLAG_DIR_BLOCKS_OPEN_DOCUMENT_TREE | Document.FLAG_PARTIAL;
                    if (mount.writable) allowed |= Document.FLAG_SUPPORTS_WRITE | Document.FLAG_DIR_SUPPORTS_CREATE;
                    result.newRow()
                            .add(Document.COLUMN_DOCUMENT_ID, id)
                            .add(Document.COLUMN_MIME_TYPE, cursor.getString(1))
                            .add(Document.COLUMN_DISPLAY_NAME, id.equals(mount.id) ? mount.name : cursor.getString(2))
                            .add(Document.COLUMN_FLAGS, flags & allowed)
                            .add(Document.COLUMN_SIZE, cursor.isNull(4) ? null : cursor.getLong(4))
                            .add(Document.COLUMN_LAST_MODIFIED, cursor.isNull(5) ? null : cursor.getLong(5));
                }
            }
            if (!children && result.getCount() != 1) throw new FileNotFoundException();
            return result;
        }
    }

    @Override public boolean isChildDocument(String parentDocumentId, String documentId) {
        try {
            return asProvider(() -> new Source(parentDocumentId).contains(documentId));
        } catch (FileNotFoundException denied) {
            return false;
        }
    }

    @Override public Cursor queryDocument(String id, String[] projection) throws FileNotFoundException {
        return asProvider(() -> new Source(id).query(projection, false));
    }

    @Override public Cursor queryChildDocuments(String id, String[] projection, String sortOrder)
            throws FileNotFoundException {
        return asProvider(() -> {
            Source source = new Source(id);
            Cursor result = source.query(projection, true);
            result.setNotificationUri(source.resolver, childrenUri(id));
            return result;
        });
    }

    private Uri childrenUri(String id) {
        return DocumentsContract.buildChildDocumentsUri(MountStore.authority(requireContext()), id);
    }

    @Override public ParcelFileDescriptor openDocument(String id, String mode, CancellationSignal signal)
            throws FileNotFoundException {
        return asProvider(() -> {
            if (signal != null) signal.throwIfCanceled();
            Source source = new Source(id);
            if (!MountPath.canOpen(source.mount.writable, mode) || source.path.relative.isEmpty()) {
                throw new FileNotFoundException();
            }
            ParcelFileDescriptor file = source.resolver.openFileDescriptor(source.document, mode, signal);
            if (file == null) throw new FileNotFoundException();
            return file;
        });
    }

    @Override public String createDocument(String parentId, String mimeType, String displayName)
            throws FileNotFoundException {
        return asProvider(() -> {
            Source source = new Source(parentId);
            if (!source.mount.writable || !MountPath.validName(displayName)) throw new FileNotFoundException();
            Uri created = DocumentsContract.createDocument(
                    source.resolver, source.document, mimeType, displayName);
            if (created == null) throw new FileNotFoundException();
            String id = MountPath.encode(source.mount.id, source.mount.root,
                    DocumentsContract.getDocumentId(created));
            if (!source.contains(id)) throw new FileNotFoundException();
            source.resolver.notifyChange(childrenUri(parentId), null, 0);
            return id;
        });
    }
}
