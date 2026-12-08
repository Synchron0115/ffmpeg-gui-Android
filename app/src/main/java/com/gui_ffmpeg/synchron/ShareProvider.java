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

    /** 把 content://com.gui_ffmpeg.synchron.files/<相对路径> 映射回真实文件
     *  export/ 前缀映射到 App 私有缓存里的导出目录（调试包等，不落公共目录） */
    private File fileFor(Uri uri) {
        String p = uri.getPath();
        if (p == null || p.length() <= 1) {
            return null;
        }
        File base = new File(BASE_DIR);
        String rel = p.substring(1);
        if (rel.startsWith("export/")) {
            base = new File(getContext().getCacheDir(), "export");
            rel = rel.substring("export/".length());
        }
        File f = new File(base, rel);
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
        // 防 TOCTOU：O_NOFOLLOW 打开后再 fstat 确认是普通文件，避免 canonical 检查后被换成符号链接
        try {
            int flags = android.system.OsConstants.O_RDONLY
                    | android.system.OsConstants.O_NOFOLLOW
                    | android.system.OsConstants.O_CLOEXEC;
            java.io.FileDescriptor fd = android.system.Os.open(f.getAbsolutePath(), flags, 0);
            android.system.StructStat st = android.system.Os.fstat(fd);
            if (!android.system.OsConstants.S_ISREG(st.st_mode)) {
                android.system.Os.close(fd);
                throw new FileNotFoundException("not a regular file");
            }
            // dup 之后原 fd 必须显式关闭：否则每次分享都漏一个 fd，多次分享会耗尽描述符
            ParcelFileDescriptor pfd = android.os.ParcelFileDescriptor.dup(fd);
            android.system.Os.close(fd);
            return pfd;
        } catch (FileNotFoundException e) {
            throw e;
        } catch (Throwable t) {
            // 个别 ROM 不支持 O_NOFOLLOW 时退回普通打开（仍是只读）
            return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
        }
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
