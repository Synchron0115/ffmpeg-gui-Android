package com.gui_ffmpeg.synchron;

import android.content.Context;
import android.content.SharedPreferences;

import java.security.PrivateKey;
import java.security.cert.Certificate;

import io.github.muntashirakon.adb.AbsAdbConnectionManager;
import io.github.muntashirakon.adb.AdbStream;

/**
 * 无线调试通道：App 内直接完成 adb 配对 + 连接 + 执行 shell 命令。
 * 配对一次后密钥持久化，之后只需连接（不需要再配对）。
 * 全程不使用 root，也不需要 Shizuku。
 */
public final class BiliAdb extends AbsAdbConnectionManager {

    private static volatile BiliAdb sInstance = null;

    private final PrivateKey mPrivateKey;
    private final Certificate mCertificate;
    private final String mDeviceName;

    private BiliAdb(PrivateKey key, Certificate cert, String deviceName) {
        this.mPrivateKey = key;
        this.mCertificate = cert;
        this.mDeviceName = deviceName;
    }

    /** 取得（或创建）单例；首次会生成并保存 RSA 密钥与自签证书 */
    public static BiliAdb get(Context ctx) throws Exception {
        if (sInstance == null) {
            synchronized (BiliAdb.class) {
                if (sInstance == null) {
                    SharedPreferences sp = ctx.getSharedPreferences("bili_adb", Context.MODE_PRIVATE);
                    AdbCert.Material m;
                    String pkcs8 = sp.getString("pkcs8", null);
                    String certDer = sp.getString("cert", null);
                    String pub = sp.getString("pub", null);
                    if (pkcs8 != null && certDer != null) {
                        m = AdbCert.restore(android.util.Base64.decode(pkcs8, android.util.Base64.NO_WRAP),
                                android.util.Base64.decode(certDer, android.util.Base64.NO_WRAP),
                                pub == null ? null : android.util.Base64.decode(pub, android.util.Base64.NO_WRAP));
                    } else {
                        m = AdbCert.generate("CN=ffmpeg-gui-adb");
                        sp.edit()
                                .putString("pkcs8", android.util.Base64.encodeToString(m.pkcs8, android.util.Base64.NO_WRAP))
                                .putString("cert", android.util.Base64.encodeToString(m.certDer, android.util.Base64.NO_WRAP))
                                .putString("pub", android.util.Base64.encodeToString(m.publicKeyBlob, android.util.Base64.NO_WRAP))
                                .apply();
                    }
                    sInstance = new BiliAdb(m.privateKey, m.certificate, "ffmpeg-gui");
                    sInstance.setApi(android.os.Build.VERSION.SDK_INT);
                }
            }
        }
        return sInstance;
    }

    @Override
    protected PrivateKey getPrivateKey() {
        return mPrivateKey;
    }

    @Override
    protected Certificate getCertificate() {
        return mCertificate;
    }

    @Override
    protected String getDeviceName() {
        return mDeviceName;
    }

    /** 配对（与手机「无线调试 → 使用配对码配对设备」配合）；必须走父类实现，否则递归爆栈 */
    public boolean pair(int pairingPort, String pairingCode) {
        try {
            return super.pair(pairingPort, pairingCode);
        } catch (Throwable e) {
            return false;
        }
    }

    /** 最近一次成功连接用的端口（0 = 未知/自动发现得到的） */
    private volatile int mLastPort = 0;

    public int getLastPort() {
        return mLastPort;
    }

    /**
     * 已配对后连接：host 一般是 127.0.0.1，port 是「无线调试」页显示的端口
     */
    public boolean connect(String host, int port) {
        try {
            setHostAddress(host);
            boolean ok = connect(port);
            if (ok) {
                mLastPort = port;
            }
            return ok;
        } catch (Exception e) {
            return false;
        }
    }

    /** mDNS 自动发现并连接；成功后把发现到的端口记进 getLastPort()，供界面回填 */
    public boolean connectAuto(android.content.Context ctx, long timeoutMs) {
        try {
            boolean ok = connectTls(ctx, timeoutMs);
            if (ok) {
                mLastPort = parsePortFromHost(getHostAddress());
            }
            return ok;
        } catch (Throwable e) {
            return false;
        }
    }

    /** 从 "127.0.0.1:5555" / "127.0.0.1" 里尽量取出端口；取不到返回 0 */
    private static int parsePortFromHost(String h) {
        if (h == null) {
            return 0;
        }
        int c = h.lastIndexOf(':');
        if (c < 0 || c == h.length() - 1) {
            return 0;
        }
        try {
            return Integer.parseInt(h.substring(c + 1).trim());
        } catch (Exception e) {
            return 0;
        }
    }

    /**
     * 主动断开连接（供「断开」按钮使用）。
     * 父类的 disconnect() 会 close 掉连接，但不会清掉缓存的 host 地址与超时设置，
     * 这里一并复位，保证下次连接是干净状态。异常一律吞掉——断开失败不影响用户继续用。
     */
    public void disconnectQuietly() {
        try {
            super.disconnect();
        } catch (Throwable ignored) {
        }
        try {
            setHostAddress("127.0.0.1");
        } catch (Throwable ignored) {
        }
    }

    /** 执行一条 shell 命令并返回输出（走 adb 的 shell: 服务），默认 60 秒超时 */
    public String exec(String cmd) {
        return exec(cmd, 60000);
    }

    /** 执行 shell 命令；超时后强制关闭流，避免界面卡死 */
    public String exec(final String cmd, final long timeoutMs) {
        AdbStream stream = null;
        try {
            stream = openStream("shell:" + cmd);
            final AdbStream sref = stream;
            Thread watchdog = new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        Thread.sleep(Math.max(1000, timeoutMs));
                        try {
                            sref.close();
                        } catch (Exception ignored) {
                        }
                    } catch (InterruptedException ignored) {
                    }
                }
            });
            watchdog.setDaemon(true);
            watchdog.start();
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = stream.read(buf, 0, buf.length)) > 0) {
                bos.write(buf, 0, n);
            }
            watchdog.interrupt();
            return new String(bos.toByteArray(), "UTF-8");
        } catch (Exception e) {
            return null;
        } finally {
            if (stream != null) {
                try {
                    stream.close();
                } catch (Exception ignored) {
                }
            }
        }
    }
}
