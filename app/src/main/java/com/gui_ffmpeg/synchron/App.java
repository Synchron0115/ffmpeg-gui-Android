package com.gui_ffmpeg.synchron;

import android.app.Application;
import android.util.Log;

import java.io.File;
import java.io.FileWriter;

/**
 * 应用入口：装一个全局崩溃捕获，把堆栈写到输出目录的 Log/ 下，
 * 这样即使没有 logcat 也能拿到崩溃原因（v3.3 起）。
 * 同时关闭 Shizuku 的自动 Sui 初始化，避免在部分 ROM 上 ContentProvider 初始化期崩溃。
 */
public class App extends Application {

    /** 运行时确定：Android 11+ 不能用硬编码路径创建 Android/data/<pkg>，必须 getExternalFilesDir */
    static String CRASH_DIR = null;

    private void initCrashDir() {
        try {
            File d = getExternalFilesDir(null);
            File base = d != null ? d : getFilesDir();
            File dir = new File(base, "ffg-data/log");
            if (!dir.isDirectory()) {
                dir.mkdirs();
            }
            CRASH_DIR = dir.getAbsolutePath();
        } catch (Throwable ignored) {
            CRASH_DIR = null;
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        // 必须早于 ShizukuProvider.onCreate：Sui 的反射初始化在某些 ROM 上会抛异常
        try {
            rikka.shizuku.ShizukuProvider.disableAutomaticSuiInitialization();
        } catch (Throwable ignored) {
        }
        initCrashDir();
        installCrashHandler();
        // 启动标记：若进程随后崩溃，这行能证明「Application.onCreate 已经跑过」，
        // 从而把问题定位到 ContentProvider / Activity 初始化阶段
        writeStartMark();
    }

    /** 追加一行启动记录，用于区分崩溃发生在哪个初始化阶段 */
    static void writeStartMark() {
        if (CRASH_DIR == null) {
            return;
        }
        FileWriter w = null;
        try {
            File dir = new File(CRASH_DIR);
            if (!dir.isDirectory()) {
                dir.mkdirs();
            }
            w = new FileWriter(new File(dir, "start.log"), true);
            w.write(new java.util.Date() + "  Application.onCreate ok  v"
                    + android.os.Build.VERSION.SDK_INT + "\n");
            w.flush();
        } catch (Throwable ignored) {
        } finally {
            if (w != null) {
                try {
                    w.close();
                } catch (Exception ignored) {
                }
            }
        }
    }

    private void installCrashHandler() {
        final Thread.UncaughtExceptionHandler def = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            @Override
            public void uncaughtException(Thread t, Throwable e) {
                writeCrash(t, e);
                if (def != null) {
                    def.uncaughtException(t, e);
                }
            }
        });
    }

    static void writeCrash(Thread t, Throwable e) {
        if (CRASH_DIR == null) {
            return;
        }
        FileWriter w = null;
        try {
            File dir = new File(CRASH_DIR);
            if (!dir.isDirectory()) {
                dir.mkdirs();
            }
            File f = new File(dir, "crash_" + System.currentTimeMillis() + ".log");
            w = new FileWriter(f, true);
            w.write("time=" + new java.util.Date() + "\n");
            w.write("thread=" + (t == null ? "?" : t.getName()) + "\n");
            w.write(Log.getStackTraceString(e));
            w.write("\n--- cause chain ---\n");
            Throwable c = e.getCause();
            int n = 0;
            while (c != null && n < 8) {
                w.write(Log.getStackTraceString(c));
                c = c.getCause();
                n++;
            }
            w.flush();
        } catch (Throwable ignored) {
        } finally {
            if (w != null) {
                try {
                    w.close();
                } catch (Exception ignored) {
                }
            }
        }
    }
}
