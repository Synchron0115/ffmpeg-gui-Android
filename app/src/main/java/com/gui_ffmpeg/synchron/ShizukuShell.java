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
    /** 最近一次失败/自检信息，给「通道自检」面板显示用 */
    private static String lastError = "";
    /** peekUserService 的返回值（0=服务已在运行） */
    private static String lastPeek = "";
    /** bind 最长等待：第一次拉起 user service 可能要好几秒 */
    private static final long BIND_TIMEOUT_MS = 15000;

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

    public static String lastError() {
        return lastError;
    }

    /** 通道自检信息（给面板显示，方便定位为什么读不到缓存） */
    public static String diagnose() {
        StringBuilder b = new StringBuilder();
        b.append("binder=").append(available());
        try {
            b.append(" svc=").append(Shizuku.getVersion());
            b.append(" latest=").append(Shizuku.getLatestServiceVersion());
            b.append(" patch=").append(Shizuku.getServerPatchVersion());
        } catch (Throwable t) {
            b.append(" verErr=").append(t.getClass().getSimpleName());
        }
        try {
            b.append(" perm=").append(Shizuku.checkSelfPermission());
        } catch (Throwable t) {
            b.append(" permErr=").append(t.getClass().getSimpleName());
        }
        try {
            b.append(" selinux=").append(Shizuku.getSELinuxContext());
        } catch (Throwable ignored) {
        }
        b.append(" peek=").append(lastPeek);
        if (lastError.length() > 0) {
            b.append("\nlastError: ").append(lastError);
        }
        return b.toString();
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
            try {
                // 只是探测状态：0 表示服务已在运行；异常也记下来，方便自检
                lastPeek = String.valueOf(Shizuku.peekUserService(args, CONN));
            } catch (Throwable t) {
                lastPeek = "异常 " + t.getClass().getSimpleName();
            }
            Shizuku.bindUserService(args, CONN);
        } catch (Throwable t) {
            lastError = "bind 异常: " + t;
            synchronized (LOCK) {
                binding = false;
                bound = false;
            }
            return false;
        }
        synchronized (LOCK) {
            long deadline = System.currentTimeMillis() + BIND_TIMEOUT_MS;
            while (remote == null && System.currentTimeMillis() < deadline) {
                try {
                    LOCK.wait(100);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            binding = false;
            // 失败时清掉状态，下次调用重新 bind（Shizuku 可能刚好没准备好）
            if (remote == null) {
                bound = false;
                lastError = "bind 超时（" + (BIND_TIMEOUT_MS / 1000) + "s 内服务未连接，peek="
                        + lastPeek + "）";
            }
            return remote != null;
        }
    }

    /** 外层总超时：Shizuku 的 binder 调用偶尔会卡住，卡住就放弃，让调用方回落别的通道 */
    private static final long EXEC_TIMEOUT_MS = 40000;

    /** 以 shell 身份执行命令；失败返回 null */
    public static String exec(final String cmd) {
        final String[] box = new String[1];
        final boolean[] done = new boolean[1];
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                String r = null;
                try {
                    r = execInternal(cmd);
                } catch (Throwable ignored) {
                }
                synchronized (box) {
                    box[0] = r;
                    done[0] = true;
                    box.notifyAll();
                }
            }
        });
        t.setDaemon(true);
        t.start();
        synchronized (box) {
            long deadline = System.currentTimeMillis() + EXEC_TIMEOUT_MS;
            while (!done[0] && System.currentTimeMillis() < deadline) {
                try {
                    box.wait(200);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            if (!done[0]) {
                lastError = "exec 超时（" + (EXEC_TIMEOUT_MS / 1000) + "s，Shizuku binder 卡住）";
                return null;
            }
            return box[0];
        }
    }

    private static String execInternal(String cmd) {
        if (!granted()) {
            lastError = "未授权或 binder 不可用";
            return null;
        }
        if (!bind()) {
            // 第二次再试：第一次拉起 user service 可能刚好失败/超时
            synchronized (LOCK) {
                bound = false;
                remote = null;
            }
            if (!bind()) {
                return null;
            }
        }
        try {
            String out = remote.exec(cmd);
            if (out == null) {
                lastError = "服务返回 null";
            } else {
                lastError = "";
            }
            return out;
        } catch (Throwable t) {
            lastError = "exec 异常: " + t;
            synchronized (LOCK) {
                remote = null;
                bound = false;
            }
            return null;
        }
    }
}
