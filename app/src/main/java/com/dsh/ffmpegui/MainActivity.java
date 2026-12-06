package com.dsh.ffmpegui;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

public class MainActivity extends Activity {

    private TextView tvInput, tvStatus, tvLog;
    private Button btnPick, btnMp4, btnCompress, btnMp3, btnGif, btnSnap, btnFlac, btnRun, btnCancel;
    private EditText etExtra;
    private ScrollView svLog;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final StringBuilder logBuf = new StringBuilder();
    private long lastLogUpdate = 0;

    private File ffmpegBin;
    private boolean ready = false;
    private String selectedPath = null;
    private String lastPreset = null;
    private Process curProcess = null;

    private static final String OUT_DIR = "/sdcard/Download/ffmpeg-gui";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        tvInput = (TextView) findViewById(R.id.tvInput);
        tvStatus = (TextView) findViewById(R.id.tvStatus);
        tvLog = (TextView) findViewById(R.id.tvLog);
        svLog = (ScrollView) findViewById(R.id.svLog);

        btnPick = (Button) findViewById(R.id.btnPick);
        btnMp4 = (Button) findViewById(R.id.btnMp4);
        btnCompress = (Button) findViewById(R.id.btnCompress);
        btnMp3 = (Button) findViewById(R.id.btnMp3);
        btnGif = (Button) findViewById(R.id.btnGif);
        btnSnap = (Button) findViewById(R.id.btnSnap);
        btnFlac = (Button) findViewById(R.id.btnFlac);
        btnRun = (Button) findViewById(R.id.btnRun);
        btnCancel = (Button) findViewById(R.id.btnCancel);
        etExtra = (EditText) findViewById(R.id.etExtra);

