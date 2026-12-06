package com.gui_ffmpeg.synchron;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;
import java.util.Locale;

/**
 * 极简文件分享 Provider：把输出目录下的文件以 content:// 形式安全地分享给其他应用。
 * 只读、只允许访问 /sdcard/Download/ffmpeg-gui 下的文件（防目录穿越）。
 */
public class ShareProvider extends ContentProvider {

    public static final String AUTHORITY = "com.gui_ffmpeg.synchron.files";
    private static final String BASE_DIR = "/sdcard/Download/ffmpeg-gui";

    @Override
    public boolean onCreate() {
        return true;
    }

    /** 把 content://com.gui_ffmpeg.synchron.files/<相对路径> 映射回真实文件 */
    private static File fileFor(Uri uri) {
        String p = uri.getPath();
        if (p == null || p.length() <= 1) {
            return null;
        }
        File base = new File(BASE_DIR);
        File f = new File(base, p.substring(1));
        try {
            String baseCanon = base.getCanonicalPath();
            String fCanon = f.getCanonicalPath();
            if (!fCanon.startsWith(baseCanon + File.separator)) {
                return null;
            }
            return f;
        } catch (Exception e) {
            return null;
        }
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (mode != null && !mode.startsWith("r")) {
            throw new FileNotFoundException("read-only provider");
        }
        File f = fileFor(uri);
        if (f == null || !f.exists() || !f.isFile()) {
            throw new FileNotFoundException(String.valueOf(uri));
        }
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection,
                        String[] selectionArgs, String sortOrder) {
        File f = fileFor(uri);
        if (f == null || !f.exists()) {
            return null;
        }
        if (projection == null) {
            projection = new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        }
        MatrixCursor c = new MatrixCursor(projection, 1);
        Object[] row = new Object[projection.length];
        for (int i = 0; i < projection.length; i++) {
            String col = projection[i];
            if (OpenableColumns.DISPLAY_NAME.equals(col)) {
                row[i] = f.getName();
            } else if (OpenableColumns.SIZE.equals(col)) {
                row[i] = f.length();
            } else {
                row[i] = null;
            }
        }
        c.addRow(row);
        return c;
    }

    @Override
    public String getType(Uri uri) {
        File f = fileFor(uri);
        return f == null ? "application/octet-stream" : mimeOf(f.getName());
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        return 0;
    }

    /** 常见扩展名 → MIME 类型 */
    public static String mimeOf(String name) {
        String n = name == null ? "" : name.toLowerCase(Locale.US);
        int dot = n.lastIndexOf('.');
        String ext = dot >= 0 ? n.substring(dot + 1) : "";
        if (ext.equals("zip")) {
            return "application/zip";
        } else if (ext.equals("mp4") || ext.equals("m4v")) {
            return "video/mp4";
        } else if (ext.equals("mkv")) {
            return "video/x-matroska";
        } else if (ext.equals("mov")) {
            return "video/quicktime";
        } else if (ext.equals("webm")) {
            return "video/webm";
        } else if (ext.equals("avi")) {
            return "video/x-msvideo";
        } else if (ext.equals("flv")) {
            return "video/x-flv";
        } else if (ext.equals("ts")) {
            return "video/mp2t";
        } else if (ext.equals("3gp")) {
            return "video/3gpp";
        } else if (ext.equals("mp3")) {
            return "audio/mpeg";
        } else if (ext.equals("m4a")) {
            return "audio/mp4";
        } else if (ext.equals("aac")) {
            return "audio/aac";
        } else if (ext.equals("wav")) {
            return "audio/x-wav";
        } else if (ext.equals("ogg") || ext.equals("oga")) {
            return "audio/ogg";
        } else if (ext.equals("gif")) {
            return "image/gif";
        } else if (ext.equals("jpg") || ext.equals("jpeg")) {
            return "image/jpeg";
        } else if (ext.equals("png")) {
            return "image/png";
        } else if (ext.equals("md")) {
            return "text/markdown";
        } else if (ext.equals("txt") || ext.equals("log")) {
            return "text/plain";
        }
        return "application/octet-stream";
    }
}
