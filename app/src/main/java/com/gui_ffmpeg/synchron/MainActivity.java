package com.gui_ffmpeg.synchron;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.database.Cursor;
import android.graphics.Paint;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.StrictMode;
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
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public class MainActivity extends Activity {

    /* ---------- 常量 ---------- */
    private static final String OUT_DIR = "/sdcard/Download/ffmpeg-gui";
    private static final String INFO_DIR = OUT_DIR + "/属性信息";
    private static final String LOG_DIR = OUT_DIR + "/Log";
    private static final int REQ_FILE = 100;
    private static final int REQ_TREE = 101;
    private static final int REQ_MULTI = 102;

    private static final int ACT_NONE = 0;
    private static final int ACT_BILI_V = 1;
    private static final int ACT_BILI_A = 2;
    /** 反馈邮箱（关于 / 直接反馈共用） */
    private static final String FEEDBACK_EMAIL = "2456562791@qq.com";
    private static final String GITHUB_URL = "https://github.com/TXH0731/ffmpeg-gui-Android";

    private static final int ACT_MUSIC_V = 3;
    private static final int ACT_MUSIC_A = 4;

    private static final String[] VIDEO_EXT = {".mp4", ".mkv", ".mov", ".webm", ".avi", ".flv", ".m4v", ".ts", ".3gp", ".wmv"};

    /* ---------- 控件 ---------- */
    private TextView tvInput, tvStatus, tvLog;
    private Button btnOpenFolder, btnHelp;
    private Button btnPick, btnPickFolder, btnInfo, btnAudio, btnCompress, btnGif, btnSnap, btnTest10;
    private Button btnBili, btnConcat, btnMusic, btnBatchMp3, btnBatchCompress, btnRun, btnCancel, btnClear;
    private EditText etExtra, etFullCmd;
    private ScrollView svLog;
    private TextView btnNewLog;
    /** 控制台是否跟随最新输出（用户主动往上翻时置 false，不再强制滚到底部） */
    private boolean logPinned = true;

    /* ---------- 状态 ---------- */
    private final Handler ui = new Handler(Looper.getMainLooper());
    /** static：深浅色切换会重建 Activity，日志需保留 */
    private static final StringBuilder logBuf = new StringBuilder();
    private long lastLogUpdate = 0;
    /** UI 节流：一次 UI 刷新已排队，避免高频日志堆爆主线程 */
    private boolean logFlushScheduled = false;

    /** static：重建后恢复用户已选路径 */
    private static String sSelectedPath = null;
    private static String sSelectedFolder = null;

    private java.io.OutputStreamWriter logWriter = null;

    /* ---------- 日志分级 / 调试采集 ---------- */
    private static final int LOG_OFF = 0;
    private static final int LOG_ERROR = 1;
    private static final int LOG_WARN = 2;
    private static final int LOG_INFO = 3;
    private static final int LOG_DEBUG = 4;
    private static final String[] LOG_LEVEL_NAMES = {"关闭", "错误", "警告", "信息", "调试"};
    private int logLevel = LOG_INFO;
    private SharedPreferences prefs = null;
    /** 采集状态用 static：深浅色重建 Activity 时继续采集 */
    private static boolean sCapturing = false;
    private static String sCaptureId = null;
    private static final StringBuilder sCaptureBuf = new StringBuilder();
    /** 采集前用户选的日志级别，采集结束后恢复（-1 表示无） */
    private static int sPrevLogLevel = -1;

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
    private static boolean selfTested = false;
    private boolean ffmpegStarting = false;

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
        // v3.1：按用户选择应用深色/浅色/跟随系统外观（必须在 super 之前）
        ThemeUtil.apply(this);
        // 允许 file:// 打开文件夹
        StrictMode.setVmPolicy(new StrictMode.VmPolicy.Builder().build());
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        tvInput = (TextView) findViewById(R.id.tvInput);
        tvStatus = (TextView) findViewById(R.id.tvStatus);
        tvLog = (TextView) findViewById(R.id.tvLog);
        btnOpenFolder = (Button) findViewById(R.id.btnOpenFolder);
        btnHelp = (Button) findViewById(R.id.btnHelp);
        svLog = (ScrollView) findViewById(R.id.svLog);
        btnNewLog = (TextView) findViewById(R.id.btnNewLog);
        if (btnNewLog != null) {
            btnNewLog.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    logPinned = true;
                    btnNewLog.setVisibility(View.GONE);
                    scrollLogToBottom();
                }
            });
        }
        if (svLog != null) {
            svLog.setOnScrollChangeListener(new View.OnScrollChangeListener() {
                @Override
                public void onScrollChange(View v, int scrollX, int scrollY, int oldScrollX, int oldScrollY) {
                    View child = svLog.getChildAt(0);
                    if (child == null) {
                        return;
                    }
                    int bottomGap = child.getBottom() - (scrollY + svLog.getHeight());
                    boolean atBottom = bottomGap <= (int) (8 * getResources().getDisplayMetrics().density);
                    logPinned = atBottom;
                    if (atBottom && btnNewLog != null && btnNewLog.getVisibility() == View.VISIBLE) {
                        btnNewLog.setVisibility(View.GONE);
                    }
                }
            });
        }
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
        prefs = getSharedPreferences("ffmpeg-gui", MODE_PRIVATE);
        logLevel = prefs.getInt("log_level", LOG_INFO);
        if (sCapturing) {
            // 采集中：临时锁定为调试级（不写回用户设置）
            logLevel = LOG_DEBUG;
        }


        btnPick.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                trace("点击 选择文件");
                startPickFile(ACT_NONE);
            }
        });
        btnPickFolder.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                trace("点击 选择文件夹");
                startPickTree();
            }
        });
        btnInfo.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                trace("点击 属性信息");
                doInfo();
            }
        });
        btnAudio.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                trace("点击 提取音频");
                doSingle("audio");
            }
        });
        btnCompress.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                trace("点击 压缩视频");
                doSingle("compress");
            }
        });
        btnGif.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                trace("点击 转GIF");
                doSingle("gif");
            }
        });
        btnSnap.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                trace("点击 截图");
                doSingle("snap");
            }
        });
        btnTest10.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                trace("点击 试转10秒");
                doSingle("test10");
            }
        });
        btnBili.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                trace("点击 B站合成");
                doBiliStart();
            }
        });
        btnConcat.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                trace("点击 视频拼接");
                startPickMulti();
            }
        });
        btnMusic.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                trace("点击 加背景音");
                doMusicStart();
            }
        });
        btnBatchMp3.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                trace("点击 批量转MP3");
                doBatch("mp3");
            }
        });
        btnBatchCompress.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                trace("点击 批量压缩");
                doBatch("compress");
            }
        });
        btnRun.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                trace("点击 执行");
                runFullCommand(etFullCmd.getText().toString());
            }
        });
        btnCancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Process p = curProcess;
                if (p != null) {
                    p.destroy();
                    curProcess = null;
                    appendLog("[已请求取消]");
                }
                // 立即释放运行锁，避免取消后「已有任务在运行」卡住后续操作
                running = false;
            }
        });
        btnClear.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showMoreMenu();
            }
        });
        btnHelp.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, WebActivity.class));
            }
        });
        btnOpenFolder.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                trace("点击 打开输出文件夹");
                openOutputFolder();
            }
        });

        // 恢复重建前状态（切深浅色导致 Activity 重建）
        if (sSelectedPath != null) {
            selectedPath = sSelectedPath;
            tvInput.setText(sSelectedPath);
        }
        if (sSelectedFolder != null) {
            selectedFolder = sSelectedFolder;
        }
        if (logBuf.length() > 0) {
            tvLog.setText(logBuf.toString());
            svLog.post(new Runnable() {
                @Override
                public void run() {
                    scrollLogToBottom();
                }
            });
        }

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
        if (ready || ffmpegStarting) {
            return;
        }
        ffmpegStarting = true;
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
                    ffmpegStarting = false;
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
            sSelectedFolder = dir;
            tvInput.setText("文件夹：" + dir);
            appendLog("[信息] 已选择文件夹：" + dir);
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
            setStatus("已选视频（基底），请选择背景音乐（比视频短会自动循环）…");
            startPickFile(ACT_MUSIC_A);
        } else if (act == ACT_MUSIC_A) {
            musicAudio = path;
            doMusicMix();
        } else {
            selectedPath = path;
            sSelectedPath = path;
            tvInput.setText(path);
            appendLog("[信息] 已选择文件：" + path);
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
        startLogFile("属性");
        setStatus("属性信息：正在读取 " + in.getName() + " …");
        new Thread(new Runnable() {
            @Override
            public void run() {
                final StringBuilder out = new StringBuilder();
                int exitCode = -1;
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
                    exitCode = p.waitFor();
                } catch (Exception e) {
                    out.append("执行异常: ").append(e).append('\n');
                }
                final boolean hasStream = out.indexOf("Stream #") >= 0;
                if (exitCode != 0 || !hasStream) {
                    logError("属性信息：ffmpeg 退出码=" + exitCode
                            + (hasStream ? "" : "，未解析到音视频流（可能不是有效的媒体文件）"));
                } else {
                    appendLog("[信息] 属性信息：ffmpeg 退出码=0，已解析到音视频流");
                }
                String md = buildInfoMd(in, out.toString());
                File dir = new File(INFO_DIR);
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
                closeLogFile();
                running = false;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (mdFile.exists()) {
                            if (hasStream) {
                                setStatus("属性信息已生成：" + mdFile.getAbsolutePath());
                            } else {
                                setStatus("属性信息：未解析到音视频流（该文件可能不是媒体文件）");
                            }
                            showInfoDialog(in.getName(), mdFile, hasStream);
                        } else {
                            setStatus("属性信息生成失败，见日志");
                            logError("属性信息生成失败：md 未写入");
                        }
                    }
                });
            }
        }).start();
    }

    /** 属性信息生成后的提示：完整路径 + 查看/打开文件夹 */
    private void showInfoDialog(String name, final File mdFile, boolean ok) {
        if (isFinishing()) {
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(ok ? "属性信息已生成" : "属性信息已生成（未解析到音视频流）")
                .setMessage("文件：" + name + "\n\n已输出至：\n\n" + mdFile.getAbsolutePath()
                        + (ok ? "" : "\n\n注意：该文件未解析到音视频流，"
                        + "可能不是有效的媒体文件。"))
                .setPositiveButton("查看", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        Intent i = new Intent(MainActivity.this, MdActivity.class);
                        i.putExtra("md_file", mdFile.getAbsolutePath());
                        i.putExtra("title", mdFile.getName());
                        i.putExtra("dark", isNight());
                        startActivity(i);
                    }
                })
                .setNeutralButton("分享文件", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        shareFile(mdFile);
                    }
                })
                .setNegativeButton("关闭", null)
                .show();
    }

    /** 是否处于系统深色模式 */
    private boolean isNight() {
        return ThemeUtil.isDark(this);
    }

    /** 由 ffmpeg 输出构造详细的中文 Markdown 属性报告 */
    private String buildInfoMd(File in, String ffOut) {
        StringBuilder md = new StringBuilder();
        md.append("# 媒体属性信息\n\n");

        md.append("## 基本信息\n\n");
        md.append("- **文件路径**：`").append(in.getAbsolutePath()).append("`\n");
        md.append("- **文件名**：").append(in.getName()).append("\n");
        md.append("- **文件大小**：").append(human(in.length()))
                .append("（").append(in.length()).append(" 字节）\n");
        md.append("- **生成时间**：").append(ts()).append("\n");

        String container = null;
        String duration = null;
        String totalBitrate = null;
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("Input #0, ([^,]+), from '").matcher(ffOut);
        if (m.find()) {
            container = m.group(1);
        }
        m = java.util.regex.Pattern
                .compile("Duration: (\\d+):(\\d+):(\\d+\\.\\d+), start: [-\\d.]+, bitrate: (\\d+) kb/s")
                .matcher(ffOut);
        if (m.find()) {
            duration = m.group(1) + " 时 " + m.group(2) + " 分 " + m.group(3) + " 秒";
            totalBitrate = m.group(4);
        }
        if (container != null) {
            md.append("- **容器格式**：").append(container).append("\n");
        }
        if (duration != null) {
            md.append("- **时长**：").append(duration).append("\n");
        }
        if (totalBitrate != null) {
            md.append("- **总码率**：").append(totalBitrate).append(" kb/s\n");
        }
        md.append("\n");

        String[] lines = ffOut.split("\n");

        // 容器级元数据
        java.util.List<String> containerMeta = new java.util.ArrayList<String>();
        boolean inInput = false;
        for (String line : lines) {
            String t = line.trim();
            if (t.startsWith("Input #0")) {
                inInput = true;
                continue;
            }
            if (inInput && t.startsWith("Duration:")) {
                break;
            }
            if (inInput && line.startsWith("  ") && t.contains(" : ")) {
                containerMeta.add(t);
            }
        }
        if (!containerMeta.isEmpty()) {
            md.append("## 容器元数据\n\n");
            for (String kv : containerMeta) {
                int idx = kv.indexOf(" : ");
                md.append("- ").append(translateKey(kv.substring(0, idx).trim()))
                        .append("：").append(kv.substring(idx + 3).trim()).append("\n");
            }
            md.append("\n");
        }

        // 逐流解析
        int streamCount = 0;
        for (int i = 0; i < lines.length; i++) {
            String raw = lines[i];
            String line = raw.trim();
            if (!line.startsWith("Stream #")) {
                continue;
            }
            streamCount++;
            md.append("## 流 #").append(streamCount).append("\n\n");
            if (line.contains(": Video: ")) {
                parseVideoLine(md, line);
            } else if (line.contains(": Audio: ")) {
                parseAudioLine(md, line);
            } else if (line.contains(": Subtitle: ")) {
                md.append("- **类型**：字幕流\n");
            } else if (line.contains(": Data: ")) {
                md.append("- **类型**：数据流\n");
            }

            java.util.List<String> meta = new java.util.ArrayList<String>();
            int j = i + 1;
            while (j < lines.length) {
                String t2 = lines[j];
                String tt = t2.trim();
                if (tt.isEmpty()) {
                    j++;
                    continue;
                }
                if (t2.startsWith("  ") && !tt.startsWith("Stream #")
                        && !tt.startsWith("Input #") && !tt.startsWith("Output #")) {
                    if (tt.contains(" : ")) {
                        meta.add(tt);
                    }
                    j++;
                } else {
                    break;
                }
            }
            if (!meta.isEmpty()) {
                md.append("\n**元数据**：\n\n");
                for (String kv : meta) {
                    int idx = kv.indexOf(" : ");
                    md.append("- ").append(translateKey(kv.substring(0, idx).trim()))
                            .append("：").append(kv.substring(idx + 3).trim()).append("\n");
                }
            }
            md.append("\n");
        }
        if (streamCount == 0) {
            md.append("## 流信息\n\n- 未解析到音视频流\n\n");
        }

        md.append("## FFmpeg 原始输出\n\n```\n").append(ffOut).append("```\n");
        return md.toString();
    }

    private void parseVideoLine(StringBuilder md, String line) {
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("Video: (\\w+) \\(([^)]*)\\)").matcher(line);
        if (m.find()) {
            md.append("- **编码格式**：").append(codecName(m.group(1))).append("\n");
            if (!m.group(2).isEmpty()) {
                md.append("- **Profile**：").append(m.group(2)).append("\n");
            }
        } else {
            m = java.util.regex.Pattern.compile("Video: (\\w+)").matcher(line);
            if (m.find()) {
                md.append("- **编码格式**：").append(codecName(m.group(1))).append("\n");
            }
        }
        m = java.util.regex.Pattern.compile(",\\s*([\\w]+)\\(([^)]+)\\)").matcher(line);
        if (m.find()) {
            md.append("- **像素格式**：").append(m.group(1)).append("\n");
            md.append("- **色彩空间**：").append(m.group(2)).append("\n");
        }
        m = java.util.regex.Pattern.compile("(\\d{2,5})x(\\d{2,5})").matcher(line);
        if (m.find()) {
            md.append("- **分辨率**：").append(m.group(1)).append(" × ").append(m.group(2)).append("\n");
        }
        m = java.util.regex.Pattern.compile("([\\d.]+) kb/s").matcher(line);
        if (m.find()) {
            md.append("- **码率**：").append(m.group(1)).append(" kb/s\n");
        }
        m = java.util.regex.Pattern.compile("([\\d.]+) fps").matcher(line);
        if (m.find()) {
            md.append("- **帧率**：").append(m.group(1)).append(" fps\n");
        }
    }

    private void parseAudioLine(StringBuilder md, String line) {
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("Audio: (\\w+) \\(([^)]*)\\)").matcher(line);
        if (m.find()) {
            md.append("- **编码格式**：").append(codecName(m.group(1))).append("\n");
            if (!m.group(2).isEmpty()) {
                md.append("- **Profile**：").append(m.group(2)).append("\n");
            }
        } else {
            m = java.util.regex.Pattern.compile("Audio: (\\w+)").matcher(line);
            if (m.find()) {
                md.append("- **编码格式**：").append(codecName(m.group(1))).append("\n");
            }
        }
        m = java.util.regex.Pattern.compile("(\\d+) Hz").matcher(line);
        if (m.find()) {
            md.append("- **采样率**：").append(m.group(1)).append(" Hz\n");
        }
        m = java.util.regex.Pattern.compile("(\\d+) Hz, ([\\w.]+), ([\\w]+), ([\\d.]+) kb/s").matcher(line);
        if (m.find()) {
            md.append("- **声道**：").append(channelName(m.group(2))).append("\n");
            md.append("- **采样格式**：").append(m.group(3)).append("\n");
            md.append("- **码率**：").append(m.group(4)).append(" kb/s\n");
        }
    }

    private String codecName(String c) {
        String l = c.toLowerCase(Locale.US);
        if (l.equals("h264")) return "H.264 / AVC";
        if (l.equals("hevc")) return "HEVC / H.265";
        if (l.equals("av1")) return "AV1";
        if (l.equals("vp8")) return "VP8";
        if (l.equals("vp9")) return "VP9";
        if (l.equals("mpeg4")) return "MPEG-4";
        if (l.equals("mpeg2video")) return "MPEG-2";
        if (l.equals("mjpeg")) return "MJPEG";
        if (l.equals("png")) return "PNG";
        if (l.equals("gif")) return "GIF";
        if (l.equals("aac")) return "AAC";
        if (l.equals("mp3")) return "MP3";
        if (l.equals("flac")) return "FLAC";
        if (l.equals("opus")) return "Opus";
        if (l.equals("vorbis")) return "Vorbis";
        if (l.startsWith("pcm_")) return "PCM（" + l.substring(4).toUpperCase(Locale.US) + "）";
        return c;
    }

    private String channelName(String ch) {
        String l = ch.toLowerCase(Locale.US);
        if (l.equals("stereo")) return "立体声（2 声道）";
        if (l.equals("mono")) return "单声道";
        if (l.contains("5.1")) return "5.1 环绕声";
        if (l.contains("7.1")) return "7.1 环绕声";
        return ch;
    }

    private String translateKey(String k) {
        String l = k.toLowerCase(Locale.US);
        if (l.equals("handler_name")) return "流处理器";
        if (l.equals("description")) return "描述";
        if (l.equals("major_brand")) return "容器主品牌";
        if (l.equals("minor_version")) return "容器次版本";
        if (l.equals("compatible_brands")) return "兼容品牌";
        if (l.equals("encoder")) return "编码器";
        if (l.equals("language")) return "语言";
        if (l.equals("title")) return "标题";
        if (l.equals("creation_time")) return "创建时间";
        if (l.equals("vendor_id")) return "厂商标识";
        return k;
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
        setStatus("加背景音：请选择视频文件（成品画面与时长以视频为准）…");
        startPickFile(ACT_MUSIC_V);
    }

    private void doMusicMix() {
        final String video = musicVideo;
        final String audio = musicAudio;
        setStatus("加背景音：正在检查视频文件…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                final boolean hasVideo = probeHasVideo(video);
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (!hasVideo) {
                            logError("加背景音：所选文件不含视频画面，已中止：" + video);
                            setStatus("失败：所选文件不含视频画面");
                            toast("所选文件不是视频，请重新选择");
                            return;
                        }
                        appendLog("[信息] 加背景音：以视频为基底（画面与时长以视频为准），"
                                + "背景音乐不足时自动循环");
                        List<String> cmd = newCmd();
                        cmd.addAll(Arrays.asList("-i", video,
                                "-stream_loop", "-1", "-i", audio,
                                "-map", "0:v:0", "-map", "1:a:0", "-shortest",
                                "-c:v", "copy", "-c:a", "aac", "-b:a", "192k"));
                        File out = uniqueFile(new File(OUT_DIR, "配乐_" + ts() + ".mp4"));
                        cmd.add(out.getAbsolutePath());
                        executeAsync(cmd, out, "加背景音");
                    }
                });
            }
        }).start();
    }

    /** 文件是否含视频画面（ffmpeg -i 解析流信息）；用于确认“加背景音”的基底是视频 */
    private boolean probeHasVideo(String path) {
        try {
            List<String> cmd = newCmd();
            cmd.addAll(Arrays.asList("-i", path));
            ProcessBuilder pb = new ProcessBuilder(cmd);
            pb.redirectErrorStream(true);
            Process p = pb.start();
            BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), "UTF-8"));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = r.readLine()) != null) {
                sb.append(line).append('\n');
            }
            p.waitFor();
            boolean has = sb.indexOf("Video:") >= 0;
            appendLog("[调试] 加背景音：视频流检查" + (has ? "通过（作为基底）" : "未发现视频流"));
            return has;
        } catch (Exception e) {
            appendLog("检查视频失败: " + e);
            return false;
        }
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
        startLogFile("批量" + presetName(preset));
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
                    closeLogFile();
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            setStatus("批量完成：成功 " + okn + "/" + videos.size() + "，输出在 Download/ffmpeg-gui/");
                            showBatchDialog(videos.size(), okn);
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
        startLogFile("自定义");
        new Thread(new Runnable() {
            @Override
            public void run() {
                int code = syncRun(Arrays.asList("/system/bin/sh", "-c", cmdStr));
                running = false;
                closeLogFile();
                final int c = code;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        setStatus(c == 0 ? "完成（退出码 0）" : "结束（退出码 " + c + "，见日志）");
                        if (c == 0) {
                            showOutputDialog(new File(OUT_DIR));
                        }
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
        startLogFile(title);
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
                closeLogFile();
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (ok) {
                            if (out == null) {
                                setStatus("完成：" + title + "（信息已输出到日志）");
                            } else {
                                setStatus("完成：" + out.getAbsolutePath() + "  (" + human(out.length()) + ")");
                                showOutputDialog(out);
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
        closeLogFile();
        ui.post(new Runnable() {
            @Override
            public void run() {
                if (ok) {
                    setStatus("完成：" + out.getAbsolutePath() + "  (" + human(out.length()) + ")");
                    showOutputDialog(out);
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
            int code = p.waitFor();
            if (code == 0) {
                logDebug("命令退出码=0");
            } else {
                logError("命令退出码=" + code);
            }
            return code;
        } catch (Exception e) {
            appendLog("异常: " + e);
            return -1;
        } finally {
            curProcess = null;
        }
    }

    /* ---------- 日志与工具 ---------- */

    /* ---------- 日志文件 / 输出提示 / 打开文件夹 ---------- */

    private void startLogFile(String tag) {
        closeLogFile();
        try {
            File dir = new File(LOG_DIR);
            dir.mkdirs();
            File f = new File(dir, tag + "_" + ts() + ".log");
            logWriter = new java.io.OutputStreamWriter(new FileOutputStream(f), "UTF-8");
        } catch (Exception e) {
            logWriter = null;
        }
    }

    private void closeLogFile() {
        if (logWriter != null) {
            try {
                logWriter.flush();
                logWriter.close();
            } catch (Exception ignored) { }
            logWriter = null;
        }
    }

    /** 生成文件后的提示：完整路径 + 打开文件夹/复制路径 */
    private void showOutputDialog(final File out) {
        if (isFinishing()) {
            return;
        }
        String msg = "已输出至：\n\n" + out.getAbsolutePath()
                + "\n\n所在文件夹：\n" + OUT_DIR + "/";
        new AlertDialog.Builder(this)
                .setTitle("已输出")
                .setMessage(msg)
                .setPositiveButton("分享文件", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        shareFile(out);
                    }
                })
                .setNeutralButton("复制路径", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        copyToClipboard(out.getAbsolutePath());
                        toast("路径已复制");
                    }
                })
                .setNegativeButton("确定", null)
                .show();
    }

    private void showBatchDialog(int total, int ok) {
        if (isFinishing()) {
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("批量处理完成")
                .setMessage("成功 " + ok + " / " + total + " 个\n\n输出至：\n" + OUT_DIR + "/")
                .setPositiveButton("打开文件夹", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        openOutputFolder();
                    }
                })
                .setNegativeButton("确定", null)
                .show();
    }

    /**
     * 打开输出文件夹。
     * 真机验证：国产 ROM（HyperOS）会把隐式 VIEW+目录 MIME 改写成选择器，
     * 必须显式指定系统「文件」(DocumentsUI) 组件才能直达目录。
     * 顺序：显式组件 → 显式包名 → 显式组件(存储根) → 隐式 → 传统 resource/folder
     *       → 系统选择器 → 剪贴板兜底。
     */
    private void openOutputFolder() {
        openFolder(new File(OUT_DIR));
    }

    /** 把文件分享给其他应用（只读 content://，由 ShareProvider 提供） */
    private void shareFile(File f) {
        if (f == null || !f.exists()) {
            toast("文件不存在");
            return;
        }
        try {
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType(ShareProvider.mimeOf(f.getName()));
            i.putExtra(Intent.EXTRA_STREAM, shareUri(f));
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(i, "分享 " + f.getName()));
        } catch (Exception e) {
            toast("分享失败：" + e.getMessage());
        }
    }

    private Uri shareUri(File f) {
        try {
            String base = new File(OUT_DIR).getCanonicalPath();
            String path = f.getCanonicalPath();
            String rel = path.startsWith(base + File.separator)
                    ? path.substring(base.length() + 1) : f.getName();
            return Uri.parse("content://" + ShareProvider.AUTHORITY + "/" + Uri.encode(rel, "/"));
        } catch (Exception e) {
            return Uri.fromFile(f);
        }
    }

    /** 打开指定文件夹（多级回退，兼容国产 ROM 改写隐式 Intent） */
    private void openFolder(File dir) {
        if (!dir.exists()) {
            dir.mkdirs();
        }
        String abs = dir.getAbsolutePath();
        Uri folderUri = DocumentsContract.buildDocumentUri(
                "com.android.externalstorage.documents", "primary:Download/" + relUnderDownload(dir));
        Uri rootUri = Uri.parse(
                "content://com.android.externalstorage.documents/root/primary");
        logOpenAttempt("==== 打开输出文件夹: " + abs + " ====");

        // 1) 显式调用系统「文件」组件，直达目标目录
        String[][] comps = {
                {"com.google.android.documentsui", "com.android.documentsui.files.FilesActivity"},
                {"com.google.android.documentsui", "com.android.documentsui.DocumentsActivity"},
                {"com.android.documentsui", "com.android.documentsui.files.FilesActivity"},
                {"com.android.documentsui", "com.android.documentsui.DocumentsActivity"},
        };
        for (String[] c : comps) {
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(folderUri, "vnd.android.document/directory");
            i.putExtra("android.provider.extra.INITIAL_URI", folderUri);
            i.setComponent(new ComponentName(c[0], c[1]));
            if (startFolderIntent(i, "组件 " + c[0] + "/" + c[1])) {
                return;
            }
        }

        // 2) 只限定包名（组件名随 ROM 变化时兜底）
        for (String pkg : new String[]{"com.google.android.documentsui", "com.android.documentsui"}) {
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(folderUri, "vnd.android.document/directory");
            i.putExtra("android.provider.extra.INITIAL_URI", folderUri);
            i.setPackage(pkg);
            if (startFolderIntent(i, "包名 " + pkg)) {
                return;
            }
        }

        // 3) 打开内部存储根（旧版 DocumentsUI 不支持直接定位目录时）
        for (String pkg : new String[]{"com.google.android.documentsui", "com.android.documentsui"}) {
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(rootUri, "vnd.android.document/root");
            i.putExtra("android.provider.extra.INITIAL_URI", rootUri);
            i.setPackage(pkg);
            if (startFolderIntent(i, "存储根 " + pkg)) {
                return;
            }
        }

        // 4) 隐式目录 URI（部分 ROM 能直接落到「文件」）
        Intent implicit = new Intent(Intent.ACTION_VIEW);
        implicit.setDataAndType(folderUri, "vnd.android.document/directory");
        if (startFolderIntent(implicit, "隐式目录")) {
            return;
        }

        // 5) 传统资源目录协议（MT/NP 等文件管理器）
        Intent legacy = new Intent(Intent.ACTION_VIEW);
        legacy.setDataAndType(Uri.fromFile(dir), "resource/folder");
        legacy.putExtra("org.openintents.extra.ABSOLUTE_PATH", abs);
        legacy.putExtra("explorer_path", abs);
        if (startFolderIntent(legacy, "resource/folder")) {
            return;
        }

        // 6) 系统文件夹选择器（一定能打开，由用户定位）
        try {
            Intent tree = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
            tree.putExtra("android.provider.extra.INITIAL_URI", folderUri);
            tree.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                    | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);
            startActivity(tree);
            logOpenAttempt("系统选择器: 已打开");
            toast("已打开系统文件选择器，请进入 Download/ffmpeg-gui");
            return;
        } catch (Exception e) {
            logOpenAttempt("系统选择器失败: " + e);
        }

        // 7) 兜底：复制路径
        copyToClipboard(abs);
        toast("无法打开文件管理器，已复制路径：" + abs);
    }

    /** 尝试启动一个打开文件夹的 Intent，失败时记下原因 */
    private boolean startFolderIntent(Intent i, String tag) {
        try {
            if (getPackageManager().resolveActivity(i, 0) == null) {
                logOpenAttempt(tag + ": 无匹配");
                return false;
            }
            startActivity(i);
            logOpenAttempt(tag + ": 已启动");
            return true;
        } catch (Exception e) {
            logOpenAttempt(tag + ": 失败 " + e.getClass().getSimpleName() + " " + e.getMessage());
            return false;
        }
    }

    /** 记录打开文件夹的尝试过程（写入 Log/打开文件夹.log，便于出问题排查） */
    private void logOpenAttempt(String s) {
        String line = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date())
                + "  " + s;
        try {
            File d = new File(LOG_DIR);
            if (!d.exists()) {
                d.mkdirs();
            }
            FileOutputStream fo = new FileOutputStream(new File(d, "打开文件夹.log"), true);
            fo.write((line + "\n").getBytes("UTF-8"));
            fo.close();
        } catch (Exception ignored) {
        }
        appendLog(s);
    }

    /** 输出目录相对 Download 的路径，用于构造 content:// 文档 URI */
    private String relUnderDownload(File dir) {
        String abs = dir.getAbsolutePath();
        for (String base : new String[]{"/storage/emulated/0/Download/", "/sdcard/Download/"}) {
            if (abs.startsWith(base)) {
                return abs.substring(base.length());
            }
        }
        return "ffmpeg-gui";
    }

    /* ---------- 日志功能：分级 / 采集 / 打包 ---------- */

    /** 「更多」一级菜单（v3.1）：外观 / 日志与反馈 / 关于 */
    private void showMoreMenu() {
        String[] items = {
                "深色模式（当前：" + ThemeUtil.MODE_NAMES[ThemeUtil.getMode(this)] + "）",
                "日志与反馈",
                "关于"
        };
        new AlertDialog.Builder(this)
                .setTitle("更多")
                .setItems(items, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        if (which == 0) {
                            showThemePicker();
                        } else if (which == 1) {
                            showLogMenu();
                        } else {
                            showAboutMenu();
                        }
                    }
                })
                .setNegativeButton("关闭", null)
                .show();
    }

    /** 深色模式：深色 / 浅色 / 跟随系统 */
    private void showThemePicker() {
        final int current = ThemeUtil.getMode(this);
        new AlertDialog.Builder(this)
                .setTitle("深色模式")
                .setSingleChoiceItems(ThemeUtil.MODE_NAMES, current,
                        new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface d, int which) {
                                d.dismiss();
                                if (which == current) {
                                    return;
                                }
                                ThemeUtil.setMode(MainActivity.this, which);
                                recreate();
                            }
                        })
                .setNegativeButton("取消", null)
                .show();
    }

    /** 「关于」：开源许可 / 邮箱 / GitHub */
    private void showAboutMenu() {
        String[] items = {
                "开源许可与第三方声明",
                "联系作者：" + FEEDBACK_EMAIL,
                "GitHub 仓库",
                "版本：v" + appVersion()
        };
        new AlertDialog.Builder(this)
                .setTitle("关于")
                .setItems(items, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        if (which == 0) {
                            showOssNotice();
                        } else if (which == 1) {
                            openEmail("[FFmpeg GUI v" + appVersion() + "] 反馈",
                                    buildFeedbackBody(null, null));
                        } else if (which == 2) {
                            openUrl(GITHUB_URL);
                        }
                    }
                })
                .setNegativeButton("关闭", null)
                .show();
    }

    /** 「日志与反馈」二级菜单 */
    private void showLogMenu() {
        String[] items = {
                sCapturing ? "日志分级（采集中锁定：调试）"
                        : "日志分级（当前：" + LOG_LEVEL_NAMES[logLevel] + "）",
                sCapturing ? "结束采集调试信息" : "采集调试信息（开始记录操作）",
                "打包调试信息与问题",
                "清空控制台日志"
        };
        new AlertDialog.Builder(this)
                .setTitle("日志与反馈")
                .setItems(items, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        if (which == 0) {
                            showLevelPicker();
                        } else if (which == 1) {
                            if (sCapturing) {
                                stopCapture();
                            } else {
                                startCapture();
                            }
                        } else if (which == 2) {
                            showPackageDialog();
                        } else {
                            clearConsole();
                        }
                    }
                })
                .setNegativeButton("关闭", null)
                .show();
    }

    /** 打开邮件应用（mailto 快捷方式，无附件） */
    private void openEmail(String subject, String body) {
        try {
            String uri = "mailto:" + FEEDBACK_EMAIL
                    + "?subject=" + Uri.encode(subject == null ? "" : subject)
                    + "&body=" + Uri.encode(body == null ? "" : body);
            startActivity(new Intent(Intent.ACTION_SENDTO, Uri.parse(uri)));
        } catch (Exception e) {
            copyToClipboard(FEEDBACK_EMAIL);
            toast("未找到邮件应用，邮箱已复制：" + FEEDBACK_EMAIL);
        }
    }

    private void openUrl(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception e) {
            copyToClipboard(url);
            toast("无法打开链接，已复制到剪贴板");
        }
    }

    /** 反馈邮件正文：通用模板 + 自动采集的设备信息 + 用户填写的问题描述 */
    private String buildFeedbackBody(String issue, String zipName) {
        StringBuilder b = new StringBuilder();
        b.append("您好，我在使用 FFmpeg GUI 时遇到问题，反馈如下：\n\n");
        b.append("【问题描述】\n");
        if (issue != null && issue.trim().length() > 0) {
            b.append(issue.trim()).append("\n\n");
        } else {
            b.append("（请补充：在哪个界面、点了什么、期望结果、实际结果）\n\n");
        }
        b.append("【复现步骤】\n");
        b.append("1. 打开 App，选择文件：\n");
        b.append("2. 点击：\n");
        b.append("3. 现象：\n\n");
        b.append("【设备信息（App 自动采集）】\n");
        b.append("- App：FFmpeg GUI ").append(appVersion())
                .append("（").append(getPackageName()).append("）\n");
        b.append("- 设备：").append(android.os.Build.MANUFACTURER).append(' ')
                .append(android.os.Build.MODEL).append('\n');
        b.append("- 系统：Android ").append(android.os.Build.VERSION.RELEASE)
                .append("（SDK ").append(android.os.Build.VERSION.SDK_INT).append("）\n");
        b.append("- 外观：").append(ThemeUtil.MODE_NAMES[ThemeUtil.getMode(this)]).append('\n');
        b.append("- 日志级别：").append(LOG_LEVEL_NAMES[logLevel]).append('\n');
        b.append("- 采集状态：").append(sCapturing ? ("采集中（" + sCaptureId + "）") : "未采集").append('\n');
        b.append("- 输出目录：").append(OUT_DIR).append('\n');
        b.append("- 时间：").append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
                .format(new Date())).append('\n');
        if (zipName != null) {
            b.append("\n【附件】\n已附带调试包：").append(zipName).append('\n');
            b.append("（若附件未自动带上，请在输出目录 反馈/ 下找到该 zip 手动添加）\n");
        }
        b.append("\n—— 本邮件由 App「更多 → 日志与反馈 → 直接反馈」生成\n");
        return b.toString();
    }

    /** 直接反馈：确认收件人/附件后，选择邮件发送方式（邮箱应用对 Intent 的支持不同） */
    private void sendFeedbackEmail(final File zip, final String issue) {
        String subject = "[FFmpeg GUI v" + appVersion() + "] 问题反馈 · " + android.os.Build.MODEL;
        String summary = "收件人：" + FEEDBACK_EMAIL
                + "\n主题：" + subject
                + (zip != null ? "\n附件：" + zip.getName() : "");
        new AlertDialog.Builder(this)
                .setTitle("直接反馈")
                .setMessage(summary + "\n\n推荐「带附件发送」：收件人、主题、正文与调试包一次性填好；\n"
                        + "若邮件应用没有带出附件，可改用「仅填收件人」再手动添加（zip 路径已复制）。")
                .setPositiveButton("带附件发送", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        sendFeedbackWithAttachment(zip, issue);
                    }
                })
                .setNeutralButton("仅填收件人", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        sendFeedbackMailto(zip, issue);
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    /** 方式一：带附件 + 收件人（用邮件专用的 message/rfc822 Intent，标准邮箱应用会同时填好收件人与附件） */
    private void sendFeedbackWithAttachment(File zip, String issue) {
        String subject = "[FFmpeg GUI v" + appVersion() + "] 问题反馈 · " + android.os.Build.MODEL;
        String body = buildFeedbackBody(issue, zip == null ? null : zip.getName());
        Uri stream = (zip != null && zip.exists()) ? shareUri(zip) : null;
        Intent mail = new Intent(Intent.ACTION_SEND);
        mail.setType("message/rfc822");
        mail.putExtra(Intent.EXTRA_EMAIL, new String[]{FEEDBACK_EMAIL});
        mail.putExtra(Intent.EXTRA_SUBJECT, subject);
        mail.putExtra(Intent.EXTRA_TEXT, body);
        if (stream != null) {
            mail.putExtra(Intent.EXTRA_STREAM, stream);
            mail.setClipData(ClipData.newRawUri("", stream));
            mail.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        }
        String mailPkg = findMailPackage();
        if (mailPkg != null) {
            String cls = findMailShareActivity(mail, mailPkg);
            if (cls != null) {
                try {
                    Intent direct = new Intent(mail);
                    direct.setComponent(new ComponentName(mailPkg, cls));
                    startActivity(direct);
                    toast("已打开邮件：收件人与调试包已填好，确认后发送");
                    return;
                } catch (Exception ignored) {
                }
            }
        }
        // 回退：按附件优先的通用类型走系统选择器
        Intent fallback = new Intent(mail);
        fallback.setType("*/*");
        try {
            copyToClipboard(FEEDBACK_EMAIL);
            startActivity(Intent.createChooser(fallback, "选择邮件应用发送反馈"));
            toast("收件人已复制：" + FEEDBACK_EMAIL);
        } catch (Exception e) {
            openEmail(subject, body);
        }
    }

    /** 在指定包内找出能处理「发送邮件」Action 的 Activity（message/rfc822），优先名字含 Mail 的 */
    private String findMailShareActivity(Intent sendIntent, String pkg) {
        try {
            List<android.content.pm.ResolveInfo> list = getPackageManager()
                    .queryIntentActivities(sendIntent, 0);
            String first = null;
            for (android.content.pm.ResolveInfo ri : list) {
                if (ri.activityInfo == null || !pkg.equals(ri.activityInfo.packageName)) {
                    continue;
                }
                String name = ri.activityInfo.name;
                if (first == null) {
                    first = name;
                }
                if (name != null && name.toLowerCase(Locale.US).contains("mail")) {
                    return name;
                }
            }
            return first;
        } catch (Exception e) {
            return null;
        }
    }

    /** 方式二：自动填收件人/主题/正文（附件需手动添加，路径已复制到剪贴板） */
    private void sendFeedbackMailto(File zip, String issue) {
        String subject = "[FFmpeg GUI v" + appVersion() + "] 问题反馈 · " + android.os.Build.MODEL;
        String body = buildFeedbackBody(issue, zip == null ? null : zip.getName());
        Uri stream = (zip != null && zip.exists()) ? shareUri(zip) : null;
        try {
            String uri = "mailto:" + FEEDBACK_EMAIL
                    + "?subject=" + Uri.encode(subject)
                    + "&body=" + Uri.encode(body);
            Intent sendTo = new Intent(Intent.ACTION_SENDTO, Uri.parse(uri));
            if (stream != null) {
                sendTo.putExtra(Intent.EXTRA_STREAM, stream);
                sendTo.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            }
            String mailPkg = findMailPackage();
            if (mailPkg != null) {
                sendTo.setPackage(mailPkg);
            }
            startActivity(sendTo);
            if (zip != null) {
                copyToClipboard(zip.getAbsolutePath());
            }
            toast("收件人已填好；调试包路径已复制，如缺少附件请手动添加");
        } catch (Exception e) {
            openEmail(subject, body);
        }
    }

    /** 找出设备上的邮件应用包名（支持 mailto 的），优先名称含 mail 的 */
    private String findMailPackage() {
        try {
            Intent probe = new Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:"));
            List<android.content.pm.ResolveInfo> list = getPackageManager()
                    .queryIntentActivities(probe, PackageManager.MATCH_DEFAULT_ONLY);
            String first = null;
            for (android.content.pm.ResolveInfo ri : list) {
                String p = ri.activityInfo.packageName;
                if (p == null) {
                    continue;
                }
                if (first == null) {
                    first = p;
                }
                if (p.toLowerCase(Locale.US).contains("mail")) {
                    return p;
                }
            }
            return first;
        } catch (Exception e) {
            return null;
        }
    }

    /** 开源许可与第三方声明：内置在 APK assets/licenses 中，GPL 分发要求可随时查阅 */
    private void showOssNotice() {
        try {
            File out = new File(getCacheDir(), "开源许可与第三方声明.md");
            InputStream in = getAssets().open("licenses/notice.md");
            FileOutputStream fos = new FileOutputStream(out);
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                fos.write(buf, 0, n);
            }
            fos.close();
            in.close();
            Intent i = new Intent(MainActivity.this, MdActivity.class);
            i.putExtra("md_file", out.getAbsolutePath());
            i.putExtra("title", "开源许可与第三方声明");
            i.putExtra("dark", isNight());
            startActivity(i);
        } catch (Exception e) {
            toast("读取开源许可失败：" + e);
        }
    }

    private void showLevelPicker() {
        if (sCapturing) {
            toast("采集期间日志级别锁定为「调试」，结束采集后自动恢复");
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("日志分级")
                .setSingleChoiceItems(LOG_LEVEL_NAMES, logLevel, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        setLogLevel(which);
                        d.dismiss();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void setLogLevel(int level) {
        if (sCapturing) {
            toast("采集期间日志级别锁定为「调试」，不能修改");
            return;
        }
        logLevel = level;
        if (prefs != null) {
            prefs.edit().putInt("log_level", level).apply();
        }
        appendLog("日志分级已设为：" + LOG_LEVEL_NAMES[level]);
        toast("日志分级：" + LOG_LEVEL_NAMES[level]);
    }

    private void clearConsole() {
        synchronized (logBuf) {
            logBuf.setLength(0);
        }
        tvLog.setText("");
        setStatus("控制台日志已清空");
        toast("控制台日志已清空");
    }

    private void startCapture() {
        sCapturing = true;
        sPrevLogLevel = logLevel;
        logLevel = LOG_DEBUG; // 采集期间临时锁定为调试级
        sCaptureId = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
        synchronized (sCaptureBuf) {
            sCaptureBuf.setLength(0);
        }
        appendLog("========== 调试采集开始（" + sCaptureId + "）==========");
        appendLog("请按以下步骤操作软件，复现遇到的问题：");
        appendLog("  1. 选择要处理的文件，或点「选择文件夹」");
        appendLog("  2. 点会出问题的按钮（如：属性信息 / 执行 / 打开输出文件夹）");
        appendLog("  3. 可重复操作几次，观察界面和日志变化");
        appendLog("复现完成后，点底部「帮助与反馈」→「结束采集调试信息」");
        appendLog("（采集期间日志级别已临时锁定为「调试」，结束采集后恢复为「"
                + LOG_LEVEL_NAMES[sPrevLogLevel < 0 ? LOG_INFO : sPrevLogLevel] + "」）");
        appendLog("========== 采集进行中 ==========");
        setStatus("调试采集中：请操作软件复现问题");
        toast("调试采集已开始，请按控制台提示操作");
    }

    private void stopCapture() {
        String restored = sPrevLogLevel >= 0 ? LOG_LEVEL_NAMES[sPrevLogLevel] : LOG_LEVEL_NAMES[logLevel];
        // 结束行先写（此时仍在采集、且仍是调试级，能进采集文件）
        appendLog("========== 调试采集结束 ==========");
        appendLog("日志级别已恢复为「" + restored + "」");
        sCapturing = false;
        if (sPrevLogLevel >= 0) {
            logLevel = sPrevLogLevel;
            sPrevLogLevel = -1;
        }
        File f = saveCapture();
        if (f != null) {
            appendLog("采集内容已保存：" + f.getAbsolutePath());
            appendLog("可点「帮助与反馈」→「打包调试信息与问题」打包反馈");
        }
        setStatus("采集已结束（日志级别：" + LOG_LEVEL_NAMES[logLevel] + "）");
        toast(f != null ? "采集已结束，已保存到 " + f.getAbsolutePath() : "采集已结束");
    }

    private File saveCapture() {
        try {
            File d = new File(LOG_DIR);
            if (!d.exists()) {
                d.mkdirs();
            }
            String id = sCaptureId != null ? sCaptureId
                    : new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
            File f = new File(d, "采集_" + id + ".log");
            String text;
            synchronized (sCaptureBuf) {
                text = sCaptureBuf.toString();
            }
            if (text.length() == 0) {
                text = "（本次采集没有记录到内容）\n";
            }
            FileOutputStream fo = new FileOutputStream(f);
            fo.write(text.getBytes("UTF-8"));
            fo.close();
            return f;
        } catch (Exception e) {
            appendLog("[错误] 保存采集日志失败: " + e);
            return null;
        }
    }

    private void showPackageDialog() {
        final EditText et = new EditText(this);
        et.setHint("请简单描述遇到的问题（可选）\n例如：点属性信息没反应；打开输出文件夹弹选择器");
        et.setMinLines(3);
        et.setMaxLines(6);
        new AlertDialog.Builder(this)
                .setTitle("打包调试信息与问题")
                .setMessage("将打包：控制台日志、执行日志、属性信息、采集日志、设备信息（文件名转成英文）")
                .setView(et)
                .setPositiveButton("打包", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        doPackage(et.getText().toString().trim());
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void doPackage(final String issue) {
        toast("正在打包调试信息…");
        setStatus("正在打包调试信息…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    final File zip = buildDebugZip(issue);
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            setStatus("调试信息已打包");
                            new AlertDialog.Builder(MainActivity.this)
                                    .setTitle("打包完成")
                                    .setMessage("已保存至：\n" + zip.getAbsolutePath()
                                            + "\n\n「直接反馈」会把该 zip 作为附件、\n"
                                            + "自动带上设备信息，发送到 " + FEEDBACK_EMAIL + "。")
                                    .setPositiveButton("直接反馈", new DialogInterface.OnClickListener() {
                                        @Override
                                        public void onClick(DialogInterface d, int w) {
                                            sendFeedbackEmail(zip, issue);
                                        }
                                    })
                                    .setNeutralButton("分享调试包", new DialogInterface.OnClickListener() {
                                        @Override
                                        public void onClick(DialogInterface d, int w) {
                                            shareFile(zip);
                                        }
                                    })
                                    .setNegativeButton("关闭", null)
                                    .show();
                        }
                    });
                } catch (final Exception e) {
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            setStatus("打包失败");
                            toast("打包失败：" + e.getMessage());
                        }
                    });
                }
            }
        }).start();
    }

    /** 生成调试包 zip：中文文件名/路径统一译成英文 */
    private File buildDebugZip(String issue) throws Exception {
        File dir = new File(OUT_DIR + "/反馈");
        if (!dir.exists()) {
            dir.mkdirs();
        }
        String ts = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
        File zip = new File(dir, "debug_" + ts + ".zip");
        ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(zip));
        try {
            StringBuilder readme = new StringBuilder();
            readme.append("FFmpeg GUI debug package\n");
            readme.append("generated: ").append(ts).append('\n');
            readme.append("app: ").append(appVersion()).append('\n');
            readme.append("device: ").append(android.os.Build.MANUFACTURER).append(' ')
                    .append(android.os.Build.MODEL).append(", Android ")
                    .append(android.os.Build.VERSION.RELEASE)
                    .append(" (SDK ").append(android.os.Build.VERSION.SDK_INT).append(")\n");
            readme.append("log level: ").append(LOG_LEVEL_NAMES[logLevel]).append('\n');
            readme.append("issue: ")
                    .append(issue == null || issue.length() == 0 ? "(none)" : issue)
                    .append("\n\nfiles:\n");
            readme.append("  console.log      - console log (Chinese file names translated)\n");
            readme.append("  capture.log      - last debug capture record\n");
            readme.append("  open-folder.log  - open output folder attempts\n");
            readme.append("  runlogs/         - execution logs (max 5)\n");
            readme.append("  info/            - attribute reports (max 5)\n");
            readme.append("  device.txt       - environment and issue description\n");
            putEntry(zos, "README.txt", readme.toString());

            StringBuilder dev = new StringBuilder();
            dev.append("app version: ").append(appVersion()).append('\n');
            dev.append("package: ").append(getPackageName()).append('\n');
            dev.append("android: ").append(android.os.Build.VERSION.RELEASE)
                    .append(" (SDK ").append(android.os.Build.VERSION.SDK_INT).append(")\n");
            dev.append("model: ").append(android.os.Build.MANUFACTURER).append(' ')
                    .append(android.os.Build.MODEL).append('\n');
            dev.append("log level: ").append(logLevel).append(" (")
                    .append(LOG_LEVEL_NAMES[logLevel]).append(")\n");
            dev.append("capture: ").append(sCapturing ? "capturing" : "idle").append('\n');
            dev.append("capture id: ").append(sCaptureId == null ? "-" : sCaptureId).append('\n');
            dev.append("time: ").append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
                    .format(new Date())).append('\n');
            dev.append("issue: ").append(issue == null ? "" : issue).append('\n');
            putEntry(zos, "device.txt", dev.toString());

            String console;
            synchronized (logBuf) {
                console = logBuf.toString();
            }
            putEntry(zos, "console.log", translateLog(console));

            File cap = new File(LOG_DIR, "采集_" + (sCaptureId == null ? "" : sCaptureId) + ".log");
            if (cap.exists()) {
                putEntry(zos, "capture.log", translateLog(readText(cap, 300000)));
            } else if (sCapturing) {
                String live;
                synchronized (sCaptureBuf) {
                    live = sCaptureBuf.toString();
                }
                putEntry(zos, "capture.log", translateLog(live));
            } else {
                putEntry(zos, "capture.log",
                        "(no capture record; use Log -> start capture first)\n");
            }

            File of = new File(LOG_DIR, "打开文件夹.log");
            if (of.exists()) {
                putEntry(zos, "open-folder.log", translateLog(readText(of, 300000)));
            }

            putEntry(zos, "runlogs/README.txt", "latest run logs (max 5, each <=200KB)\n");
            File[] logs = new File(LOG_DIR).listFiles();
            if (logs != null) {
                Arrays.sort(logs, new java.util.Comparator<File>() {
                    @Override
                    public int compare(File a, File b) {
                        return Long.compare(b.lastModified(), a.lastModified());
                    }
                });
                int n = 0;
                for (File f : logs) {
                    if (n >= 5) {
                        break;
                    }
                    String name = f.getName();
                    if (!f.isFile()) {
                        continue;
                    }
                    if (name.startsWith("采集_") || name.equals("打开文件夹.log")) {
                        continue;
                    }
                    if (!name.endsWith(".log")) {
                        continue;
                    }
                    putEntry(zos, "runlogs/" + translateName(name),
                            translateLog(readText(f, 200000)));
                    n++;
                }
            }

            putEntry(zos, "info/README.txt", "attribute reports (max 5)\n");
            File[] infos = new File(INFO_DIR).listFiles();
            if (infos != null) {
                Arrays.sort(infos, new java.util.Comparator<File>() {
                    @Override
                    public int compare(File a, File b) {
                        return Long.compare(b.lastModified(), a.lastModified());
                    }
                });
                int n = 0;
                for (File f : infos) {
                    if (n >= 5) {
                        break;
                    }
                    if (!f.isFile()) {
                        continue;
                    }
                    putEntry(zos, "info/" + translateName(f.getName()),
                            translateLog(readText(f, 100000)));
                    n++;
                }
            }
        } finally {
            try {
                zos.close();
            } catch (Exception ignored) {
            }
        }
        return zip;
    }

    private void putEntry(ZipOutputStream zos, String name, String text) throws Exception {
        zos.putNextEntry(new ZipEntry(name));
        zos.write(text.getBytes("UTF-8"));
        zos.closeEntry();
    }

    private String appVersion() {
        try {
            android.content.pm.PackageInfo p = getPackageManager()
                    .getPackageInfo(getPackageName(), 0);
            return (p.versionName == null ? "?" : p.versionName) + " (" + p.versionCode + ")";
        } catch (Exception e) {
            return "?";
        }
    }

    private String readText(File f, int limit) {
        try {
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            FileInputStream fis = new FileInputStream(f);
            byte[] buf = new byte[8192];
            int n;
            while ((n = fis.read(buf)) > 0 && bos.size() < limit) {
                bos.write(buf, 0, n);
            }
            fis.close();
            return new String(bos.toByteArray(), "UTF-8");
        } catch (Exception e) {
            return "(read failed: " + e + ")\n";
        }
    }

    /** 打包用：中文文件名译回英文（其余非 ASCII 字符转 _） */
    private String translateName(String name) {
        if (name == null) {
            return "unknown";
        }
        String s = name;
        s = s.replace("属性信息", "info");
        s = s.replace("属性_", "info_");
        s = s.replace("打开文件夹.log", "open-folder.log");
        s = s.replace("采集_", "capture_");
        s = s.replace("反馈", "feedback");
        s = s.replace("批量", "batch_");
        s = s.replace("执行日志", "run-log");
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < 128) {
                out.append(c);
            } else {
                out.append('_');
            }
        }
        String r = out.toString().replaceAll("_+", "_");
        if (r.endsWith("_")) {
            r = r.substring(0, r.length() - 1);
        }
        return r.length() == 0 ? "unknown" : r;
    }

    /** 打包用：只把日志里的中文**文件名/路径**和等级标签译回英文，正文保持原样 */
    private String translateLog(String text) {
        if (text == null) {
            return "";
        }
        String s = text;
        s = s.replace("/属性信息/", "/info/");
        s = s.replace("/属性_", "/info_");
        s = s.replace("/打开文件夹.log", "/open-folder.log");
        s = s.replace("/采集_", "/capture_");
        s = s.replace("/反馈/", "/feedback/");
        s = s.replace("[错误]", "[ERROR]");
        s = s.replace("[警告]", "[WARN]");
        s = s.replace("[调试]", "[DEBUG]");
        return s;
    }

    /** 记录用户操作（只在调试级显示，采集时始终记录） */
    private void trace(String action) {
        appendLog("[调试] 操作：" + action);
    }

    private void logDebug(String s) {
        appendLog("[调试] " + s);
    }

    private void logWarn(String s) {
        appendLog("[警告] " + s);
    }

    private void logError(String s) {
        appendLog("[错误] " + s);
    }

    private void copyToClipboard(String text) {
        try {
            android.content.ClipboardManager cm =
                    (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(android.content.ClipData.newPlainText("path", text));
            }
        } catch (Exception ignored) { }
    }

    /** 行级别：以 [错误]/[警告]/[调试] 开头分别为 1/2/4，其余按信息级 3 */
    private static int lineLevel(String line) {
        if (line == null) {
            return LOG_INFO;
        }
        if (line.startsWith("[错误]")) {
            return LOG_ERROR;
        }
        if (line.startsWith("[警告]")) {
            return LOG_WARN;
        }
        if (line.startsWith("[调试]")) {
            return LOG_DEBUG;
        }
        return LOG_INFO;
    }

    /** 采集缓冲：无论控制台当前分级都完整记录 */
    private static void captureLine(String line) {
        if (!sCapturing) {
            return;
        }
        synchronized (sCaptureBuf) {
            sCaptureBuf.append(new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date()))
                    .append(' ').append(line).append('\n');
            if (sCaptureBuf.length() > 300000) {
                sCaptureBuf.delete(0, sCaptureBuf.length() - 300000);
            }
        }
    }

    private void appendLog(String line) {
        captureLine(line);
        if (logLevel <= LOG_OFF || lineLevel(line) > logLevel) {
            return;
        }
        synchronized (logBuf) {
            logBuf.append(line).append('\n');
            if (logWriter != null) {
                try {
                    logWriter.write(line + "\n");
                } catch (Exception ignored) { }
            }
            if (logBuf.length() > 30000) {
                logBuf.delete(0, logBuf.length() - 30000);
            }
            long now = System.currentTimeMillis();
            if (now - lastLogUpdate >= 120) {
                // 间隔够久：立即刷新
                lastLogUpdate = now;
                postConsoleText();
            } else if (!logFlushScheduled) {
                // 连续写入被节流时，安排一次延迟补刷，
                // 保证最后几行（例如采集指引）一定能很快显示出来，而不是等下一次日志才出现
                logFlushScheduled = true;
                ui.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        logFlushScheduled = false;
                        lastLogUpdate = System.currentTimeMillis();
                        postConsoleText();
                    }
                }, 130);
            }
        }
    }

    /** 把当前控制台缓冲显示到界面（节流与补刷共用）。
     *  仅当用户停在底部时才自动跟随；用户正在往上翻看历史输出时保持当前滚动位置，
     *  只在右下角提示「有新输出」，由用户自己决定何时跳到底部。 */
    private void postConsoleText() {
        final String text;
        synchronized (logBuf) {
            text = logBuf.toString();
        }
        ui.post(new Runnable() {
            @Override
            public void run() {
                if (tvLog == null || svLog == null) {
                    return;
                }
                boolean follow = logPinned;
                tvLog.setText(text);
                if (follow) {
                    if (btnNewLog != null) {
                        btnNewLog.setVisibility(View.GONE);
                    }
                    scrollLogToBottom();
                } else if (btnNewLog != null) {
                    btnNewLog.setVisibility(View.VISIBLE);
                }
            }
        });
    }

    private void scrollLogToBottom() {
        if (svLog == null) {
            return;
        }
        svLog.post(new Runnable() {
            @Override
            public void run() {
                if (svLog != null) {
                    scrollLogToBottom();
                }
            }
        });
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
