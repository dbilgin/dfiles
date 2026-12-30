package com.dbilgin.dfiles;

import android.database.Cursor;
import android.database.MatrixCursor;
import android.os.CancellationSignal;
import android.os.ParcelFileDescriptor;
import android.provider.DocumentsContract.Document;
import android.provider.DocumentsContract.Root;
import android.provider.DocumentsProvider;
import java.io.FileNotFoundException;

// Runs in the separate instrumentation APK. Only virtual folders are exposed.
public class FixtureDocumentsProvider extends DocumentsProvider {
    @Override public boolean onCreate() { return true; }

    @Override public Cursor queryRoots(String[] projection) {
        MatrixCursor roots = new MatrixCursor(projection != null ? projection : new String[] {
            Root.COLUMN_ROOT_ID, Root.COLUMN_DOCUMENT_ID, Root.COLUMN_TITLE, Root.COLUMN_FLAGS
        });
        roots.newRow().add(Root.COLUMN_ROOT_ID, "sample")
            .add(Root.COLUMN_DOCUMENT_ID, "root")
            .add(Root.COLUMN_TITLE, "Fixture Storage")
            .add(Root.COLUMN_FLAGS, Root.FLAG_SUPPORTS_IS_CHILD);
        return roots;
    }

    private Cursor folder(String id, String[] projection) {
        MatrixCursor documents = new MatrixCursor(projection != null ? projection : new String[] {
            Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE,
            Document.COLUMN_FLAGS, Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED
        });
        if (id != null) {
            documents.newRow().add(Document.COLUMN_DOCUMENT_ID, id)
                .add(Document.COLUMN_DISPLAY_NAME, "root".equals(id) ? "Sample account" : "Test folder")
                .add(Document.COLUMN_MIME_TYPE, Document.MIME_TYPE_DIR)
                .add(Document.COLUMN_FLAGS, 0);
        }
        return documents;
    }

    @Override public Cursor queryDocument(String id, String[] projection) {
        return folder(id, projection);
    }

    @Override public Cursor queryChildDocuments(String id, String[] projection, String sort) {
        return folder("root".equals(id) ? "child" : null, projection);
    }

    @Override public boolean isChildDocument(String parent, String child) {
        return "root".equals(parent) && "child".equals(child);
    }

    @Override public ParcelFileDescriptor openDocument(String id, String mode, CancellationSignal cancellation)
            throws FileNotFoundException {
        throw new FileNotFoundException();
    }
}
