package com.gui_ffmpeg.synchron;

import android.app.Service;
import android.content.Intent;
import android.os.IBinder;

import java.io.BufferedReader;
import java.io.InputStreamReader;

/**
 * Shizuku user service：由 Shizuku 以 shell 身份拉起，
 * 因此能读取其他应用的 Android/data（普通 App 进程读不到）。
 * 只做一件事：执行一条 shell 命令并返回输出（stderr 合并，末尾带 __RC__=退出码）。
 */
public class BiliShellService extends Service {

    private static final int MAX_LINES = 4000;
    private static final int MAX_CHARS = 600 * 1024;

    private final IBiliShell.Stub binder = new IBiliShell.Stub() {
        @Override
        public String exec(String cmd) {
            StringBuilder sb = new StringBuilder();
            Process p = null;
            try {
                ProcessBuilder pb = new ProcessBuilder("/system/bin/sh", "-c", cmd);
                pb.redirectErrorStream(true);
                p = pb.start();
                BufferedReader r = new BufferedReader(
                        new InputStreamReader(p.getInputStream(), "UTF-8"));
                String line;
                int n = 0;
                while ((line = r.readLine()) != null && n < MAX_LINES && sb.length() < MAX_CHARS) {
                    sb.append(line).append('\n');
                    n++;
                }
                // 读满就丢弃剩余输出，避免进程因管道写满卡死
                try {
                    r.close();
                } catch (Exception ignored) {
                }
                int rc = p.waitFor();
                sb.append("__RC__=").append(rc).append('\n');
            } catch (Throwable e) {
                sb.append("ERR ").append(e).append('\n');
                sb.append("__RC__=-1\n");
            } finally {
                if (p != null) {
                    try {
                        p.destroy();
                    } catch (Exception ignored) {
                    }
                }
            }
            return sb.toString();
        }
    };

    @Override
    public IBinder onBind(Intent intent) {
        return binder;
    }
}
