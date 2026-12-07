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
    private static final long BIND_TIMEOUT_MS = 20000;
    /** 最近一次失败时间：失败后本进程内优先走别的通道，别每次卡 40 秒 */
    private static volatile long lastFailAt = 0;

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

    /** 最近 10 分钟内失败过（超时/未连接）就返回 true，调用方可优先用别的通道 */
    public static boolean recentlyFailed() {
        long t = lastFailAt;
        return t != 0 && System.currentTimeMillis() - t < 10 * 60 * 1000L;
    }

    public static void resetFailure() {
        lastFailAt = 0;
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
                lastFailAt = System.currentTimeMillis();
            }
            return remote != null;
        }
    }

    /** 外层总超时：Shizuku 的 binder 调用偶尔会卡住，卡住就放弃，让调用方回落别的通道 */
    private static final long EXEC_TIMEOUT_MS = 40000;

    /** 取 Shizuku 服务端的 IShizukuService（与 API 内部走同一个 binder） */
    private static moe.shizuku.server.IShizukuService service() {
        try {
            android.os.IBinder b = rikka.shizuku.Shizuku.getBinder();
            return b == null ? null : moe.shizuku.server.IShizukuService.Stub.asInterface(b);
        } catch (Throwable t) {
            lastError = "取服务 binder 失败: " + t;
            return null;
        }
    }

    /**
     * 直接让 Shizuku 服务端开一个 shell 进程执行命令（等价于最早的 Shizuku.newProcess）。
     * 比 user service 稳：不需要拉起我们自己的 Service 进程。
     */
    public static String execViaProcess(String cmd) {
        if (!granted()) {
            lastError = "未授权或 binder 不可用";
            return null;
        }
        moe.shizuku.server.IShizukuService svc = service();
        if (svc == null) {
            return null;
        }
        android.os.ParcelFileDescriptor pfd = null;
        java.io.InputStream in = null;
        try {
            moe.shizuku.server.IRemoteProcess rp = svc.newProcess(
                    new String[]{"/system/bin/sh", "-c", cmd}, null, null);
            if (rp == null) {
                lastError = "newProcess 返回 null";
                return null;
            }
            pfd = rp.getInputStream();
            in = new android.os.ParcelFileDescriptor.AutoCloseInputStream(pfd);
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[16 * 1024];
            int n;
            int total = 0;
            while ((n = in.read(buf)) > 0) {
                bos.write(buf, 0, n);
                total += n;
                if (total > 3 * 1024 * 1024) {
                    break;
                }
            }
            int rc = rp.waitFor();
            String out = new String(bos.toByteArray(), "UTF-8");
            // 不往 stdout 里追加标记：输出要保持「干净」（封面 base64 直接解码，多一个标记就会解码失败）。
            // 退出码只在失败时记到 lastError，供「通道自检」显示。
            if (rc != 0) {
                lastError = "命令退出码 " + rc;
            } else {
                lastError = "";
            }
            return out;
        } catch (Throwable t) {
            lastError = "newProcess 失败: " + t;
            return null;
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (Exception ignored) {
                }
            }
            if (pfd != null) {
                try {
                    pfd.close();
                } catch (Exception ignored) {
                }
            }
        }
    }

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
                lastFailAt = System.currentTimeMillis();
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
        // 首选：Shizuku 服务端远程进程（不需要 user service 连接）
        String viaProcess = execViaProcess(cmd);
        if (viaProcess != null) {
            return viaProcess;
        }
        // 回退：user service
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
