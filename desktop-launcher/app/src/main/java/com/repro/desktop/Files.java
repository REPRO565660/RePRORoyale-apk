package com.repro.desktop;

import android.content.*;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.*;

/** Отдаёт выбранный файл другому приложению. Закрыт для всех, кому рабочий стол сам не выдал временный доступ. */
public final class Files extends ContentProvider {
    static Uri uri(File f) { return new Uri.Builder().scheme("content").authority("com.repro.desktop.files").path(f.getAbsolutePath()).build(); }
    private File file(Uri u) throws FileNotFoundException {
        try {
            File f = new File(u.getPath()).getCanonicalFile(); String p = f.getPath();
            if (!p.startsWith("/storage/") || !f.isFile()) throw new FileNotFoundException(p); return f;
        } catch (FileNotFoundException e) { throw e; } catch (IOException e) { throw new FileNotFoundException(e.getMessage()); }
    }
    @Override public boolean onCreate() { return true; }
    @Override public ParcelFileDescriptor openFile(Uri u, String mode) throws FileNotFoundException {
        if (!"r".equals(mode)) throw new FileNotFoundException("Только чтение"); return ParcelFileDescriptor.open(file(u), ParcelFileDescriptor.MODE_READ_ONLY);
    }
    @Override public String getType(Uri u) { return U.mime(new File(u.getPath())); }
    @Override public Cursor query(Uri u, String[] pr, String s, String[] a, String o) {
        MatrixCursor c = new MatrixCursor(pr != null ? pr : new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE});
        try { File f = file(u); MatrixCursor.RowBuilder r = c.newRow(); for (String n : c.getColumnNames()) r.add(n.equals(OpenableColumns.DISPLAY_NAME) ? f.getName() : n.equals(OpenableColumns.SIZE) ? (Object) f.length() : null); } catch (IOException ignored) { }
        return c;
    }
    @Override public Uri insert(Uri u, ContentValues v) { return null; }
    @Override public int delete(Uri u, String s, String[] a) { return 0; }
    @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
}
