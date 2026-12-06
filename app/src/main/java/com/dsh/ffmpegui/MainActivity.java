package com.dsh.ffmpegui;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ContentResolver;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.database.Cursor;
import android.graphics.Paint;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.DocumentsContract;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity {

    /* ---------- 常量 ---------- */
    private static final String OUT_DIR = "/sdcard/Download/ffmpeg-gui";
    private static final int REQ_FILE = 100;
    private static final int REQ_TREE = 101;
    private static final int REQ_MULTI = 102;

    private static final int ACT_NONE = 0;
    private static final int ACT_BILI_V = 1;
    private static final int ACT_BILI_A = 2;
    private static final int ACT_MUSIC_V = 3;
    private static final int ACT_MUSIC_A = 4;

    private static final String[] VIDEO_EXT = {".mp4", ".mkv", ".mov", ".webm", ".avi", ".flv", ".m4v", ".ts", ".3gp", ".wmv"};

    /* ---------- 控件 ---------- */
    private TextView tvInput, tvStatus, tvLog, tvLink;
    private Button btnPick, btnPickFolder, btnInfo, btnAudio, btnCompress, btnGif, btnSnap, btnTest10;
    private Button btnBili, btnConcat, btnMusic, btnBatchMp3, btnBatchCompress, btnRun, btnCancel, btnClear;
    private EditText etExtra, etFullCmd;
    private ScrollView svLog;

    /* ---------- 状态 ---------- */
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final StringBuilder logBuf = new StringBuilder();
    private long lastLogUpdate = 0;

    private File ffmpegBin;
    private boolean ready = false;
    private volatile boolean running = false;
    private String selectedPath = null;
    private String selectedFolder = null;
    private String biliVideo = null;
    private String biliAudio = null;
    private String musicVideo = null;
    private String musicAudio = null;
    private int pendingAction = ACT_NONE;
    private volatile Process curProcess = null;
    private boolean selfTested = false;

    /** 自检：把 ffmpeg 状态写入 /sdcard/Download/ffmpeg-gui/selftest.txt */
    private void selfTest() {
        StringBuilder sb = new StringBuilder();
        try {
            java.io.File logf = new java.io.File("/sdcard/Download/ffmpeg-gui/selftest.txt");
            logf.getParentFile().mkdirs();
            if (ffmpegBin == null) {
                sb.append("ffmpegBin=null");
            } else {
                sb.append("path=").append(ffmpegBin.getAbsolutePath()).append("\n");
                sb.append("exists=").append(ffmpegBin.exists()).append("\n");
                sb.append("size=").append(ffmpegBin.length()).append(" (want 11154832)\n");
                sb.append("canExec=").append(ffmpegBin.canExecute()).append("\n");
                sb.append("canRead=").append(ffmpegBin.canRead()).append("\n");
                sb.append("setExec=").append(ffmpegBin.setExecutable(true, false)).append("\n");
                ProcessBuilder pb = new ProcessBuilder(ffmpegBin.getAbsolutePath(), "-version");
                pb.redirectErrorStream(true);
                Process p = pb.start();
                java.io.BufferedReader r = new java.io.BufferedReader(
                        new java.io.InputStreamReader(p.getInputStream(), "UTF-8"));
                String line; int n = 0;
                while ((line = r.readLine()) != null && n < 5) {
                    sb.append("OUT: ").append(line).append("\n"); n++;
                }
                sb.append("exit=").append(p.waitFor());
            }
        } catch (Throwable e) {
            sb.append("EXCEPTION: ").append(e);
            Throwable c = e.getCause();
            while (c != null) { sb.append("\n  cause: ").append(c); c = c.getCause(); }
        }
        try {
            java.io.FileOutputStream fos = new java.io.FileOutputStream(
                    "/sdcard/Download/ffmpeg-gui/selftest.txt");
            fos.write(sb.toString().getBytes("UTF-8"));
            fos.close();
        } catch (Throwable ignored) { }
        appLog("[自检] 结果已写入 selftest.txt");
    }

    private void appLog(String m) {
        appendLog(m);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        tvInput = (TextView) findViewById(R.id.tvInput);
        tvStatus = (TextView) findViewById(R.id.tvStatus);
        tvLog = (TextView) findViewById(R.id.tvLog);
        tvLink = (TextView) findViewById(R.id.tvLink);
        svLog = (ScrollView) findViewById(R.id.svLog);
        btnPick = (Button) findViewById(R.id.btnPick);
        btnPickFolder = (Button) findViewById(R.id.btnPickFolder);
        btnInfo = (Button) findViewById(R.id.btnInfo);
        btnAudio = (Button) findViewById(R.id.btnAudio);
        btnCompress = (Button) findViewById(R.id.btnCompress);
        btnGif = (Button) findViewById(R.id.btnGif);
        btnSnap = (Button) findViewById(R.id.btnSnap);
        btnTest10 = (Button) findViewById(R.id.btnTest10);
        btnBili = (Button) findViewById(R.id.btnBili);
        btnConcat = (Button) findViewById(R.id.btnConcat);
        btnMusic = (Button) findViewById(R.id.btnMusic);
        btnBatchMp3 = (Button) findViewById(R.id.btnBatchMp3);
        btnBatchCompress = (Button) findViewById(R.id.btnBatchCompress);
        btnRun = (Button) findViewById(R.id.btnRun);
        btnCancel = (Button) findViewById(R.id.btnCancel);
        btnClear = (Button) findViewById(R.id.btnClear);
        etExtra = (EditText) findViewById(R.id.etExtra);
        etFullCmd = (EditText) findViewById(R.id.etFullCmd);

        tvLink.setPaintFlags(tvLink.getPaintFlags() | Paint.UNDERLINE_TEXT_FLAG);

        btnPick.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startPickFile(ACT_NONE);
            }
        });
        btnPickFolder.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startPickTree();
            }
        });
        btnInfo.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                doInfo();
            }
        });
        btnAudio.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                doSingle("audio");
            }
        });
        btnCompress.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                doSingle("compress");
            }
        });
        btnGif.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                doSingle("gif");
            }
        });
        btnSnap.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                doSingle("snap");
            }
        });
        btnTest10.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                doSingle("test10");
            }
        });
        btnBili.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                doBiliStart();
            }
        });
        btnConcat.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startPickMulti();
            }
        });
        btnMusic.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                doMusicStart();
            }
        });
        btnBatchMp3.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                doBatch("mp3");
            }
        });
        btnBatchCompress.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                doBatch("compress");
            }
        });
        btnRun.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                runFullCommand(etFullCmd.getText().toString());
            }
        });
        btnCancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Process p = curProcess;
                if (p != null) {
                    p.destroy();
                    appendLog("[已请求取消]");
                }
            }
        });
        btnClear.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                synchronized (logBuf) {
                    logBuf.setLength(0);
                }
                tvLog.setText("");
                setStatus("日志已清空");
            }
        });
        tvLink.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, WebActivity.class));
            }
        });

        ensurePermissions();
        checkIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        checkIntent(intent);
    }

    private void checkIntent(Intent intent) {
        if (intent == null) {
            return;
        }
        String cmd = intent.getStringExtra("run_cmd");
        if (cmd != null && cmd.length() > 0) {
            intent.removeExtra("run_cmd");
            runFullCommand(cmd);
        }
    }

    /* ---------- 权限与准备 ---------- */

    private void ensurePermissions() {
        List<String> need = new ArrayList<String>();
        if (checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            need.add(Manifest.permission.READ_EXTERNAL_STORAGE);
        }
        if (checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            need.add(Manifest.permission.WRITE_EXTERNAL_STORAGE);
        }
        if (!need.isEmpty()) {
            requestPermissions(need.toArray(new String[0]), 200);
        } else {
            initFfmpeg();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == 200) {
            initFfmpeg();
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
                    new File(OUT_DIR).mkdirs();   // 确保交付目录存在
                    ready = true;
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            setStatus("状态：就绪 · 可选文件后用上方按钮，或点底部「ffmpeg指令集大全」");
                            if (!selfTested) {
                                selfTested = true;
                                selfTest();
                            }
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

    /* ---------- 系统文件选择器（SAF） ---------- */

    private void startPickFile(int action) {
        pendingAction = action;
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        startActivityForResult(i, REQ_FILE);
    }

    private void startPickMulti() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        startActivityForResult(i, REQ_MULTI);
    }

    private void startPickTree() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        startActivityForResult(i, REQ_TREE);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null) {
            return;
        }
        Uri uri = data.getData();
        if (requestCode == REQ_FILE) {
            if (uri == null) {
                return;
            }
            String path = resolveInput(uri);
            if (path == null) {
                toast("无法获取文件路径");
                return;
            }
            handlePicked(path);
        } else if (requestCode == REQ_TREE) {
            if (uri == null) {
                return;
            }
            String dir = treeToPath(uri);
            if (dir == null || !new File(dir).isDirectory()) {
                toast("无法解析文件夹路径（仅支持本机存储）");
                return;
            }
            selectedFolder = dir;
            tvInput.setText("文件夹：" + dir);
            setStatus("已选择文件夹：" + dir + "（点批量按钮开始）");
        } else if (requestCode == REQ_MULTI) {
            List<String> paths = new ArrayList<String>();
            ClipData clip = data.getClipData();
            if (clip != null) {
                for (int i = 0; i < clip.getItemCount(); i++) {
                    String p = resolveInput(clip.getItemAt(i).getUri());
                    if (p != null) {
                        paths.add(p);
                    }
                }
            } else if (uri != null) {
                String p = resolveInput(uri);
                if (p != null) {
                    paths.add(p);
                }
            }
            if (paths.isEmpty()) {
                toast("没有可用的文件");
                return;
            }
            doConcat(paths);
        }
    }

    private void handlePicked(String path) {
        int act = pendingAction;
        pendingAction = ACT_NONE;
        if (act == ACT_BILI_V) {
            biliVideo = path;
            setStatus("已选视频，请选择音频文件（aac/m4a）…");
            startPickFile(ACT_BILI_A);
        } else if (act == ACT_BILI_A) {
            biliAudio = path;
            doBiliMerge();
        } else if (act == ACT_MUSIC_V) {
            musicVideo = path;
            setStatus("已选视频，请选择要加的背景音乐…");
            startPickFile(ACT_MUSIC_A);
        } else if (act == ACT_MUSIC_A) {
            musicAudio = path;
            doMusicMix();
        } else {
            selectedPath = path;
            tvInput.setText(path);
            setStatus("已选择：" + path);
        }
    }

    /** content:// 转真实路径（本机存储有效），失败返回 null */
    private String uriToPath(Uri uri) {
        String scheme = uri.getScheme();
        if (scheme == null || "file".equals(scheme)) {
            return uri.getPath();
        }
        try {
            Cursor c = getContentResolver().query(uri,
                    new String[]{MediaStore.MediaColumns.DATA}, null, null, null);
            if (c != null) {
                try {
                    if (c.moveToFirst()) {
                        String p = c.getString(0);
                        if (p != null && new File(p).canRead()) {
                            return p;
                        }
                    }
                } finally {
                    c.close();
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    /** 复制 content:// 到应用私有缓存（拿不到真实路径时） */
    private String copyToCache(Uri uri) {
        try {
            String name = "input";
            Cursor c = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null);
            if (c != null) {
                try {
                    if (c.moveToFirst()) {
                        String n = c.getString(0);
                        if (n != null && n.length() > 0) {
                            name = n;
                        }
                    }
                } finally {
                    c.close();
                }
            }
            File dst = new File(getCacheDir(), System.currentTimeMillis() + "_" + name);
            InputStream in = getContentResolver().openInputStream(uri);
            if (in == null) {
                return null;
            }
            OutputStream out = new FileOutputStream(dst);
            byte[] buf = new byte[65536];
            int n;
            setStatus("正在复制所选文件到应用空间…");
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            out.close();
            in.close();
            return dst.getAbsolutePath();
        } catch (Exception e) {
            appendLog("复制失败: " + e);
            return null;
        }
    }

    private String resolveInput(Uri uri) {
        String p = uriToPath(uri);
        if (p != null) {
            return p;
        }
        return copyToCache(uri);
    }

    /** 文件夹选择：tree uri → 本机路径 */
    private String treeToPath(Uri treeUri) {
        try {
            String id = DocumentsContract.getTreeDocumentId(treeUri);
            if (id == null) {
                return null;
            }
            if (id.startsWith("primary:")) {
                String sub = id.substring("primary:".length());
                if (sub.startsWith("/")) {
                    sub = sub.substring(1);
                }
                return sub.isEmpty() ? "/storage/emulated/0/" : "/storage/emulated/0/" + sub;
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    /* ---------- 单文件工具 ---------- */

    private List<String> newCmd() {
        List<String> cmd = new ArrayList<String>();
        cmd.add(ffmpegBin.getAbsolutePath());
        cmd.add("-y");
        cmd.add("-hide_banner");
        return cmd;
    }

    private void doInfo() {
        if (!checkReady()) {
            return;
        }
        if (selectedPath == null) {
            toast("请先选择文件");
            return;
        }
        final File in = new File(selectedPath);
        running = true;
        setStatus("属性信息：正在读取 " + in.getName() + " …");
        new Thread(new Runnable() {
            @Override
            public void run() {
                final StringBuilder out = new StringBuilder();
                try {
                    List<String> cmd = newCmd();
                    cmd.addAll(Arrays.asList("-i", selectedPath));
                    ProcessBuilder pb = new ProcessBuilder(cmd);
                    pb.redirectErrorStream(true);
                    Process p = pb.start();
                    BufferedReader r = new BufferedReader(
                            new InputStreamReader(p.getInputStream(), "UTF-8"));
                    String line;
                    while ((line = r.readLine()) != null) {
                        out.append(line).append('\n');
                        appendLog(line);
                    }
                    p.waitFor();
                } catch (Exception e) {
                    out.append("执行异常: ").append(e).append('\n');
                }
                String md = buildInfoMd(in, out.toString());
                File dir = new File(OUT_DIR);
                dir.mkdirs();
                String base = in.getName();
                int dot = base.lastIndexOf('.');
                if (dot > 0) {
                    base = base.substring(0, dot);
                }
                final File mdFile = new File(dir, "属性_" + base + "_" + ts() + ".md");
                try {
                    FileOutputStream fos = new FileOutputStream(mdFile);
                    fos.write(md.getBytes("UTF-8"));
                    fos.close();
                } catch (Exception e) {
                    appendLog("写 md 失败: " + e);
                }
                running = false;
                final String mdPath = mdFile.getAbsolutePath();
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (mdFile.exists()) {
                            setStatus("属性信息已生成：" + mdPath);
                            Intent i = new Intent(MainActivity.this, MdActivity.class);
                            i.putExtra("md_file", mdPath);
                            i.putExtra("title", in.getName() + " · 属性");
                            i.putExtra("dark", isNight());
                            startActivity(i);
                        } else {
                            setStatus("属性信息生成失败，见日志");
                        }
                    }
                });
            }
        }).start();
    }

    /** 是否处于系统深色模式 */
    private boolean isNight() {
        int mode = getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return mode == Configuration.UI_MODE_NIGHT_YES;
    }

    /** 由 ffmpeg 输出构造 Markdown 属性报告 */
    private String buildInfoMd(File in, String ffOut) {
        StringBuilder md = new StringBuilder();
        md.append("# 媒体属性信息\n\n");
        md.append("- **文件**：").append(in.getAbsolutePath()).append("\n");
        md.append("- **文件名**：").append(in.getName()).append("\n");
        md.append("- **大小**：").append(human(in.length()))
                .append("（").append(in.length()).append(" 字节）\n");
        md.append("- **生成时间**：").append(ts()).append("\n\n");

        md.append("## 关键信息\n\n");
        boolean any = false;
        for (String line : ffOut.split("\n")) {
            String t = line.trim();
            if (t.startsWith("Duration:") || t.startsWith("Stream #") || t.startsWith("Metadata:")) {
                md.append("- `").append(t).append("`\n");
                any = true;
            }
        }
        if (!any) {
            md.append("- （未提取到关键行，见下方完整输出）\n");
        }

        md.append("\n## FFmpeg 完整输出\n\n```\n").append(ffOut).append("```\n");
        return md.toString();
    }

    private void doSingle(String preset) {
        if (!checkReady()) {
            return;
        }
        if (selectedPath == null) {
            toast("请先选择文件");
            return;
        }
        File in = new File(selectedPath);
        if (!in.exists()) {
            toast("输入文件不存在");
            return;
        }
        String name = in.getName();
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        base = base.replaceAll("[\\\\/:*?\"<>|]", "_");

        List<String> cmd = newCmd();
        cmd.addAll(Arrays.asList("-i", selectedPath));
        String ext;
        if ("audio".equals(preset)) {
            cmd.addAll(Arrays.asList("-vn", "-c:a", "libmp3lame", "-b:a", "192k"));
            ext = "mp3";
        } else if ("compress".equals(preset)) {
            cmd.addAll(Arrays.asList("-vf", "scale=-2:720", "-c:v", "libx264", "-crf", "28",
                    "-preset", "fast", "-c:a", "aac", "-b:a", "96k"));
            ext = "mp4";
        } else if ("gif".equals(preset)) {
            cmd.addAll(Arrays.asList("-vf",
                    "fps=12,scale=480:-1:flags=lanczos,split[s0][s1];[s0]palettegen[p];[s1][p]paletteuse"));
            ext = "gif";
        } else if ("snap".equals(preset)) {
            cmd.addAll(Arrays.asList("-ss", "1", "-frames:v", "1"));
            ext = "jpg";
        } else if ("test10".equals(preset)) {
            cmd.addAll(Arrays.asList("-t", "10", "-c:v", "libx264", "-crf", "28", "-preset", "fast"));
            ext = "mp4";
        } else {
            toast("未知操作");
            return;
        }
        addExtra(cmd);
        File out = uniqueFile(new File(OUT_DIR, base + "_" + preset + "." + ext));
        cmd.add(out.getAbsolutePath());
        executeAsync(cmd, out, presetName(preset));
    }

    private String presetName(String p) {
        if ("audio".equals(p)) return "提取音频";
        if ("compress".equals(p)) return "压缩视频";
        if ("gif".equals(p)) return "转GIF";
        if ("snap".equals(p)) return "截图";
        if ("test10".equals(p)) return "试转10秒";
        if ("mp3".equals(p)) return "转MP3";
        return p;
    }

    private void addExtra(List<String> cmd) {
        String extra = etExtra.getText().toString().trim();
        if (!extra.isEmpty()) {
            cmd.addAll(Arrays.asList(extra.split("\\s+")));
        }
    }

    /* ---------- B 站合成 / 配乐 ---------- */

    private void doBiliStart() {
        if (!checkReady()) {
            return;
        }
        biliVideo = null;
        biliAudio = null;
        setStatus("B站合成：请选择视频文件（video.m4s 或 mp4）…");
        startPickFile(ACT_BILI_V);
    }

    private void doBiliMerge() {
        List<String> cmd = newCmd();
        cmd.addAll(Arrays.asList("-i", biliVideo, "-i", biliAudio, "-c", "copy"));
        File out = uniqueFile(new File(OUT_DIR, "B站合成_" + ts() + ".mp4"));
        cmd.add(out.getAbsolutePath());
        executeAsync(cmd, out, "B站合成");
    }

    private void doMusicStart() {
        if (!checkReady()) {
            return;
        }
        musicVideo = null;
        musicAudio = null;
        setStatus("加背景音：请选择视频文件…");
        startPickFile(ACT_MUSIC_V);
    }

    private void doMusicMix() {
        List<String> cmd = newCmd();
        cmd.addAll(Arrays.asList("-i", musicVideo, "-i", musicAudio,
                "-map", "0:v", "-map", "1:a", "-shortest", "-c:v", "copy", "-c:a", "aac"));
        File out = uniqueFile(new File(OUT_DIR, "配乐_" + ts() + ".mp4"));
        cmd.add(out.getAbsolutePath());
        executeAsync(cmd, out, "加背景音");
    }

    /* ---------- 视频拼接 ---------- */

    private void doConcat(final List<String> paths) {
        if (!checkReady()) {
            return;
        }
        if (paths.size() < 2) {
            toast("拼接至少需要 2 个文件");
            return;
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    File listFile = new File(getCacheDir(), "concat_list.txt");
                    OutputStreamWriter w = new OutputStreamWriter(new FileOutputStream(listFile), "UTF-8");
                    for (String p : paths) {
                        String esc = p.replace("'", "'\\''");
                        w.write("file '" + esc + "'\n");
                    }
                    w.close();
                    List<String> cmd = newCmd();
                    cmd.addAll(Arrays.asList("-f", "concat", "-safe", "0",
                            "-i", listFile.getAbsolutePath(), "-c", "copy"));
                    File out = uniqueFile(new File(OUT_DIR, "拼接_" + ts() + ".mp4"));
                    cmd.add(out.getAbsolutePath());
                    appendLog("[拼接] 共 " + paths.size() + " 个文件");
                    executeBlocking(cmd, out, "视频拼接");
                } catch (Exception e) {
                    appendLog("拼接失败: " + e);
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            setStatus("拼接失败，详见日志");
                        }
                    });
                }
            }
        }).start();
    }

    /* ---------- 批量处理 ---------- */

    private void doBatch(final String preset) {
        if (!checkReady()) {
            return;
        }
        if (selectedFolder == null) {
            toast("请先点「选择文件夹」");
            return;
        }
        File dir = new File(selectedFolder);
        List<File> videos = collectVideos(dir);
        if (videos.isEmpty()) {
            toast("文件夹里没有可处理的视频文件");
            return;
        }
        setStatus("批量" + presetName(preset) + "：" + videos.size() + " 个文件…");
        running = true;
        new Thread(new Runnable() {
            @Override
            public void run() {
                int ok = 0;
                try {
                    for (int i = 0; i < videos.size(); i++) {
                        final File f = videos.get(i);
                        final int idx = i + 1;
                        ui.post(new Runnable() {
                            @Override
                            public void run() {
                                setStatus("批量进度 " + idx + "/" + videos.size() + "：" + f.getName());
                            }
                        });
                        appendLog("=== [" + idx + "/" + videos.size() + "] " + f.getName());
                        List<String> cmd = newCmd();
                        cmd.addAll(Arrays.asList("-i", f.getAbsolutePath()));
                        String ext;
                        if ("mp3".equals(preset)) {
                            cmd.addAll(Arrays.asList("-vn", "-c:a", "libmp3lame", "-b:a", "192k"));
                            ext = "mp3";
                        } else {
                            cmd.addAll(Arrays.asList("-vf", "scale=-2:720", "-c:v", "libx264", "-crf", "28",
                                    "-preset", "fast", "-c:a", "aac", "-b:a", "96k"));
                            ext = "mp4";
                        }
                        File out = uniqueFile(new File(OUT_DIR,
                                f.getName().replaceAll("\\.[^.]+$", "") + "_batch." + ext));
                        cmd.add(out.getAbsolutePath());
                        int code = syncRun(cmd);
                        if (code == 0 && out.exists() && out.length() > 0) {
                            ok++;
                        }
                    }
                } finally {
                    final int okn = ok;
                    running = false;
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            setStatus("批量完成：成功 " + okn + "/" + videos.size() + "，输出在 Download/ffmpeg-gui/");
                        }
                    });
                }
            }
        }).start();
    }

    private List<File> collectVideos(File dir) {
        List<File> out = new ArrayList<File>();
        File[] files = dir.listFiles();
        if (files == null) {
            return out;
        }
        for (File f : files) {
            if (!f.isFile()) {
                continue;
            }
            String n = f.getName().toLowerCase(Locale.US);
            for (String e : VIDEO_EXT) {
                if (n.endsWith(e)) {
                    out.add(f);
                    break;
                }
            }
        }
        return out;
    }

    /* ---------- 完整命令 ---------- */

    private void runFullCommand(String raw) {
        if (raw == null) {
            return;
        }
        final String s = raw.trim();
        if (s.isEmpty()) {
            toast("请输入完整命令");
            return;
        }
        if (!checkReady()) {
            return;
        }
        final String cmdStr;
        if (s.startsWith("ffmpeg")) {
            cmdStr = ffmpegBin.getAbsolutePath() + s.substring(6);
        } else {
            cmdStr = s;
        }
        appendLog("[执行] " + cmdStr);
        running = true;
        new Thread(new Runnable() {
            @Override
            public void run() {
                int code = syncRun(Arrays.asList("/system/bin/sh", "-c", cmdStr));
                running = false;
                final int c = code;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        setStatus(c == 0 ? "完成（退出码 0）" : "结束（退出码 " + c + "，见日志）");
                    }
                });
            }
        }).start();
    }

    /* ---------- 执行引擎 ---------- */

    private boolean checkReady() {
        if (!ready) {
            toast("FFmpeg 尚在准备中，请稍候");
            return false;
        }
        if (running) {
            toast("已有任务在运行");
            return false;
        }
        return true;
    }

    private void executeAsync(final List<String> cmd, final File out, final String title) {
        running = true;
        setStatus(title + "：执行中…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                int code = syncRun(cmd);
                running = false;
                final int c = code;
                final boolean ok;
                if (out == null) {
                    ok = true;
                } else {
                    ok = c == 0 && out.exists() && out.length() > 0;
                }
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (ok) {
                            if (out == null) {
                                setStatus("完成：" + title + "（信息已输出到日志）");
                            } else {
                                setStatus("完成：" + out.getAbsolutePath() + "  (" + human(out.length()) + ")");
                                toast("完成，已保存到 Download/ffmpeg-gui/");
                            }
                        } else {
                            setStatus("失败（退出码 " + c + "），详见日志");
                        }
                    }
                });
            }
        }).start();
    }

    private void executeBlocking(final List<String> cmd, final File out, final String title) {
        running = true;
        int code = syncRun(cmd);
        running = false;
        final int c = code;
        final boolean ok = c == 0 && out.exists() && out.length() > 0;
        ui.post(new Runnable() {
            @Override
            public void run() {
                if (ok) {
                    setStatus("完成：" + out.getAbsolutePath() + "  (" + human(out.length()) + ")");
                } else {
                    setStatus("失败（退出码 " + c + "），详见日志");
                }
            }
        });
    }

    private int syncRun(List<String> cmd) {
        try {
            ProcessBuilder pb = new ProcessBuilder(cmd);
            pb.redirectErrorStream(true);
            Process p = pb.start();
            curProcess = p;
            BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), "UTF-8"));
            String line;
            while ((line = r.readLine()) != null) {
                appendLog(line);
            }
            return p.waitFor();
        } catch (Exception e) {
            appendLog("异常: " + e);
            return -1;
        } finally {
            curProcess = null;
        }
    }

    /* ---------- 日志与工具 ---------- */

    private void appendLog(String line) {
        synchronized (logBuf) {
            logBuf.append(line).append('\n');
            if (logBuf.length() > 30000) {
                logBuf.delete(0, logBuf.length() - 30000);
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

    private void setStatus(String s) {
        tvStatus.setText(s);
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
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

    private static String ts() {
        return new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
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