        btnPick.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pickFile(Environment.getExternalStorageDirectory());
            }
        });

        btnMp4.setOnClickListener(presetClickListener("mp4"));
        btnCompress.setOnClickListener(presetClickListener("compress"));
        btnMp3.setOnClickListener(presetClickListener("mp3"));
        btnGif.setOnClickListener(presetClickListener("gif"));
        btnSnap.setOnClickListener(presetClickListener("snap"));
        btnFlac.setOnClickListener(presetClickListener("flac"));

        btnRun.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (lastPreset != null) {
                    runPreset(lastPreset);
                } else {
                    setStatus("请先点上方任一预设按钮（转MP4 / 压缩视频 / 提MP3 …）");
                }
            }
        });

        btnCancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Process p = curProcess;
                if (p != null) {
                    p.destroy();
                    setStatus("已取消");
                }
                onRunFinished();
            }
        });

        ensurePermissions();
    }

    /* ---------------- 权限与初始化 ---------------- */

    private void ensurePermissions() {
        List<String> need = new ArrayList<String>();
        if (checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            need.add(Manifest.permission.READ_EXTERNAL_STORAGE);
        }
        if (checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            need.add(Manifest.permission.WRITE_EXTERNAL_STORAGE);
        }
        if (!need.isEmpty()) {
            requestPermissions(need.toArray(new String[0]), 100);
        } else {
            initFfmpeg();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == 100) {
            boolean granted = true;
            for (int r : grantResults) {
                if (r != PackageManager.PERMISSION_GRANTED) {
                    granted = false;
                }
            }
            if (granted) {
                initFfmpeg();
            } else {
                setStatus("缺少存储权限，无法选择/写入文件（可在系统设置中授予后重启应用）");
            }
        }
    }

    private void initFfmpeg() {
        setStatus("准备中：解压内置 ffmpeg…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    File bin = new File(getFilesDir(), "ffmpeg");
                    if (!bin.exists() || bin.length() == 0) {
                        InputStream in = getAssets().open("ffmpeg");
                        OutputStream out = new FileOutputStream(bin);
                        byte[] buf = new byte[8192];
                        int n;
                        while ((n = in.read(buf)) > 0) {
                            out.write(buf, 0, n);
                        }
                        out.close();
                        in.close();
                    }
                    bin.setExecutable(true, false);
                    ffmpegBin = bin;
                    ready = true;
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            setStatus("状态：就绪（FFmpeg 9.1 已就绪）");
                        }
                    });
                } catch (Exception e) {
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            setStatus("错误：解压 ffmpeg 失败：" + e);
                        }
                    });
                }
            }
        }).start();
    }

    /* ---------------- 文件选择 ---------------- */

    private void pickFile(final File dir) {
        final File[] list = dir.listFiles();
        if (list == null) {
            toast("无法读取目录（权限不足？）：" + dir);
            return;
        }
        List<File> dirs = new ArrayList<File>();
        List<File> files = new ArrayList<File>();
        for (File f : list) {
            if (f.isDirectory()) {
                dirs.add(f);
            } else {
                files.add(f);
            }
        }
        Comparator<File> byName = new Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                return a.getName().compareToIgnoreCase(b.getName());
            }
        };
        Collections.sort(dirs, byName);
        Collections.sort(files, byName);

        final List<File> entries = new ArrayList<File>();
        final List<String> labels = new ArrayList<String>();
        entries.add(null);
        labels.add("..（上级目录）");
        for (File d : dirs) {
            entries.add(d);
            labels.add("[目录] " + d.getName());
        }
        for (File f : files) {
            entries.add(f);
            labels.add(f.getName() + "  (" + human(f.length()) + ")");
        }

        new AlertDialog.Builder(this)
                .setTitle(dir.getAbsolutePath())
                .setItems(labels.toArray(new String[0]), new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        File sel = entries.get(which);
                        if (sel == null) {
                            File parent = dir.getParentFile();
                            if (parent != null) {
                                pickFile(parent);
                            }
                        } else if (sel.isDirectory()) {
                            pickFile(sel);
                        } else {
                            selectedPath = sel.getAbsolutePath();
                            tvInput.setText(selectedPath);
                        }
                    }
                })
                .setNegativeButton("关闭", null)
                .show();
    }

    /* ---------------- 预设操作 ---------------- */

    private View.OnClickListener presetClickListener(final String preset) {
        return new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                lastPreset = preset;
                runPreset(preset);
            }
        };
    }

    private void runPreset(String preset) {
        if (!ready) {
            toast("FFmpeg 尚在准备中，请稍候");
            return;
        }
        if (selectedPath == null) {
            toast("请先点「选择文件」");
            return;
        }
        if (curProcess != null) {
            toast("已有任务在运行");
            return;
        }
        final File in = new File(selectedPath);
        if (!in.exists()) {
            toast("输入文件不存在");
            return;
        }
        String name = in.getName();
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        String safeBase = base.replaceAll("[\\\\/:*?\"<>|]", "_");

        List<String> cmd = new ArrayList<String>();
        cmd.add(ffmpegBin.getAbsolutePath());
        cmd.add("-y");
        cmd.add("-hide_banner");
        cmd.add("-i");
        cmd.add(selectedPath);

        String ext;
        if ("mp4".equals(preset)) {
            cmd.addAll(Arrays.asList("-c:v", "libx264", "-crf", "23", "-preset", "medium",
                    "-c:a", "aac", "-b:a", "128k"));
            ext = "mp4";
        } else if ("compress".equals(preset)) {
            cmd.addAll(Arrays.asList("-vf", "scale=-2:720", "-c:v", "libx264", "-crf", "28",
                    "-preset", "fast", "-c:a", "aac", "-b:a", "96k"));
            ext = "mp4";
        } else if ("mp3".equals(preset)) {
            cmd.addAll(Arrays.asList("-vn", "-c:a", "libmp3lame", "-b:a", "128k"));
            ext = "mp3";
        } else if ("gif".equals(preset)) {
            cmd.addAll(Arrays.asList("-vf", "fps=12,scale=480:-1:flags=lanczos", "-loop", "0"));
            ext = "gif";
        } else if ("snap".equals(preset)) {
            cmd.addAll(Arrays.asList("-ss", "1", "-frames:v", "1"));
            ext = "jpg";
        } else if ("flac".equals(preset)) {
            cmd.addAll(Arrays.asList("-vn", "-c:a", "flac"));
            ext = "flac";
        } else {
            toast("未知操作");
            return;
        }

        String extra = etExtra.getText().toString().trim();
        if (!extra.isEmpty()) {
            String[] parts = extra.split("\\s+");
            cmd.addAll(Arrays.asList(parts));
        }

        File outDir = new File(OUT_DIR);
        if (!outDir.exists()) {
            outDir.mkdirs();
        }
        File out = uniqueFile(new File(outDir, safeBase + "_" + preset + "." + ext));
        cmd.add(out.getAbsolutePath());

        execute(cmd, out);
    }

    private File uniqueFile(File f) {
        if (!f.exists()) {
            return f;
        }
        String name = f.getName();
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        String ext = dot > 0 ? name.substring(dot) : "";
        int i = 1;
        while (true) {
            File cand = new File(f.getParentFile(), base + "_" + i + ext);
            if (!cand.exists()) {
                return cand;
            }
            i++;
        }
    }

    /* ---------------- 执行 ---------------- */

    private void execute(final List<String> cmd, final File out) {
        logBuf.setLength(0);
        tvLog.setText("");
        setStatus("执行中…");
        btnRun.setEnabled(false);
        btnCancel.setEnabled(true);

        new Thread(new Runnable() {
            @Override
            public void run() {
                int code = -1;
                try {
                    ProcessBuilder pb = new ProcessBuilder(cmd);
                    pb.redirectErrorStream(true);
                    final Process p = pb.start();
                    curProcess = p;
                    BufferedReader r = new BufferedReader(
                            new InputStreamReader(p.getInputStream(), "UTF-8"));
                    String line;
                    while ((line = r.readLine()) != null) {
                        appendLog(line);
                    }
                    code = p.waitFor();
                } catch (Exception e) {
                    appendLog("异常：" + e);
                } finally {
                    curProcess = null;
                }
                final int exit = code;
                final boolean ok = exit == 0 && out.exists() && out.length() > 0;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        onRunFinished();
                        if (ok) {
                            setStatus("完成：" + out.getAbsolutePath() + "  (" + human(out.length()) + ")");
                            toast("完成，已保存到 Download/ffmpeg-gui/");
                        } else {
                            setStatus("失败（退出码 " + exit + "），详见下方日志");
                        }
                    }
                });
            }
        }).start();
    }

    private void onRunFinished() {
        btnRun.setEnabled(true);
        btnCancel.setEnabled(false);
    }

    private void appendLog(String line) {
        synchronized (logBuf) {
            logBuf.append(line).append('\n');
            if (logBuf.length() > 20000) {
                logBuf.delete(0, logBuf.length() - 20000);
            }
            long now = System.currentTimeMillis();
            if (now - lastLogUpdate < 120) {
                return;
            }
            lastLogUpdate = now;
            final String text = logBuf.toString();
            ui.post(new Runnable() {
                @Override
                public void run() {
                    tvLog.setText(text);
                    svLog.post(new Runnable() {
                        @Override
                        public void run() {
                            svLog.fullScroll(View.FOCUS_DOWN);
                        }
                    });
                }
            });
        }
    }

    /* ---------------- 工具 ---------------- */

    private void setStatus(String s) {
        tvStatus.setText(s);
        tvStatus.append("");
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    private static String human(long n) {
        if (n < 1024) {
            return n + "B";
        }
        if (n < 1024 * 1024) {
            return String.format("%.1fKB", n / 1024.0);
        }
        if (n < 1024L * 1024 * 1024) {
            return String.format("%.1fMB", n / 1048576.0);
        }
        return String.format("%.2fGB", n / 1073741824.0);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        Process p = curProcess;
        if (p != null) {
            p.destroy();
        }
    }
}
