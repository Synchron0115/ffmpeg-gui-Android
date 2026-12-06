package com.gui_ffmpeg.synchron;

import android.content.ComponentName;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.os.IBinder;

import rikka.shizuku.Shizuku;

/**
 * Shizuku 通道：把命令交给运行在 shell uid 的 BiliShellService 执行。
 * 没有装 Shizuku / 服务没起来 / 没授权时，所有方法都安全地返回 false，不抛异常，
 * 保证纯净环境（无 root、无 Shizuku）下 App 照常运行。
 */
public final class ShizukuShell {

    private static final Object LOCK = new Object();
    private static IBiliShell remote = null;
    private static boolean binding = false;
    private static boolean bound = false;

    private static final ServiceConnection CONN = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder binder) {
            synchronized (LOCK) {
                remote = IBiliShell.Stub.asInterface(binder);
                bound = true;
                binding = false;
                LOCK.notifyAll();
            }
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            synchronized (LOCK) {
                remote = null;
                bound = false;
                LOCK.notifyAll();
            }
        }
    };

    private ShizukuShell() {
    }

    /** Shizuku 服务是否可用（已安装并运行） */
    public static boolean available() {
        try {
            return Shizuku.pingBinder();
        } catch (Throwable t) {
            return false;
        }
    }

    /** 是否已获得 Shizuku 授权 */
    public static boolean granted() {
        try {
            return available()
                    && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 申请授权（会弹 Shizuku 的授权框） */
    public static void requestPermission(int requestCode) {
        try {
            Shizuku.requestPermission(requestCode);
        } catch (Throwable ignored) {
        }
    }

    /** 绑定 user service；成功返回 true */
    private static boolean bind() {
        synchronized (LOCK) {
            if (bound && remote != null) {
                return true;
            }
            if (binding) {
                long deadline = System.currentTimeMillis() + 5000;
                while (binding && System.currentTimeMillis() < deadline) {
                    try {
                        LOCK.wait(100);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        return false;
                    }
                }
                return remote != null;
            }
            binding = true;
        }
        try {
            ComponentName cn = new ComponentName(
                    "com.gui_ffmpeg.synchron",
                    "com.gui_ffmpeg.synchron.BiliShellService");
            Shizuku.UserServiceArgs args = new Shizuku.UserServiceArgs(cn)
                    .daemon(false)
                    .processNameSuffix("bili")
                    .debuggable(false)
                    .version(33);
            Shizuku.bindUserService(args, CONN);
        } catch (Throwable t) {
            synchronized (LOCK) {
                binding = false;
            }
            return false;
        }
        synchronized (LOCK) {
            long deadline = System.currentTimeMillis() + 5000;
            while (remote == null && System.currentTimeMillis() < deadline) {
                try {
                    LOCK.wait(100);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            binding = false;
            return remote != null;
        }
    }

    /** 以 shell 身份执行命令；失败返回 null */
    public static String exec(String cmd) {
        if (!granted()) {
            return null;
        }
        if (!bind()) {
            return null;
        }
        try {
            return remote.exec(cmd);
        } catch (Throwable t) {
            synchronized (LOCK) {
                remote = null;
                bound = false;
            }
            return null;
        }
    }
}
