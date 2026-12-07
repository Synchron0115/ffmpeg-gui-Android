package com.gui_ffmpeg.synchron;

import android.app.Service;
import android.content.Intent;
import android.os.IBinder;

import java.io.BufferedReader;
import java.io.InputStreamReader;

/**
 * Shizuku user service：由 Shizuku 以 shell 身份拉起，
 * 因此能读取其他应用的 Android/data（普通 App 进程读不到）。
 * 只做一件事：执行一条 shell 命令并返回输出（stderr 合并）。
 * 注意：成功时输出必须是「干净」的 stdout —— 封面走 base64 直接解码，
 * 之前这里追加的 __RC__=标记会让解码失败（Shizuku 通道读不到封面的根因）。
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
                // 成功时保持输出干净；只有失败才追加一行诊断，避免污染 base64 等原始数据
                if (rc != 0) {
                    sb.append("EXIT=").append(rc).append('\n');
                }
            } catch (Throwable e) {
                sb.append("ERR ").append(e).append('\n');
                sb.append("EXIT=-1\n");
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
