package com.gui_ffmpeg.synchron;

import android.app.Service;
import android.content.Intent;
import android.os.IBinder;

import java.io.BufferedReader;
import java.io.InputStreamReader;

/**
 * Shizuku user service：由 Shizuku 以 shell 身份拉起，
 * 因此能读取其他应用的 Android/data（普通 App 进程读不到）。
 * 只做一件事：执行一条 shell 命令并返回输出。
 */
public class BiliShellService extends Service {

    private final IBiliShell.Stub binder = new IBiliShell.Stub() {
        @Override
        public String exec(String cmd) {
            StringBuilder sb = new StringBuilder();
            Process p = null;
            try {
                p = Runtime.getRuntime().exec(new String[]{"/system/bin/sh", "-c", cmd});
                BufferedReader r = new BufferedReader(
                        new InputStreamReader(p.getInputStream(), "UTF-8"));
                String line;
                int n = 0;
                while ((line = r.readLine()) != null && n < 20000) {
                    sb.append(line).append('\n');
                    n++;
                }
                p.waitFor();
            } catch (Exception e) {
                sb.append("ERR ").append(e);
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
