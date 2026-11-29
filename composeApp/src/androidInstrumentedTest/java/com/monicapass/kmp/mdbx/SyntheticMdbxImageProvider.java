package com.monicapass.kmp.mdbx;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;

/** Test APK only. Its separate process has no target APK Kotlin runtime. */
public final class SyntheticMdbxImageProvider extends ContentProvider {
    private File image() {
        return new File(getContext().getFilesDir(), "synthetic-mdbx-fixture.png");
    }

    @Override public boolean onCreate() {
        Bitmap bitmap = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888);
        try (FileOutputStream stream = new FileOutputStream(image())) {
            bitmap.eraseColor(Color.RED);
            if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)) {
                throw new IllegalStateException("Synthetic PNG encoding failed");
            }
        } catch (IOException failure) {
            throw new IllegalStateException("Synthetic PNG creation failed", failure);
        } finally {
            bitmap.recycle();
        }
        return true;
    }

    @Override public Cursor query(Uri uri, String[] projection, String selection,
            String[] selectionArgs, String sortOrder) {
        MatrixCursor result = new MatrixCursor(new String[] {OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE});
        result.addRow(new Object[] {"extensionless", image().length()});
        return result;
    }

    @Override public String getType(Uri uri) {
        if ("slow".equals(uri.getLastPathSegment())) android.os.SystemClock.sleep(1_200);
        if ("type-failure".equals(uri.getLastPathSegment())) {
            throw new IllegalArgumentException("Synthetic optional MIME unavailable");
        }
        return "application/octet-stream";
    }

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!"r".equals(mode)) throw new FileNotFoundException("Read only synthetic fixture");
        return ParcelFileDescriptor.open(image(), ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri uri, String selection, String[] selectionArgs) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) { throw new UnsupportedOperationException(); }
}
