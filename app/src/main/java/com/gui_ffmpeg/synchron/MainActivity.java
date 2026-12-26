package com.gui_ffmpeg.synchron;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.ClipData;
import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.database.Cursor;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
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
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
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
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public class MainActivity extends Activity {

    /* ---------- 常量 ---------- */
    private static final String OUT_DIR = "/sdcard/Download/ffmpeg-gui";
    /** 输出目录下的子目录名：属性信息分享副本 / 预览帧 */
    private static final String INFO_EXPORT_DIR = "属性信息";
    private static final String PREVIEW_DIR = ".preview";
    /** ffmpeg 公共中转目录（App 写、shell 读；点号开头，不在普通文件列表里显示） */
    private static final String BIN_RELAY_DIR = ".bin";
    /**
     * App 专属数据目录。Android 11+ 不允许用硬编码路径创建
     * /sdcard/Android/data/<pkg>，必须通过 getExternalFilesDir() 拿，拿不到再退回私有目录。
     * 所有日志/自检/调试数据都放这里，并且每次都主动 mkdirs，不依赖目录已存在。
     */
    private String extFilesDir() {
        File d = getExternalFilesDir(null);
        File base = d != null ? d : getFilesDir();
        File f = new File(base, "ffg-data");
        if (!f.isDirectory()) {
            f.mkdirs();
        }
        return f.getAbsolutePath();
    }

    private String logDir() {
        File d = new File(extFilesDir(), "log");
        if (!d.isDirectory()) {
            d.mkdirs();
        }
        return d.getAbsolutePath();
    }

    /** 属性信息 md 的落盘目录；按需创建（纯读取的调用点不会顺手建空目录） */
    private String infoDir() {
        return new File(logDir(), "info").getAbsolutePath();
    }

    /** 需要写入时调用：确保 info 目录存在 */
    private File ensureInfoDir() {
        File d = new File(logDir(), "info");
        if (!d.isDirectory()) {
            d.mkdirs();
        }
        return d;
    }

    /**
     * ffmpeg 的公共中转路径（App 负责写、shell 负责读并 cp 到 /data/local/tmp）。
     * v3.7：放在输出目录下的点号隐藏目录里，避免出现在用户可见的文件列表里。
     */
    private String sharedBinPath() {
        return OUT_DIR + "/" + BIN_RELAY_DIR + "/ffmpeg";
    }

    /** 启动时确保数据目录齐全（缺了就建，绝不报错） */
    /**
     * 启动时确保数据目录齐全（缺了就建，绝不报错）。
     * v3.6：不再预先创建 log/info/ 与 update/——这两个目录只在真正用到时才建
     * （实测它们每次启动都被 mkdirs 出来却一直是空的）。out/ 目录仍然预建。
     */
    private void ensureDataDirs() {
        try {
            extFilesDir();
            logDir();
            new File(OUT_DIR).mkdirs();
        } catch (Throwable ignored) {
        }
    }
    private static final int REQ_FILE = 100;
    private static final int REQ_TREE = 101;
    private static final int REQ_MULTI = 102;
    /** content:// 复制到私有缓存的上限：防止恶意 provider 无限写爆存储（正常 4K 视频远小于此值） */
    private static final long MAX_COPY_BYTES = 8L * 1024 * 1024 * 1024;
    /** 打开「开源许可」页，返回后要重新停在「关于」 */
    private static final int REQ_OSS = 401;

    /* ---------- 面板身份（决定后台完成时要不要动界面，见 handleScanResult） ---------- */
    private static final int PANEL_NONE = 0;
    private static final int PANEL_LIST = 1;
    private static final int PANEL_PREVIEW = 2;
    private static final int PANEL_MODE = 3;
    private static final int PANEL_ADB = 4;
    private static final int PANEL_OTHER = 9;

    private static final int ACT_NONE = 0;
    private static final int ACT_BILI_V = 1;
    private static final int ACT_BILI_A = 2;
    /** 反馈邮箱（关于 / 直接反馈共用） */
    private static final String FEEDBACK_EMAIL = "Synchron0115@qq.com";
    private static final String GITHUB_URL = "https://github.com/Synchron0115/ffmpeg-gui-Android";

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
    /**
     * 控制台是否处于「自动跟随」模式（v3.7 重写）。
     * 进入条件二选一：①「过度滚底」——已在底部时再往下拉；②点「看最新」按钮。
     * 退出：滚底过程中出现任何用户手势（按下/滑动/长按选择），滚动从此只由用户决定。
     */
    private boolean logFollow = true;
    /** 用户此刻是否正按着控制台（手指未抬起）：期间所有滚动都算用户行为 */
    private boolean logTouching = false;
    /** 最近一次用户手势发生的时间：与程序滚动的竞争判定用 */
    private long logLastTouchAt = 0;
    /** 程序滚动是否在进行中（用于识别 onScrollChange 是不是自己引起的） */
    private boolean logAutoScrolling = false;
    /** 上一次渲染完成后控制台是否确实停在底部（不再参与「是否跟随」的判断，只用于日志） */
    private boolean logWasAtBottom = true;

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

    /** 从「开源许可」返回时是否要重新打开「关于」页 */
    private boolean sReopenAboutOnResume = false;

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
    /** 切换深浅色会重建 Activity：重建后自动回到「更多」页面，避免用户重新点一遍 */
    private static boolean sReopenMoreAfterRecreate = false;
    private boolean ffmpegStarting = false;

    /** 自检：把 ffmpeg 状态写入 Log/self-test.log（与其他日志同目录） */
    private void selfTest() {
        StringBuilder sb = new StringBuilder();
        final String selfTestPath = logDir() + "/self-test.log";
        try {
            java.io.File logf = new java.io.File(selfTestPath);
            logf.getParentFile().mkdirs();
            if (ffmpegBin == null) {
                sb.append("ffmpegBin=null");
            } else {
                sb.append("path=").append(ffmpegBin.getAbsolutePath()).append("\n");
                sb.append("exists=").append(ffmpegBin.exists()).append("\n");
                sb.append("size=").append(ffmpegBin.length()).append("\n");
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
            java.io.FileOutputStream fos = new java.io.FileOutputStream(selfTestPath);
            fos.write(sb.toString().getBytes("UTF-8"));
            fos.close();
            // 旧版本的 selftest.txt 已废弃，迁移后删掉，避免同一份信息散落两处
            java.io.File legacy = new java.io.File("/sdcard/Download/ffmpeg-gui/selftest.txt");
            if (legacy.exists()) {
                legacy.delete();
            }
        } catch (Throwable ignored) { }
        appLog("[自检] 结果已写入数据目录 log/self-test.log");
    }

    private void appLog(String m) {
        appendLog(m);
    }

    /** B站自检是否在跑（onResume 也会检查 flag，避免只认启动那一刻） */
    private static boolean biliAutoTestRunning = false;

    /** B站缓存自动自检：{数据目录}/selftest.flag 存在就跑一遍（App 专属目录，其他应用写不进来） */
    private void biliAutoTestIfFlagged() {
        if (biliAutoTestRunning) {
            return;
        }
        final File flag = new File(extFilesDir(), "selftest.flag");
        if (!flag.isFile()) {
            return;
        }
        final String opt = readTextFile(flag, 1024);
        flag.delete();
        biliAutoTestRunning = true;
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    runBiliAutoTest(opt == null ? "" : opt.trim());
                } finally {
                    biliAutoTestRunning = false;
                }
            }
        }).start();
    }

    private void runBiliAutoTest(String opt) {
        StringBuilder b = new StringBuilder();
        b.append("=== B站缓存自检 ").append(ts()).append(" pid=").append(android.os.Process.myPid())
                .append(" opt=").append(opt).append(" ===\n");
        String logPath = logDir() + "/bili-selftest.log";
        try {
            new File(logDir()).mkdirs();
            writeBiliTestLog(logPath, b.toString(), true);
            b.append("[通道]\n");
            b.append("Shizuku: installed=").append(shizukuInstalled())
                    .append(" granted=").append(ShizukuShell.granted()).append('\n');
            writeBiliTestLog(logPath, b.toString(), true);
            b.append("Shizuku exec(id) 开始…\n");
            writeBiliTestLog(logPath, b.toString(), true);
            String viaProc = ShizukuShell.execViaProcess("id; echo ---; ls -d /storage/emulated/0/Android/data/tv.danmaku.bili/download 2>&1");
            b.append("Shizuku newProcess(id) → ").append(viaProc == null ? "null"
                    : viaProc.trim().replace("\n", " | ")).append('\n');
            writeBiliTestLog(logPath, b.toString(), true);
            String sid = ShizukuShell.exec("id");
            b.append("Shizuku exec(id) → ").append(sid == null ? "null" : sid.trim().replace("\n", " | ")).append('\n');
            b.append("Shizuku diag: ").append(ShizukuShell.diagnose().replace("\n", " | ")).append('\n');
            writeBiliTestLog(logPath, b.toString(), true);
            b.append("[root]\n");
            writeBiliTestLog(logPath, b.toString(), true);
            boolean rootOk = hasRoot();
            if (rootOk) {
                biliActive = BILI_MODE_ROOT;   // 后续 privExec 都走 root，避免 adb 未连接卡住
            }
            b.append("root: hasRoot=").append(rootOk).append('\n');
            writeBiliTestLog(logPath, b.toString(), true);
            String rid = execSu("id");
            b.append("root exec(id) → ").append(rid == null ? "null" : rid.trim().replace("\n", " | ")).append('\n');
            // 测试辅助：clearcovers = 清空封面缓存，用来验证「换通道后能重新拉到封面」（正常使用不会触发）
            if (opt.contains("clearcovers")) {
                b.append("\n[封面缓存]\n");
                File coverDir = new File(getCacheDir(), COVER_DIR);
                File[] fs0 = coverDir.listFiles();
                int before = fs0 == null ? 0 : fs0.length;
                int del = deleteTree(coverDir) + deleteTree(new File(getCacheDir(), COVER_DIR_OLD));
                b.append("清空 bili-cover：原有 ").append(before).append(" 个文件，删除 ").append(del).append('\n');
                writeBiliTestLog(logPath, b.toString(), true);
            }
            // 测试辅助：fake999 在双开空间造一条假缓存（验证「双开」角标），clean999 清掉并恢复自动模式
            if (opt.contains("fake999") || opt.contains("clean999")) {
                b.append("\n[测试]\n");
                if (opt.contains("clean999")) {
                    String c1 = privExec("rm -rf '/storage/emulated/999/Android/data/tv.danmaku.bili/download/999000001'; echo CLEAN_OK");
                    b.append("clean999 → ").append(c1 == null ? "null" : c1.trim()).append('\n');
                    if (prefs != null) {
                        prefs.edit().putInt("bili_mode", BILI_MODE_AUTO).apply();
                    }
                    b.append("已恢复自动模式\n");
                }
                if (opt.contains("fake999")) {
                    String realV = privExec("find /storage/emulated/0/Android/data/tv.danmaku.bili/download -name video.m4s 2>/dev/null | head -1");
                    String realA = privExec("find /storage/emulated/0/Android/data/tv.danmaku.bili/download -name audio.m4s 2>/dev/null | head -1");
                    String v = realV == null ? "" : realV.trim();
                    String a = realA == null ? "" : realA.trim();
                    if (v.length() > 0 && a.length() > 0) {
                        String dir = v.substring(0, v.lastIndexOf('/'));
                        String entryDir = dir.substring(0, dir.lastIndexOf('/'));
                        String cmd = "set -e; R='/storage/emulated/999/Android/data/tv.danmaku.bili/download/999000001/c_test'; "
                                + "mkdir -p \"$R/80\"; cp '" + shq(entryDir) + "/entry.json' \"$R/entry.json\"; "
                                + "cp '" + shq(entryDir) + "/cover.jpg' \"$R/cover.jpg\" 2>/dev/null || true; "
                                + "head -c 2097152 '" + shq(v) + "' > \"$R/80/video.m4s\"; "
                                + "head -c 65536 '" + shq(a) + "' > \"$R/80/audio.m4s\"; echo FAKE_OK";
                        String fr = privExec(cmd);
                        b.append("fake999 → ").append(fr == null ? "null" : fr.trim()).append('\n');
                        ui.post(new Runnable() {
                            @Override
                            public void run() {
                                showBiliCache();
                            }
                        });
                    } else {
                        b.append("fake999：没找到真实 m4s 样本，跳过\n");
                    }
                }
                writeBiliTestLog(logPath, b.toString(), true);
            }
            // 测试辅助：lock = 尝试锁屏（关机键事件）；失败再用 sysfs 挂起
            if (opt.contains("lock")) {
                b.append("\n[锁屏]\n");
                String lr = privExec("input keyevent 223; echo RC=$?; "
                        + "if [ $? -ne 0 ]; then echo mem > /sys/power/state 2>&1; echo SYS_RC=$?; fi");
                b.append("input keyevent 223 → ").append(lr == null ? "null"
                        : lr.trim().replace("\n", " | ")).append('\n');
                writeBiliTestLog(logPath, b.toString());
            }
            writeBiliTestLog(logPath, b.toString(), true);
            if (opt.contains("log") && rootOk) {
                b.append("\n[Shizuku 现场]\n");
                b.append("ps: ").append(privExec("ps -A 2>/dev/null | grep -iE 'shizuku|moe.shizuku' | head -10")
                        .replace("\n", " | ")).append('\n');
                b.append("logcat: ").append(privExec("logcat -d -t 400 2>/dev/null | grep -iE"
                        + " 'shizuku|UserService|BiliShell|TransactionTooLarge|FATAL EXCEPTION' | tail -25")
                        .replace("\n", " | ")).append('\n');
                b.append("mainlog: ").append(privExec("logcat -d -t 400 -b events 2>/dev/null | grep -iE"
                        + " 'shizuku|am_proc_start|am_proc_died' | tail -15")
                        .replace("\n", " | ")).append('\n');
                writeBiliTestLog(logPath, b.toString(), true);
            }
            if (opt.contains("adb")) {
                b.append("[adb]\n");
                String aid = runAdbProbeWithTimeout(20000);
                b.append("adb exec(id) → ").append(aid == null ? "null（未连接或超时）" : aid.trim().replace("\n", " | ")).append('\n');
            }

            // 两个空间的目录探查（双开空间找不到条目时定位用）
            b.append("\n[目录]\n");
            String[] roots = {
                    "/storage/emulated/0/Android/data/tv.danmaku.bili/download",
                    "/storage/emulated/999/Android/data/tv.danmaku.bili/download",
            };
            for (String rr : roots) {
                String ls = privExec("ls -la '" + rr + "' 2>&1 | head -14; echo CNT=$(ls '" + rr
                        + "' 2>/dev/null | wc -l)");
                b.append(rr).append(" → ").append(ls == null ? "null"
                        : ls.trim().replace("\n", " | ")).append('\n');
            }
            String ls999 = privExec("ls -d /storage/emulated/999/Android/data/*/ 2>/dev/null | head -20");
            b.append("999 space Android/data → ").append(ls999 == null ? "null"
                    : ls999.trim().replace("\n", " | ")).append('\n');

            writeBiliTestLog(logPath, b.toString(), true);
            b.append("\n[扫描]\n");
            java.util.List<BiliItem> items = scanBiliChannel(BILI_MODE_ROOT);
            b.append("root 扫描 → ").append(items == null ? "通道失败" : items.size() + " 条").append('\n');
            if (items == null) {
                items = scanBiliChannel(BILI_MODE_SHIZUKU);
                b.append("Shizuku 扫描 → ").append(items == null ? "通道失败" : items.size() + " 条").append('\n');
            }
            if (items == null) {
                b.append("两种通道都失败，结束\n");
                writeBiliTestLog(logPath, b.toString());
                return;
            }
            int c0 = 0, c999 = 0, withAudio = 0;
            for (BiliItem it : items) {
                if (it.space == 999) {
                    c999++;
                } else {
                    c0++;
                }
                if (it.audioPath != null) {
                    withAudio++;
                }
            }
            b.append("主空间=").append(c0).append(" 双开空间=").append(c999)
                    .append(" 带音频=").append(withAudio).append('\n');
            writeBiliTestLog(logPath, b.toString(), true);
            int show = Math.min(4, items.size());
            for (int i = 0; i < show; i++) {
                BiliItem it = items.get(i);
                b.append(" #").append(i).append(" space=").append(it.space)
                        .append(" title=").append(it.title)
                        .append(" size=").append(it.totalSize)
                        .append(" ms=").append(it.durationMs)
                        .append(" q=").append(it.quality).append('/').append(it.qualityDesc)
                        .append(" audio=").append(it.audioPath != null)
                        .append("\n    v=").append(it.videoPath)
                        .append("\n    cover=").append(it.coverRemote).append('\n');
            }

            writeBiliTestLog(logPath, b.toString(), true);
            // 封面通道测试（取第一张）
            BiliItem first = items.get(0);
            String b64 = privExec("base64 '" + shq(first.coverRemote) + "'");
            b.append("\n[封面] base64 长度=").append(b64 == null ? "null" : String.valueOf(b64.trim().length()))
                    .append('\n');
            if (b64 != null && b64.trim().length() > 0) {
                byte[] jpg = android.util.Base64.decode(b64.trim(), android.util.Base64.DEFAULT);
                b.append("封面解码字节=").append(jpg == null ? 0 : jpg.length)
                        .append(" 是JPG=").append(jpg != null && jpg.length > 2
                        && (jpg[0] & 0xFF) == 0xFF && (jpg[1] & 0xFF) == 0xD8).append('\n');
            }

            // 编码探测（最多 10 条）
            b.append("\n[编码]\n");
            int av1 = 0;
            for (int i = 0; i < Math.min(10, items.size()); i++) {
                BiliItem it = items.get(i);
                it.codec = "";
                probeDirectCodec(it);
                if (it.codec.contains("av1")) {
                    av1++;
                }
                b.append(" #").append(i).append(" codec=").append(it.codec.length() == 0 ? "?" : it.codec)
                        .append(" title=").append(it.title).append('\n');
            }
            b.append("AV1 条目=").append(av1).append(" 内置AV1解码器=").append(ffmpegHasAv1Decoder()).append('\n');

            writeBiliTestLog(logPath, b.toString(), true);
            // 索引缓存测试
            saveBiliIndex(items);
            java.util.List<BiliItem> again = loadBiliIndex();
            b.append("\n[索引缓存] 保存=").append(items.size()).append(" 读回=").append(again.size())
                    .append(" 首条=").append(again.isEmpty() ? "-" : again.get(0).title).append('\n');
            String paths = prefs == null ? "" : prefs.getString("bili_paths", "");
            b.append("路径缓存=").append(paths).append('\n');

            writeBiliTestLog(logPath, b.toString(), true);
            // 合成测试：优先 AV1 条目，其次第一个带音频的
            BiliItem target = null;
            for (BiliItem it : items) {
                if (it.codec.contains("av1") && it.audioPath != null) {
                    target = it;
                    break;
                }
            }
            if (target == null) {
                for (BiliItem it : items) {
                    if (it.audioPath != null) {
                        target = it;
                        break;
                    }
                }
            }
            if (target != null) {
                b.append("\n[合成] 目标：").append(target.title).append(" codec=").append(target.codec).append('\n');
                boolean staged = stageShellFfmpeg();
                b.append("shell ffmpeg 准备=").append(staged).append('\n');
                if (staged) {
                    File out = new File(OUT_DIR, "自检合成_" + ts() + ".mp4");
                    String cmd = "'" + SHELL_FFMPEG + "' -y -hide_banner -nostdin -loglevel warning"
                            + " -i '" + shq(target.videoPath) + "'"
                            + " -i '" + shq(target.audioPath) + "'"
                            + " -map 0:v:0 -map 1:a:0? -c copy '"
                            + shq(out.getAbsolutePath()) + "' 2>&1; echo MERGE_RC=$?";
                    long t0 = System.currentTimeMillis();
                    String res = privExec(cmd);
                    long cost = System.currentTimeMillis() - t0;
                    b.append("-c copy 结果：").append(res == null ? "null"
                            : res.trim().replace("\n", " | ")).append('\n');
                    b.append("输出=").append(out.getAbsolutePath())
                            .append(" 存在=").append(out.isFile())
                            .append(" 大小=").append(out.length())
                            .append(" 用时ms=").append(cost).append('\n');
                    // 转码测试（仅当有 AV1 解码器）
                    if (ffmpegHasAv1Decoder()) {
                        File out2 = new File(OUT_DIR, "自检转码_" + ts() + ".mp4");
                        String cmd2 = "'" + SHELL_FFMPEG + "' -y -hide_banner -nostdin -loglevel warning"
                                + " -i '" + shq(target.videoPath) + "'"
                                + " -i '" + shq(target.audioPath) + "'"
                                + " -map 0:v:0 -map 1:a:0? -c:v libx264 -crf 23 -preset veryfast"
                                + " -c:a aac -b:a 192k -movflags +faststart -t 10 '"
                                + shq(out2.getAbsolutePath()) + "' 2>&1; echo MERGE_RC=$?";
                        long t1 = System.currentTimeMillis();
                        String res2 = privExec(cmd2);
                        b.append("转 H.264(10s) 结果：").append(res2 == null ? "null"
                                : res2.trim().replace("\n", " | ")).append('\n');
                        b.append("输出=").append(out2.getAbsolutePath())
                                .append(" 存在=").append(out2.isFile())
                                .append(" 大小=").append(out2.length())
                                .append(" 用时ms=").append(System.currentTimeMillis() - t1).append('\n');
                    }
                }
            } else {
                b.append("\n[合成] 没有带音频的条目，跳过\n");
            }

            // Shizuku user service 拉起失败时，用 root 抓 logcat 线索
            if (opt.contains("log")) {
                b.append("\n[logcat]\n");
                String lc = privExec("logcat -d -t 800 2>/dev/null | grep -iE"
                        + " 'shizuku|user_service|BiliShell|TransactionTooLarge|FATAL EXCEPTION' | tail -25");
                b.append(lc == null ? "null" : lc.trim().replace("\n", " | ")).append('\n');
            }
        } catch (Throwable t) {
            b.append("\nEXCEPTION: ").append(t).append('\n');
        }
        writeBiliTestLog(logPath, b.toString());
    }

    /** adb 未连接时 openStream 可能长时间阻塞：包一层超时 */
    private String runAdbProbeWithTimeout(long timeoutMs) {
        final String[] box = new String[1];
        final boolean[] done = new boolean[1];
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                String r = null;
                try {
                    r = BiliAdb.get(getApplicationContext()).exec("id");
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
            long deadline = System.currentTimeMillis() + timeoutMs;
            while (!done[0] && System.currentTimeMillis() < deadline) {
                try {
                    box.wait(200);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            return done[0] ? box[0] : null;
        }
    }

    private void writeBiliTestLog(String path, String text) {
        writeBiliTestLog(path, text, false);
    }

    /** 递归删除文件/目录，返回删除的项数（自检清封面缓存用）；不跟随符号链接 */
    private int deleteTree(File f) {
        if (f == null) {
            return 0;
        }
        if (isSymlink(f)) {
            return f.delete() ? 1 : 0;
        }
        if (!f.exists()) {
            return 0;
        }
        int n = 0;
        if (f.isDirectory()) {
            File[] fs = f.listFiles();
            if (fs != null) {
                for (File c : fs) {
                    n += deleteTree(c);
                }
            }
        }
        if (f.delete()) {
            n++;
        }
        return n;
    }

    private static boolean isSymlink(File f) {
        try {
            android.system.StructStat st = android.system.Os.lstat(f.getAbsolutePath());
            return android.system.OsConstants.S_ISLNK(st.st_mode);
        } catch (Throwable t) {
            return false;
        }
    }

    /** flush=true 时只覆盖写、不打控制台；中途落盘用 */
    private void writeBiliTestLog(String path, String text, boolean quiet) {
        try {
            new File(logDir()).mkdirs();
            java.io.FileOutputStream fos = new java.io.FileOutputStream(path);
            fos.write(text.getBytes("UTF-8"));
            fos.close();
        } catch (Throwable ignored) {
        }
        if (quiet) {
            return;
        }
        final String tail = text.length() > 300 ? text.substring(text.length() - 300) : text;
        ui.post(new Runnable() {
            @Override
            public void run() {
                appendLog("[B站自检] 已写入 Log/bili-selftest.log");
                appendLog("[B站自检] " + tail.replace("\n", " | "));
            }
        });
    }


    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ensureDataDirs();
        // v3.1：按用户选择应用深色/浅色/跟随系统外观（必须在 super 之前）
        ThemeUtil.apply(this);
        // 允许 file:// 打开文件夹
        StrictMode.setVmPolicy(new StrictMode.VmPolicy.Builder().build());
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        // 版本号从包信息读取，避免布局里写死
        try {
            TextView tvVer = (TextView) findViewById(R.id.tvVersion);
            if (tvVer != null) {
                tvVer.setText("v" + getPackageManager().getPackageInfo(getPackageName(), 0).versionName);
            }
        } catch (Exception ignored) {
        }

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
                    // 「看最新」等同一次「过度滚底」：显式恢复自动跟随
                    enterLogFollow();
                }
            });
        }
        if (svLog != null) {
            svLog.setOnScrollChangeListener(new View.OnScrollChangeListener() {
                @Override
                public void onScrollChange(View v, int scrollX, int scrollY, int oldScrollX, int oldScrollY) {
                    if (logAutoScrolling) {
                        return;   // 程序自己滚出来的，不算用户行为
                    }
                    logWasAtBottom = isConsoleAtBottom();
                    // 「过度滚底」：用户已经在底部，还继续往下拉（下拉回弹超出的那段）
                    if (oldScrollY <= 0 && isConsoleAtBottom() && scrollY <= oldScrollY) {
                        enterLogFollow();
                    }
                }
            });
            // 任何手势（按下/滑动/长按选择文字）都立即打断自动跟随：
            // 之后的滚动只由用户决定，直到再次「过度滚底」或点「看最新」。
            svLog.setOnTouchListener(new android.view.View.OnTouchListener() {
                @Override
                public boolean onTouch(View v, android.view.MotionEvent e) {
                    switch (e.getActionMasked()) {
                        case android.view.MotionEvent.ACTION_DOWN:
                        case android.view.MotionEvent.ACTION_MOVE:
                        case android.view.MotionEvent.ACTION_SCROLL:
                            logTouching = true;
                            logLastTouchAt = System.currentTimeMillis();
                            if (logFollow) {
                                exitLogFollow(false);
                            }
                            break;
                        case android.view.MotionEvent.ACTION_UP:
                        case android.view.MotionEvent.ACTION_CANCEL:
                            logTouching = false;
                            logLastTouchAt = System.currentTimeMillis();
                            break;
                        default:
                            break;
                    }
                    return false;   // 不消费事件：滚动、长按复制、文字选择都保持系统行为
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
                trace("点击 B站缓存");
                showBiliCache();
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
                showMorePanel();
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

        installButtonFlash(findViewById(android.R.id.content));

        ensurePermissions();
        consumePendingFill();
        consumePendingCmd();

        if (sReopenMoreAfterRecreate) {
            sReopenMoreAfterRecreate = false;
            ui.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (!isFinishing()) {
                        showMorePanel();
                    }
                }
            }, 250);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        // 回到前台时检查一次自检触发文件（bili-selftest.flag），方便装完立即跑
        ui.postDelayed(new Runnable() {
            @Override
            public void run() {
                try {
                    biliAutoTestIfFlagged();
                    maybeAutoUpdate();
                } catch (Throwable ignored) {
                }
            }
        }, 1500);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        consumePendingFill();
        consumePendingCmd();
    }

    /**
     * 指令集页面（WebActivity）执行命令的唯一通道：走进程内静态字段，不再读 Intent extra。
     * 安全说明（v3.5）：MainActivity 必须 exported 才能当启动器，之前用 Intent extra
     * "run_cmd" 传命令，任意应用都能构造该 Intent 让本 App 执行任意 shell 命令；
     * 现在改成仅本进程内可写入的静态字段，外部 Intent 带什么 extra 都不会被执行。
     */
    private static volatile String sPendingCmd = null;

    /** 供同进程的 WebActivity 读取当前已选文件路径（用于指令集回填） */
    static String currentSelectedPath() {
        return sSelectedPath;
    }

    /** 供同进程的 WebActivity 调用：排队一条待执行命令 */
    static void queueRunCommand(String cmd) {
        if (cmd != null && cmd.trim().length() > 0) {
            sPendingCmd = cmd;
        }
    }

    /** 取出并执行排队命令（只在进程内调用） */
    private void consumePendingCmd() {
        final String cmd = sPendingCmd;
        sPendingCmd = null;
        if (cmd != null && cmd.length() > 0) {
            runFullCommand(cmd);
        }
    }

    /** 「填入」排队：命令文本待写进「完整命令」框（不执行） */
    private static volatile String sFillCmd = null;

    /** 供同进程的 WebActivity 调用：把命令填进首页输入框 */
    static void queueFillCommand(String cmd) {
        if (cmd != null && cmd.trim().length() > 0) {
            sFillCmd = cmd;
        }
    }

    /**
     * 消费「填入」：写进完整命令框，并把焦点/光标放到合适位置，方便用户直接改。
     * 命令里如果还留着 {输入} 之类的占位符，替换成当前已选文件的路径；
     * 没选文件就原样保留占位符，等用户选完文件后由 refreshFillPlaceholders() 补上。
     */
    private void consumePendingFill() {
        final String raw = sFillCmd;
        sFillCmd = null;
        if (raw == null || raw.length() == 0) {
            return;
        }
        final String filled = raw.replace("{输入1}", selOrPlaceholder(sSelectedPath))
                .replace("{输入2}", selOrPlaceholder(sSelectedPath))
                .replace("{输入}", selOrPlaceholder(sSelectedPath))
                .replace("{输出}", OUT_DIR + "/");
        sFillSource = raw;   // 保留原始模板，供之后选文件时回填
        if (etFullCmd != null) {
            etFullCmd.setText(filled);
            etFullCmd.setSelection(0);
        }
        setStatus("已填入命令" + (sSelectedPath == null
                ? " · 选好文件后会自动替换 {输入} 占位符" : ""));
        appendLog("[信息] 指令集已填入命令：" + filled);
    }

    /** 已选文件则给带引号的路径，否则保留占位符 */
    private static String selOrPlaceholder(String path) {
        if (path == null || path.length() == 0) {
            return "{输入}";
        }
        return "'" + path.replace("'", "'\\''") + "'";
    }

    /** 「填入」用的原始模板（含未替换的占位符） */
    private static String sFillSource = null;

    /**
     * 首页选好文件后，把「完整命令」框里的占位符替换成真实路径。
     * 只替换仍含 {输入}/{输入1}/{输入2} 的内容，用户自己改过的命令不会被动。
     */
    private void refreshFillPlaceholders() {
        String path = sSelectedPath;
        if (path == null || path.length() == 0 || etFullCmd == null) {
            return;
        }
        String cur = etFullCmd.getText().toString();
        if (cur.indexOf("{输入}") < 0 && cur.indexOf("{输入1}") < 0
                && cur.indexOf("{输入2}") < 0) {
            return;
        }
        final String qp = "'" + path.replace("'", "'\\''") + "'";
        String next = cur.replace("{输入1}", qp).replace("{输入2}", qp).replace("{输入}", qp);
        etFullCmd.setText(next);
        appendLog("[信息] 已用所选文件替换命令里的输入占位符");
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
                    // v3.6：assets 里改成存放 gzip 压缩的 ffmpeg（约 13.3MB → 6.4MB），首次启动解压
                    // 到私有目录。升级 APK 换了内置 ffmpeg 时，靠「期望哈希」判断要不要重新解压。
                    final String wantHash = FFMPEG_SHA256;
                    ffmpegAssetHash = wantHash;
                    boolean needExtract = !bin.exists() || bin.length() == 0
                            || (FFMPEG_SIZE > 0 && bin.length() != FFMPEG_SIZE);
                    if (!needExtract) {
                        // 长度对但内容不一致（被替换/写入损坏）也重新解压
                        needExtract = !wantHash.equalsIgnoreCase(sha256Of(bin));
                    }
                    if (needExtract) {
                        ui.post(new Runnable() {
                            @Override
                            public void run() {
                                setStatus("准备中：正在解压内置 ffmpeg（首次约 1~2 秒）…");
                            }
                        });
                        File part = new File(getFilesDir(), "ffmpeg.part");
                        part.delete();
                        InputStream in = new java.util.zip.GZIPInputStream(
                                getAssets().open(FFMPEG_ASSET), 64 * 1024);
                        OutputStream out = new FileOutputStream(part);
                        byte[] buf = new byte[64 * 1024];
                        int n;
                        long total = 0;
                        try {
                            while ((n = in.read(buf)) > 0) {
                                out.write(buf, 0, n);
                                total += n;
                                if (FFMPEG_SIZE > 0 && total > FFMPEG_SIZE) {
                                    throw new java.io.IOException("解压后超过预期大小");
                                }
                            }
                        } finally {
                            try {
                                out.close();
                            } catch (Exception ignored) {
                            }
                            try {
                                in.close();
                            } catch (Exception ignored) {
                            }
                        }
                        String got = sha256Of(part);
                        if (got == null || !wantHash.equalsIgnoreCase(got)) {
                            part.delete();
                            throw new java.io.IOException("内置 ffmpeg 校验失败（期望 "
                                    + wantHash.substring(0, 12) + "，实际 "
                                    + (got == null ? "null" : got.substring(0, 12)) + "）");
                        }
                        bin.delete();
                        if (!part.renameTo(bin)) {
                            part.delete();
                            throw new java.io.IOException("内置 ffmpeg 落盘失败");
                        }
                    }
                    bin.setExecutable(true, false);
                    ffmpegBin = bin;
                    new File(OUT_DIR).mkdirs();   // 确保交付目录存在
                    ready = true;
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            setStatus("状态：就绪 · 可选文件后用上方按钮，或点底部「FFmpeg常用指令集」");
                            if (!selfTested) {
                                selfTested = true;
                                selfTest();
                            }
                            cleanupPreviewDir();
                            cleanupLegacyExternalDirs();
                            cleanupOldLogs();
                            cleanupStaleCaches();
                            biliAutoTestIfFlagged();
                            maybeAutoUpdate();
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
        // 提权成功（Shizuku 授权）：直接回到列表并重新直读，不再让用户多点一次
        if (requestCode == REQ_SHIZUKU && resultCode == RESULT_OK) {
            appendLog("[信息] Shizuku 已授权，自动重新读取缓存");
            showBiliCache();
        }
        // 从「开源许可」返回：重新停在「关于」页（不依赖返回结果是否 OK）
        if (requestCode == REQ_OSS) {
            if (sReopenAboutOnResume) {
                sReopenAboutOnResume = false;
                ui.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        showAboutMenu();
                    }
                }, 120);
            }
            return;
        }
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
            // 指令集「填入」过来、当时还没选文件的命令，现在把占位符换成真实路径
            refreshFillPlaceholders();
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

    /** 复制 content:// 到应用私有缓存（拿不到真实路径时）；有大小上限，防止恶意 provider 写爆存储 */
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
            // provider 提供的显示名不可信：去掉路径分隔符，避免拼出子目录
            name = name.replace('/', '_').replace('\\', '_');
            if (name.length() > 120) {
                name = name.substring(name.length() - 120);
            }
            File dst = new File(getCacheDir(), System.currentTimeMillis() + "_" + name);
            // 记录本次任务产生的副本：任务结束（合成/属性信息完成）后立刻删掉，
            // 否则每选一个大文件就在私有缓存里多留一整份（之前永不清理）
            synchronized (sessionCopies) {
                sessionCopies.add(dst);
            }
            InputStream in = getContentResolver().openInputStream(uri);
            if (in == null) {
                return null;
            }
            OutputStream out = new FileOutputStream(dst);
            byte[] buf = new byte[65536];
            int n;
            long total = 0;
            setStatus("正在复制所选文件到应用空间…");
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > MAX_COPY_BYTES) {
                    in.close();
                    out.close();
                    dst.delete();
                    appendLog("复制中止：文件超过 " + (MAX_COPY_BYTES / (1024 * 1024 * 1024)) + "GB 上限");
                    return null;
                }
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

    /** 本次「选文件 → 执行」流程里产生的临时副本，任务结束即删 */
    private final java.util.List<File> sessionCopies = new java.util.ArrayList<File>();

    /** 任务结束后清掉本次产生的私有副本；正在被 ffmpeg 读的不会在此时删（进程已结束） */
    private void releaseSessionCopies() {
        synchronized (sessionCopies) {
            for (File f : sessionCopies) {
                try {
                    if (f.isFile() && !f.delete()) {
                        logDebug("临时副本删除失败：" + f);
                    }
                } catch (Throwable ignored) {
                }
            }
            sessionCopies.clear();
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
                // 注意：`ffmpeg -i 文件` 不带输出时，ffmpeg 固定以 1 退出并打印
                // "At least one output file must be specified"，这是预期行为，不算失败。
                // 只有解析不出音视频流（或确实读不到文件）才记错误。
                if (hasStream) {
                    appendLog("[信息] 属性信息：已解析到音视频流（ffmpeg -i 无输出返回 "
                            + exitCode + "，属正常）");
                } else {
                    logError("属性信息：未解析到音视频流（ffmpeg 退出码=" + exitCode
                            + "，可能不是有效的媒体文件，或文件读不到）");
                }
                String md = buildInfoMd(in, out.toString());
                File dir = ensureInfoDir();
                String base = in.getName();
                int dot = base.lastIndexOf('.');
                if (dot > 0) {
                    base = base.substring(0, dot);
                }
                // 文件名前缀用英文，避免 zip/分享目标把中文转义成乱码
                final File mdFile = new File(dir, "info_" + base + "_" + ts() + ".md");
                try {
                    FileOutputStream fos = new FileOutputStream(mdFile);
                    fos.write(md.getBytes("UTF-8"));
                    fos.close();
                } catch (Exception e) {
                    appendLog("写 md 失败: " + e);
                }
                closeLogFile();
                running = false;
                releaseSessionCopies();   // md 已写完，输入副本不再需要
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

    /** 属性信息生成后的提示：完整路径 + 查看/分享（同款面板） */
    private void showInfoDialog(String name, final File mdFile, boolean ok) {
        if (isFinishing()) {
            return;
        }
        showResultPanel(ok ? "属性信息已生成" : "属性信息已生成（未解析到音视频流）",
                name,
                "已输出至：\n" + mdFile.getAbsolutePath()
                        + (ok ? "" : "\n\n注意：该文件未解析到音视频流，可能不是有效的媒体文件。"),
                new String[]{"查看", "分享文件"}, null, new PanelAction() {
                    @Override
                    public void run(int which) {
                        if (which == 0) {
                            Intent i = new Intent(MainActivity.this, MdActivity.class);
                            i.putExtra("md_file", mdFile.getAbsolutePath());
                            i.putExtra("title", mdFile.getName());
                            i.putExtra("dark", isNight());
                            startActivity(i);
                        } else {
                            shareInfoMd(mdFile);
                        }
                    }
                });
    }

    /**
     * 分享属性信息：私有目录里的 md 无法直接给其他应用读（v3.5 把「属性信息」搬到 App 专属目录后，
     * ShareProvider 映射不到，分享必然失败）。所以分享前先导出到输出目录下的「属性信息」子目录，
     * 再走标准的 ShareProvider URI 拉起系统分享/IntentResolver。
     */
    private void shareInfoMd(final File mdFile) {
        if (mdFile == null || !mdFile.isFile()) {
            toast("属性信息文件不存在，请重新生成");
            return;
        }
        setStatus("属性信息：正在导出到输出目录…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                final File pub = exportInfoForShare(mdFile);
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (pub == null) {
                            setStatus("属性信息：导出到输出目录失败");
                            toast("导出到输出目录失败，无法分享");
                            return;
                        }
                        setStatus("属性信息已导出：" + pub.getAbsolutePath());
                        appendLog("[信息] 属性信息已导出供分享：" + pub.getAbsolutePath());
                        shareFile(pub);
                    }
                });
            }
        }).start();
    }

    /** 把私有目录里的 md 复制到 {输出目录}/属性信息/ 下，返回公共区文件；失败返回 null */
    private File exportInfoForShare(File mdFile) {
        try {
            File dir = new File(OUT_DIR, INFO_EXPORT_DIR);
            if (!dir.isDirectory() && !dir.mkdirs()) {
                logError("属性信息导出失败：无法创建 " + dir.getAbsolutePath());
                return null;
            }
            File dst = new File(dir, mdFile.getName());
            InputStream in = new FileInputStream(mdFile);
            java.io.FileOutputStream out = new java.io.FileOutputStream(dst);
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            out.getFD().sync();
            out.close();
            in.close();
            if (!dst.isFile() || dst.length() != mdFile.length()) {
                logError("属性信息导出失败：写入不完整 " + dst.getAbsolutePath());
                return null;
            }
            return dst;
        } catch (Throwable t) {
            logError("属性信息导出异常：" + t);
            return null;
        }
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

    /* ---------- B站缓存：浏览缓存目录并合成（v3.3） ---------- */

    /** B站缓存条目（一个 entry.json 对应一个视频/分P） */
    private static class BiliItem {
        String title = "";
        String subTitle = "";
        String dirPath = "";
        String coverPath = null;
        String videoPath = null;
        String audioPath = null;
        String quality = "";
        String qualityDesc = "";
        /** 来源空间：0 = 主空间，999 = 双开空间 */
        int space = 0;
        /** 原始缓存目录（只导入了 entry.json/cover.jpg，合成时按需从这儿取 m4s） */
        String remoteDir = "";
        /** 该条目是否有大文件（m4s）放在 remoteDir 里待取 */
        boolean mediaRemote = false;
        /** 直读模式：videoPath/audioPath 是 B站 原始缓存里的路径，由特权通道读取（不落本地） */
        boolean direct = false;
        /** 直读模式下封面在原始缓存里的路径 */
        String coverRemote = "";
        long totalSize = 0;
        /** 完整性标记（v3.5）：缺 entry / 缺源文件 / 缺封面，用于列表角标与操作拦截 */
        boolean hasEntry = true;
        boolean hasVideo = true;
        boolean hasAudio = true;
        boolean hasCover = true;
        /** 损坏：源文件缺 video.m4s 或 audio.m4s（缺 entry 不算红角标） */
        boolean damaged() {
            return !hasVideo || !hasAudio;
        }
        /** 是否可正常合成 */
        boolean operative() {
            return hasVideo;
        }
        /** 缺失项描述，用于控制台与弹窗 */
        String missingText() {
            StringBuilder b = new StringBuilder();
            if (!hasEntry) b.append("entry.json ");
            if (!hasVideo) b.append("video.m4s ");
            if (!hasCover) b.append("cover.jpg ");
            return b.toString().trim();
        }
        /** entry.json 里的 total_time_milli（毫秒），0 表示未知 */
        long durationMs = 0;
        /** 后台探测得到的编码与时长，未探测时为空 */
        String codec = "";
        String duration = "";
    }

    /** 缓存目录候选：优先原始位置（个别系统/旧版本可读），其余是用户手动复制后的位置 */
    private String[] biliRootCandidates() {
        return new String[]{
                // 导入后的位置（分空间存放，便于标记双开）
                OUT_DIR + "/bili-cache/0",
                OUT_DIR + "/bili-cache/999",
                "/sdcard/Download/ffmpeg-gui/bili-cache/0",
                "/sdcard/Download/ffmpeg-gui/bili-cache/999",
                // 原始位置（个别系统/旧版本或已授权通道可读）
                "/storage/emulated/0/Android/data/tv.danmaku.bili/download",
                "/storage/emulated/999/Android/data/tv.danmaku.bili/download",
                "/sdcard/Android/data/tv.danmaku.bili/download",
                // 旧的平铺导入目录（保持兼容）
                OUT_DIR + "/bili-cache",
                "/sdcard/Download/BiliCache",
                OUT_DIR + "/B站缓存",
                "/sdcard/Download/bili"
        };
    }

    /**
     * 封面框 / 信息区的中性兜底文案（v3.9）。
     * 从前按 hasEntry / hasCover 猜「到底缺哪一样」，但缺 entry.json 时封面往往还在、
     * 只是路径没被定位到，会给完好的项目误标成「视频信息缺失」。
     * 现在不猜了：没读到就统一写这一句，真读到内容自然就被盖掉。
     */
    private static final String MISSING_COVER_OR_INFO = "封面/视频信息缺失或损坏";

    /** 原始缓存目录（主空间 + 双开空间），导入时逐个处理 */
    private static final String[][] BILI_SRC_ALL = {
            {"0", "/storage/emulated/0/Android/data/tv.danmaku.bili/download"},
            {"999", "/storage/emulated/999/Android/data/tv.danmaku.bili/download"},
    };

    /** 扫描所有候选目录，返回第一个有内容的缓存根；没有则 null */
    private File findBiliRoot() {
        for (String c : biliRootCandidates()) {
            File f = new File(c);
            if (!f.isDirectory() || !f.canRead()) {
                continue;
            }
            File[] kids = f.listFiles();
            if (kids != null && kids.length > 0) {
                return f;
            }
        }
        return null;
    }

    /** 递归收集缓存条目：download/<id>/<cid>/entry.json，深度不超过 3 */
    private void collectBiliItems(File dir, java.util.List<BiliItem> out, int depth) {
        if (dir == null || depth > 3 || out.size() >= 300) {
            return;
        }
        File[] kids = dir.listFiles();
        if (kids == null) {
            return;
        }
        for (File k : kids) {
            if (!k.isDirectory()) {
                continue;
            }
            File entry = new File(k, "entry.json");
            if (entry.isFile()) {
                BiliItem it = parseBiliEntry(k, entry);
                if (it != null && it.videoPath != null) {
                    out.add(it);
                }
            } else {
                collectBiliItems(k, out, depth + 1);
            }
        }
    }

    /** 解析单个条目：读 entry.json 的 title + 同目录 cover.jpg + 找 m4s */
    private BiliItem parseBiliEntry(File dir, File entryJson) {
        try {
            String json = readTextFile(entryJson, 256 * 1024);
            if (json == null) {
                return null;
            }
            org.json.JSONObject o = new org.json.JSONObject(json);
            BiliItem it = new BiliItem();
            it.dirPath = dir.getAbsolutePath();
            String dp = it.dirPath.replace('\\', '/');
            it.space = (dp.contains("/emulated/999/") || dp.contains("/bili-cache/999")
                    || dp.contains("/bili-cache/999/")) ? 999 : 0;
            it.title = trimTo(o.optString("title"), "");
            // PGC 的 title 是分集名，season_title 才是剧名，这里拼成「剧名 · 分集」
            String season = trimTo(o.optString("season_title"), "");
            String part = "";
            org.json.JSONObject pd = o.optJSONObject("page_data");
            if (pd != null) {
                part = trimTo(pd.optString("part"), "");
            }
            if (it.title.length() == 0) {
                it.title = part.length() > 0 ? part : dir.getName();
            }
            it.subTitle = season.length() > 0 && !season.equals(it.title) ? season
                    : (part.length() > 0 && !part.equals(it.title) ? part : "");

            // 封面：同目录 cover.jpg，其次上级目录
            File cover = new File(dir, "cover.jpg");
            if (!cover.isFile()) {
                cover = new File(dir.getParentFile(), "cover.jpg");
            }
            it.coverPath = cover.isFile() ? cover.getAbsolutePath() : null;
            it.hasEntry = true;
            it.hasCover = it.coverPath != null;

            // 条目来自「只导入小文件」时，本地没有 m4s：仍然返回，合成时再取
            boolean hasLocalMedia = false;
            java.util.List<File> qDirs = new java.util.ArrayList<File>();
            File[] kids = dir.listFiles();
            if (kids != null) {
                for (File k : kids) {
                    if (k.isDirectory() && new File(k, "video.m4s").isFile()) {
                        qDirs.add(k);
                    }
                }
            }
            // 也有 video.m4s 直接放在条目目录下的情况
            if (qDirs.isEmpty() && new File(dir, "video.m4s").isFile()) {
                qDirs.add(dir);
            }
            File best = null;
            long bestSize = -1;
            for (File q : qDirs) {
                File v = new File(q, "video.m4s");
                long sz = v.length();
                if (sz > bestSize) {
                    bestSize = sz;
                    best = q;
                }
            }
            if (best == null) {
                // 本地只有 entry.json/cover.jpg：记录原始目录，等合成时按需拉取
                it.remoteDir = remoteDirOf(it.dirPath);
                it.mediaRemote = it.remoteDir.length() > 0;
                it.quality = trimTo(o.optString("type_tag"), "");
                it.totalSize = o.optLong("total_bytes", 0);
                hasLocalMedia = false;
                // 既没有本地 m4s 也没有可直读的原始目录 → 源文件缺失，操作必须拦
                it.hasVideo = it.mediaRemote;
                it.hasAudio = it.mediaRemote;
            } else {
                it.videoPath = new File(best, "video.m4s").getAbsolutePath();
                File audio = new File(best, "audio.m4s");
                it.audioPath = audio.isFile() ? audio.getAbsolutePath() : null;
                it.hasVideo = true;
                it.hasAudio = it.audioPath != null;
                it.quality = best.equals(dir) ? "" : best.getName();
            }
            it.qualityDesc = trimTo(o.optString("quality_pithy_description"), "");
            it.durationMs = o.optLong("total_time_milli", 0);
            if (it.durationMs <= 0) {
                it.durationMs = o.optLong("total_time", 0) * 1000L;
            }
            if (hasLocalMedia || it.videoPath != null) {
                long total = new File(it.videoPath).length()
                        + (it.audioPath != null ? new File(it.audioPath).length() : 0);
                it.totalSize = total;
            }
            return it;
        } catch (Exception e) {
            logDebug("解析缓存条目失败：" + entryJson + " → " + e);
            return null;
        }
    }

    private String trimTo(String s, String def) {
        if (s == null || "null".equals(s)) {
            return def;
        }
        s = s.trim();
        return s.length() > 0 ? s : def;
    }

    /** 读文本文件（限制最大字节，避免读到超大文件） */
    private String readTextFile(File f, int maxBytes) {
        java.io.FileInputStream in = null;
        try {
            in = new java.io.FileInputStream(f);
            byte[] buf = new byte[Math.min((int) f.length(), maxBytes)];
            int n = in.read(buf);
            if (n <= 0) {
                return "";
            }
            return new String(buf, 0, n, "UTF-8");
        } catch (Exception e) {
            return null;
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (Exception ignored) {
                }
            }
        }
    }

    /**
     * 带超时的 runCapture（v3.8）：探测这类「只为锦上添花」的动作不能拖住主任务。
     * 超时直接 destroy 并返回已读到的部分，调用方按拿不到处理。
     */
    private String runCaptureWithTimeout(java.util.List<String> cmd, long timeoutMs) {
        StringBuilder sb = new StringBuilder();
        Process p = null;
        try {
            ProcessBuilder pb = new ProcessBuilder(cmd);
            pb.redirectErrorStream(true);
            p = pb.start();
            final Process proc = p;
            Thread killer = new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        Thread.sleep(timeoutMs);
                        try {
                            proc.destroy();
                        } catch (Exception ignored) {
                        }
                    } catch (InterruptedException ignored) {
                    }
                }
            });
            killer.setDaemon(true);
            killer.start();
            BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), "UTF-8"));
            String line;
            int n = 0;
            while ((line = r.readLine()) != null && n < 500) {
                sb.append(line).append('\n');
                n++;
            }
            p.waitFor();
            killer.interrupt();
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

    /** 静默执行并抓输出（探测编码/时长用，不写进控制台） */
    private String runCapture(java.util.List<String> cmd) {
        StringBuilder sb = new StringBuilder();
        try {
            ProcessBuilder pb = new ProcessBuilder(cmd);
            pb.redirectErrorStream(true);
            Process p = pb.start();
            BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), "UTF-8"));
            String line;
            int n = 0;
            while ((line = r.readLine()) != null && n < 500) {
                sb.append(line).append('\n');
                n++;
            }
            p.waitFor();
        } catch (Exception e) {
            sb.append("ERR ").append(e);
        }
        return sb.toString();
    }

    /** 探测缓存的视频编码与时长 */
    private void probeBiliItem(final BiliItem it) {
        if (it == null || it.videoPath == null || it.codec.length() > 0) {
            return;
        }
        if (it.direct) {
            probeDirectCodec(it);
            return;
        }
        String out = runCapture(Arrays.asList(ffmpegBin.getAbsolutePath(), "-hide_banner", "-i", it.videoPath));
        java.util.regex.Matcher mc = java.util.regex.Pattern
                .compile("Video:\\s*([a-zA-Z0-9_]+)").matcher(out);
        if (mc.find()) {
            it.codec = mc.group(1);
        }
        java.util.regex.Matcher md = java.util.regex.Pattern
                .compile("Duration:\\s*(\\d{2}:\\d{2}:\\d{2})").matcher(out);
        if (md.find()) {
            it.duration = md.group(1);
        }
    }

    /** 内置 ffmpeg 是否带 AV1 解码器（libdav1d）：v3.3 起内置二进制已加入 AV1 解码 */
    private Boolean ffgHasAv1 = null;

    private boolean ffmpegHasAv1Decoder() {
        if (ffgHasAv1 != null) {
            return ffgHasAv1;
        }
        boolean has = false;
        try {
            String out = runCapture(Arrays.asList(ffmpegBin.getAbsolutePath(), "-hide_banner", "-decoders"));
            has = out != null && (out.contains("libdav1d") || out.contains(" av1 "));
        } catch (Throwable t) {
            logDebug("探测 AV1 解码器失败：" + t);
        }
        ffgHasAv1 = has;
        return has;
    }

    /** 内置 ffmpeg 能否把该编码解出来转 H.264（AV1 需要 libdav1d 解码器） */
    private boolean canTranscodeBili(String codec) {
        if (codec == null || codec.length() == 0) {
            return true;
        }
        String c = codec.toLowerCase(java.util.Locale.US);
        if (c.contains("av1")) {
            return ffmpegHasAv1Decoder();
        }
        return c.contains("h264") || c.contains("hevc") || c.contains("vp8")
                || c.contains("vp9") || c.contains("mpeg4") || c.contains("mpeg2video");
    }

    /* ---------- B站缓存：访问方式（root / adb / hook / 传统） ---------- */

    /** 访问方式 */
    private static final int BILI_MODE_AUTO = 0;
    private static final int BILI_MODE_SHIZUKU = 1;
    private static final int BILI_MODE_ROOT = 2;
    private static final int BILI_MODE_ADB = 3;
    private static final int BILI_MODE_TRAD = 4;
    private static final String[] BILI_MODE_NAMES = {"自动", "Shizuku", "root", "adb", "传统"};
    private static final String[] BILI_MODE_DESC = {
            "按 root → Shizuku → adb → 传统 依次尝试",
            "用 Shizuku 以 shell 身份读缓存（无需 root）",
            "用 su 直接读原始缓存（首次会弹 root 授权）",
            "给出一条 adb 命令，电脑上执行一次即可",
            "直接选视频/音频文件合成（3.2 方式）"
    };
    /** 访问方式的展示顺序：权限从高到低、手续从简到繁（默认 root） */
    private static final int[] BILI_MODE_ORDER = {
            BILI_MODE_ROOT, BILI_MODE_SHIZUKU, BILI_MODE_ADB, BILI_MODE_TRAD, BILI_MODE_AUTO
    };
    /** Shizuku 授权请求码 */
    private static final int REQ_SHIZUKU = 402;
    /** 原始缓存目录与导入位置 */
    private static final String BILI_SRC = "/sdcard/Android/data/tv.danmaku.bili/download";
    private static final String BILI_IMPORT = OUT_DIR + "/bili-cache";

    private int biliMode() {
        // v3.5：默认 root（最高权限、手续最简）；老版本存的「自动」保持可用
        return prefs == null ? BILI_MODE_ROOT : prefs.getInt("bili_mode", BILI_MODE_ROOT);
    }

    private void setBiliMode(int m) {
        if (prefs != null) {
            prefs.edit().putInt("bili_mode", m).apply();
        }
    }

    /** 等进程结束，带超时；超时返回 -1 并杀掉（su 授权框可能长时间不响应） */
    private int waitProcess(Process p, long timeoutMs) {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            try {
                return p.exitValue();
            } catch (IllegalThreadStateException e) {
                try {
                    Thread.sleep(60);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    return -1;
                }
            }
        }
        try {
            p.destroy();
        } catch (Exception ignored) {
        }
        return -1;
    }

    /** hasRoot 结果缓存：刷新列表时逐张封面回落 root 用，避免每次都起 su（-1 未检测 0 否 1 是） */
    private int rootCache = -1;

    /** 当前设备上 su 是否可用（root 模式的前提）；最多等 6 秒，避免卡住 */
    private boolean hasRoot() {
        if (rootCache >= 0) {
            return rootCache == 1;
        }
        Process p = null;
        try {
            p = Runtime.getRuntime().exec(new String[]{"su", "-c", "id"});
            final StringBuilder sb = new StringBuilder();
            final Process fp = p;
            Thread reader = new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        BufferedReader r = new BufferedReader(
                                new InputStreamReader(fp.getInputStream(), "UTF-8"));
                        String line = r.readLine();
                        if (line != null) {
                            sb.append(line);
                        }
                    } catch (Exception ignored) {
                    }
                }
            });
            reader.start();
            int code = waitProcess(p, 6000);
            reader.join(500);
            rootCache = (code == 0 && sb.toString().contains("uid=0")) ? 1 : 0;
            return rootCache == 1;
        } catch (Exception e) {
            rootCache = 0;
            return false;
        } finally {
            if (p != null) {
                try {
                    p.destroy();
                } catch (Exception ignored) {
                }
            }
        }
    }

    /**
     * 模式 → 实际可用的数据来源。
     * auto：root 可用就用 root，否则传统；显式选择的模式若前提不满足，回落到传统并提示。
     */
    private int resolveBiliMode() {
        int m = biliMode();
        if (m == BILI_MODE_AUTO) {
            // 权限从高到低：root → Shizuku → adb（仅曾配对成功）→ 传统
            if (hasRoot()) {
                return BILI_MODE_ROOT;
            }
            if (shizukuReady()) {
                return BILI_MODE_SHIZUKU;
            }
            if (prefs != null && prefs.getBoolean("bili_adb_ok", false) && biliAdbConnected()) {
                return BILI_MODE_ADB;
            }
            return BILI_MODE_TRAD;
        }
        if (m == BILI_MODE_SHIZUKU) {
            return shizukuReady() ? BILI_MODE_SHIZUKU : BILI_MODE_TRAD;
        }
        if (m == BILI_MODE_ROOT) {
            return hasRoot() ? BILI_MODE_ROOT : BILI_MODE_TRAD;
        }
        return m;
    }

    /** adb 通道是否仍然在线（BiliAdb 是内存单例，进程重启后连接就没了，不能只看持久标记） */
    private boolean biliAdbConnected() {
        try {
            return BiliAdb.get(getApplicationContext()).isConnected();
        } catch (Throwable t) {
            return false;
        }
    }

    /** 扫描通道优先级：所选通道在前，然后按 root → Shizuku → adb 降级（去重，跳过传统/自动） */
    private int[] biliScanChain(int start) {
        int[] candidates = {start, BILI_MODE_ROOT, BILI_MODE_SHIZUKU, BILI_MODE_ADB};
        java.util.List<Integer> list = new java.util.ArrayList<Integer>();
        for (int m : candidates) {
            if (m == BILI_MODE_TRAD || m == BILI_MODE_AUTO) {
                continue;
            }
            if (!list.contains(m)) {
                list.add(m);
            }
        }
        int[] out = new int[list.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = list.get(i);
        }
        return out;
    }

    /** Shizuku 可用且已授权 */
    private boolean shizukuReady() {
        try {
            return ShizukuShell.available() && ShizukuShell.granted();
        } catch (Throwable t) {
            return false;
        }
    }

    /** Shizuku 是否已安装（服务是否在跑） */
    private boolean shizukuInstalled() {
        try {
            return ShizukuShell.available();
        } catch (Throwable t) {
            return false;
        }
    }

    /** root 模式：用 su 把原始缓存目录复制到可读位置（首次会弹 root 授权） */
    private void importBiliByRoot(final Runnable after) {
        toast("正在用 root 导入缓存…");
        appendLog("[信息] B站缓存：root 模式导入 " + BILI_SRC + " → " + BILI_IMPORT);
        setStatus("B站缓存：正在用 root 导入…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                final boolean ok = runSuImport();
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (ok) {
                            toast("导入完成");
                            if (after != null) {
                                after.run();
                            }
                        } else {
                            toast("root 导入失败：可能未授权 root，请查看日志");
                            showBiliModePanel();
                        }
                    }
                });
            }
        }).start();
    }

    /** 本地导入目录 → 原始缓存目录（只导入了 entry.json/cover.jpg，m4s 还在原始位置） */
    private String remoteDirOf(String localDir) {
        if (localDir == null) {
            return "";
        }
        String p = localDir.replace('\\', '/');
        for (String[] src : BILI_SRC_ALL) {
            String marker = "/bili-cache/" + src[0] + "/";
            int i = p.indexOf(marker);
            if (i >= 0) {
                return src[1] + "/" + p.substring(i + marker.length());
            }
        }
        return "";
    }

    /**
     * 生成导入命令：只复制 entry.json 与 cover.jpg（很小，几十 MB 量级），
     * m4s 等大文件等用户选定条目、真正合成时再按需拉取，避免把几 GB 缓存全拷一遍。
     */
    private String biliCopyCommand(boolean withDone) {
        StringBuilder sb = new StringBuilder();
        for (String[] src : BILI_SRC_ALL) {
            String space = src[0];
            String from = src[1];
            String dest = BILI_IMPORT + "/" + space;
            sb.append("if [ -d '").append(from).append("' ]; then ");
            sb.append("mkdir -p '").append(dest).append("'; ");
            sb.append("find '").append(from).append("' -name entry.json 2>/dev/null | while read e; do ")
                    .append("d=$(dirname \"$e\"); rel=${d#").append(from).append("/}; ")
                    .append("mkdir -p \"").append(dest).append("/$rel\"; ")
                    .append("cp \"$e\" \"").append(dest).append("/$rel/\" 2>/dev/null; ")
                    .append("if [ -f \"$d/cover.jpg\" ]; then cp \"$d/cover.jpg\" \"").append(dest)
                    .append("/$rel/\" 2>/dev/null; fi; ")
                    .append("done; echo \"OK:").append(space).append("\"; ")
                    .append("else echo \"SKIP:").append(space).append("\"; fi; ");
        }
        if (withDone) {
            sb.append("echo DONE");
        }
        return sb.toString();
    }

    /** 把某个条目真正需要的 m4s 从原始缓存拉取到本地（合成前调用） */
    private boolean ensureLocalMedia(BiliItem it) {
        if (it == null) {
            return false;
        }
        if (it.videoPath != null && new File(it.videoPath).isFile()) {
            return true;
        }
        if (it.remoteDir == null || it.remoteDir.length() == 0) {
            return false;
        }
        // 原始目录下找含 video.m4s 的清晰度子目录，复制整个子目录（只有两三个文件）
        String script = "d='" + shq(it.remoteDir) + "'; "
                + "q=\"\"; for x in \"$d\"/*/; do if [ -f \"$x/video.m4s\" ]; then "
                + "sz=$(wc -c < \"$x/video.m4s\" 2>/dev/null); "
                + "if [ -z \"$best\" ] || [ \"$sz\" -gt \"$best\" ]; then best=$sz; q=\"$x\"; fi; fi; done; "
                + "if [ -z \"$q\" ] && [ -f \"$d/video.m4s\" ]; then q=\"$d/\"; fi; "
                + "if [ -z \"$q\" ]; then echo NOQ; exit 0; fi; "
                + "mkdir -p '" + shq(it.dirPath + "/media") + "'; "
                + "cp \"${q}video.m4s\" '" + shq(it.dirPath + "/media") + "/' && "
                + "if [ -f \"${q}audio.m4s\" ]; then cp \"${q}audio.m4s\" '" + shq(it.dirPath + "/media") + "/'; fi; "
                + "echo MEDIA_OK";
        try {
            String out;
            int mode = resolveBiliMode();
            if (mode == BILI_MODE_SHIZUKU) {
                out = ShizukuShell.exec(script);
            } else if (mode == BILI_MODE_ROOT) {
                out = execSu(script);
            } else if (mode == BILI_MODE_ADB) {
                BiliAdb adb = BiliAdb.get(this);
                out = adb.exec(script);
            } else {
                out = null;
            }
            if (out == null || !out.contains("MEDIA_OK")) {
                logError("拉取缓存文件失败（" + BILI_MODE_NAMES[biliMode()] + "）："
                        + (out == null ? "通道不可用" : out.trim()));
                return false;
            }
        } catch (Throwable t) {
            logError("拉取缓存文件异常：" + t);
            return false;
        }
        File v = new File(it.dirPath + "/media/video.m4s");
        if (!v.isFile()) {
            return false;
        }
        it.videoPath = v.getAbsolutePath();
        File a = new File(it.dirPath + "/media/audio.m4s");
        it.audioPath = a.isFile() ? a.getAbsolutePath() : null;
        return true;
    }

    /**
     * 用 su 执行一条命令并返回输出。
     *
     * v3.9 修复：以前先 `while (readLine != null)` 再 `waitProcess(60s)`，
     * 那个 60 秒超时要等读完流才生效——su 一直不输出也不退出时会永远卡在 readLine 上，
     * 超时形同虚设（root 授权框没弹/被拒时就会这样）。
     * 现在读流放到后台线程，主流程只看总超时。
     */
    private String execSu(String script) {
        Process p = null;
        try {
            p = Runtime.getRuntime().exec(new String[]{"su", "-c", script});
            final Process proc = p;
            final StringBuilder sb = new StringBuilder();
            Thread reader = new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        BufferedReader r = new BufferedReader(
                                new InputStreamReader(proc.getInputStream(), "UTF-8"));
                        String line;
                        while ((line = r.readLine()) != null) {
                            synchronized (sb) {
                                sb.append(line).append('\n');
                            }
                        }
                    } catch (Throwable ignored) {
                    }
                }
            });
            reader.setDaemon(true);
            reader.start();
            int code = waitProcess(p, 60000);
            if (code == -1) {
                proc.destroy();
                return null;   // 超时：让调用方按「通道不可用」处理
            }
            String out;
            synchronized (sb) {
                out = sb.toString();
            }
            return code == 0 ? out : out + " EXIT=" + code;
        } catch (Exception e) {
            return null;
        } finally {
            if (p != null) {
                try {
                    p.destroy();
                } catch (Exception ignored) {
                }
            }
        }
    }

    /** 执行 su 复制；成功返回 true */
    private boolean runSuImport() {
        Process p = null;
        try {
            String cmd = biliCopyCommand(false);
            p = Runtime.getRuntime().exec(new String[]{"su", "-c", cmd});
            // v3.9：读流放后台线程，超时才真正生效（同 execSu 的问题）
            final Process proc = p;
            Thread reader = new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        BufferedReader r = new BufferedReader(
                                new InputStreamReader(proc.getInputStream(), "UTF-8"));
                        String line;
                        while ((line = r.readLine()) != null) {
                            appendLog("[root] " + line);
                        }
                    } catch (Throwable ignored) {
                    }
                }
            });
            reader.setDaemon(true);
            reader.start();
            int code = waitProcess(p, 10 * 60 * 1000L);
            appendLog("[信息] root 导入退出码=" + code + (code == -1 ? "（超时或未授权）" : ""));
            return code == 0;
        } catch (Exception e) {
            logError("root 导入异常：" + e);
            return false;
        } finally {
            if (p != null) {
                try {
                    p.destroy();
                } catch (Exception ignored) {
                }
            }
        }
    }

    /** Shizuku 模式：以 shell 身份把原始缓存复制到可读位置 */
    private boolean runShizukuImport() {
        try {
            String cmd = biliCopyCommand(false);
            appendLog("[信息] Shizuku 导入命令：" + cmd);
            String out = ShizukuShell.exec(cmd);
            if (out == null) {
                logError("Shizuku 执行失败：user service 未就绪或未授权");
                return false;
            }
            appendLog("[shizuku] " + out.trim().replace("\n", " | "));
            // 至少要有一个空间复制成功
            return out.contains("OK:0") || out.contains("OK:999");
        } catch (Throwable t) {
            logError("Shizuku 导入异常：" + t);
            return false;
        }
    }

    /** adb 连接/发现端口的时间预算（库默认是无限等待，端口填错会让界面卡死） */
    private static final long ADB_CONNECT_TIMEOUT_SEC = 15;
    private static final long ADB_MDNS_TIMEOUT_MS = 5000;

    /** adb 模式：给出可复制的命令 */
    /** adb 方式页：电脑拉起 + 无线调试（App 内） */
    private void showBiliAdbPanel() {
        curPanel = PANEL_ADB;
        LinearLayout root = panelRoot("B站缓存 · adb 方式", "电脑拉起 / 无线调试（App 内）");
        LinearLayout card = panelCard(root);

        card.addView(panelMessage(
                "【方式一】电脑拉起（最省事，不用配对）\n"
                        + "在电脑上执行下面这条命令，缓存就会被导入："));

        LinearLayout row = panelRow(card);
        Button bCopy = panelButton("复制命令", R.drawable.bg_btn_muted, R.attr.cBtnMutedText);
        bCopy.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                copyToClipboard("adb shell \"mkdir -p " + BILI_IMPORT + " && cp -r "
                        + BILI_SRC + "/. " + BILI_IMPORT + "/\"");
                toast("命令已复制");
            }
        });
        row.addView(bCopy);
        Button bRescan = panelButton("重新扫描", R.drawable.bg_btn_primary, R.attr.cBtnPrimaryText);
        bRescan.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showBiliCache();
            }
        });
        row.addView(bRescan);

        card.addView(panelMessage(
                "【方式二】无线调试（App 内完成，不需要电脑）\n"
                        + "1. 设置 → 开发者选项 → 无线调试 → 开启\n"
                        + "2. 点「使用配对码配对设备」，把弹窗里的端口和 6 位配对码填到下面\n"
                        + "3. 点下面**一个**按钮：填了配对信息就「配对并连接」，没填就直接「连接」\n"
                        + "配对只需做一次；配对成功后配置会记住，下次只要点「连接」（端口没变时会自动重连）。"));

        final EditText etPairPort = panelInput("配对端口（配对弹窗里显示，只有首次配对要填）",
                android.text.InputType.TYPE_CLASS_NUMBER);
        card.addView(etPairPort);
        final EditText etPairCode = panelInput("6 位配对码（只有首次配对要填）",
                android.text.InputType.TYPE_CLASS_NUMBER);
        card.addView(etPairCode);

        final EditText etConnPort = panelInput("连接端口（无线调试主页面显示）",
                android.text.InputType.TYPE_CLASS_NUMBER);
        card.addView(etConnPort);

        // v3.6：记住上次成功配对/连接的端口，避免每次都回设置里抄一遍
        final int savedConn = prefs == null ? 0 : prefs.getInt("adb_conn_port", 0);
        final int savedPair = prefs == null ? 0 : prefs.getInt("adb_pair_port", 0);
        if (savedConn > 0) {
            etConnPort.setText(String.valueOf(savedConn));
        }
        if (savedPair > 0) {
            etPairPort.setText(String.valueOf(savedPair));
        }

        String initStatus;
        if (biliAdbConnected()) {
            initStatus = "状态：已连接（无线调试可用）";
        } else if (prefs != null && prefs.getBoolean("adb_paired", false)) {
            initStatus = "状态：已配对过（可直接点「连接」）";
        } else {
            initStatus = "状态：未配对";
        }
        final android.widget.TextView tvStatus = panelMessage(initStatus);
        card.addView(tvStatus);

        LinearLayout row2 = panelRow(card);
        // v3.6：把原来的「配对」「连接」两个按钮合成一个——用户不用再理解这是两个阶段
        final Button bGo = panelButton("连接", R.drawable.bg_btn_primary, R.attr.cBtnPrimaryText);
        // 按钮文案跟着输入变：填了配对信息就说明这是首次配对，点它就是「配对并连接」
        final android.text.TextWatcher tw = new android.text.TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int st, int c, int a) {
            }

            @Override
            public void onTextChanged(CharSequence s, int st, int b, int c) {
            }

            @Override
            public void afterTextChanged(android.text.Editable e) {
                boolean pairMode = parseIntSafe(etPairPort.getText().toString()) > 0
                        || etPairCode.getText().length() > 0;
                bGo.setText(pairMode ? "配对并连接" : "连接");
            }
        };
        etPairPort.addTextChangedListener(tw);
        etPairCode.addTextChangedListener(tw);
        bGo.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                final int pp = parseIntSafe(etPairPort.getText().toString());
                final String code = etPairCode.getText().toString().trim();
                final int cp = parseIntSafe(etConnPort.getText().toString());
                final boolean hasPairPort = pp > 0;
                final boolean hasCode = code.length() > 0;
                if (hasPairPort != hasCode) {
                    toast(hasPairPort ? "配对端口和配对码要一起填" : "配对码要和配对端口一起填");
                    return;
                }
                if (pp > 0 && (code.length() != 6 || !code.matches("\\d{6}"))) {
                    toast("配对码是 6 位数字");
                    return;
                }
                bGo.setEnabled(false);
                // 端口连通性预检：无线调试没开时立刻说清楚，避免用户对着「连接中…」等 15 秒
                if (cp > 0 && !probeLocalPort(cp)) {
                    bGo.setEnabled(true);
                    tvStatus.setText("状态：端口 " + cp + " 连不上——无线调试可能没开，"
                            + "或端口已经变了（重开无线调试后端口通常变）");
                    return;
                }
                if (pp > 0) {
                    // 有配对信息：先配对，成功后再用连接端口（或自动发现的端口）连接
                    tvStatus.setText("状态：配对中…");
                    new Thread(new Runnable() {
                        @Override
                        public void run() {
                            final boolean ok;
                            try {
                                BiliAdb adb = BiliAdb.get(MainActivity.this);
                                ok = adb.pair(pp, code);
                            } catch (Throwable t) {
                                appendLog("[错误] adb 配对异常：" + t);
                                ui.post(new Runnable() {
                                    @Override
                                    public void run() {
                                        bGo.setEnabled(true);
                                        tvStatus.setText("状态：配对失败（见日志）");
                                    }
                                });
                                return;
                            }
                            appendLog("[信息] adb 配对" + (ok ? "成功" : "失败"));
                            ui.post(new Runnable() {
                                @Override
                                public void run() {
                                    if (!ok) {
                                        bGo.setEnabled(true);
                                        tvStatus.setText("状态：配对失败，检查配对码/端口，或重开配对弹窗");
                                        return;
                                    }
                                    if (prefs != null) {
                                        prefs.edit()
                                                .putBoolean("adb_paired", true)
                                                .putInt("adb_pair_port", pp)
                                                .apply();
                                    }
                                    // 配对码是一次性的：成功之后立刻清掉，
                                    // 免得用户下次点「连接」又把旧码发一遍（系统会拒绝）
                                    etPairCode.setText("");
                                    tvStatus.setText("状态：配对成功，正在连接…");
                                    doAdbConnect(cp, tvStatus, bGo);
                                }
                            });
                        }
                    }).start();
                } else {
                    // 没填配对信息：直接连接（端口留空则自动发现）
                    tvStatus.setText(cp > 0 ? "状态：连接中…" : "状态：自动发现端口并连接…");
                    doAdbConnect(cp, tvStatus, bGo);
                }
            }
        });
        row2.addView(bGo);

        // 断开入口：之前连上之后没有任何办法主动断开，只能杀进程
        final Button bDisc = panelButton("断开", R.drawable.bg_btn_muted, R.attr.cBtnMutedText);
        bDisc.setEnabled(biliAdbConnected());
        bDisc.setAlpha(biliAdbConnected() ? 1f : 0.5f);
        bDisc.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    BiliAdb.get(MainActivity.this).disconnectQuietly();
                } catch (Exception e) {
                    appendLog("[警告] adb 断开异常：" + e);
                }
                if (prefs != null) {
                    prefs.edit().putBoolean("bili_adb_ok", false).apply();
                }
                bDisc.setEnabled(false);
                bDisc.setAlpha(0.5f);
                tvStatus.setText("状态：已断开（可随时重新点「连接」）");
                appendLog("[信息] adb 已断开");
            }
        });
        row2.addView(bDisc);

        panelBack(root, null, new Runnable() {
            @Override
            public void run() {
                showBiliModePanel();
            }
        });
        panelShow(root);
    }

    /**
     * adb 连接：成功后写标记、直接读缓存并进入列表（配对成功也会自动走这里）。
     * v3.6：cp <= 0 时改用 mDNS 自动发现端口；连接前设 15 秒超时，避免端口填错时界面无限卡住；
     * 失败时按异常类型给出可操作提示，按钮重新可点。
     */
    private void doAdbConnect(final int cp, final android.widget.TextView tvStatus,
                              final Button btnGo) {
        tvStatus.setText(cp > 0 ? "状态：连接中…" : "状态：正在自动发现无线调试端口…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                String failText = "状态：连接失败（未配对/端口不对/无线调试已关闭）";
                boolean ok = false;
                int usedPort = cp;
                try {
                    BiliAdb adb = BiliAdb.get(MainActivity.this);
                    adb.setTimeout(ADB_CONNECT_TIMEOUT_SEC, java.util.concurrent.TimeUnit.SECONDS);
                    if (cp > 0) {
                        ok = adb.connect("127.0.0.1", cp);
                    } else {
                        // 端口没填：用 mDNS 发现 _adb-tls-connect._tcp
                        ok = adb.connectAuto(MainActivity.this, ADB_MDNS_TIMEOUT_MS);
                        // 发现成功后把实际端口记下来，下次直接连（省掉一次发现）
                        usedPort = ok ? adb.getLastPort() : 0;
                    }
                } catch (io.github.muntashirakon.adb.AdbPairingRequiredException e) {
                    failText = "状态：这台电脑还没配对过，请填配对端口和 6 位配对码后再试";
                } catch (io.github.muntashirakon.adb.AdbAuthenticationFailedException e) {
                    failText = "状态：密钥被拒（系统里删过授权），请重新配对";
                } catch (InterruptedException e) {
                    failText = "状态：连接超时（端口不对或无线调试已关闭）";
                } catch (Throwable t) {
                    appendLog("[错误] adb 连接异常：" + t);
                    failText = "状态：连接失败（" + t.getClass().getSimpleName() + "）";
                }
                appendLog("[信息] adb 连接" + (ok ? "成功" : "失败")
                        + (usedPort > 0 ? "（端口 " + usedPort + "）" : "（自动发现）"));
                final boolean fOk = ok;
                final String fFail = failText;
                final int fPort = usedPort;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (btnGo != null) {
                            btnGo.setEnabled(true);
                        }
                        if (fOk) {
                            if (prefs != null) {
                                android.content.SharedPreferences.Editor e = prefs.edit()
                                        .putBoolean("bili_adb_ok", true);
                                if (fPort > 0) {
                                    e.putInt("adb_conn_port", fPort);
                                }
                                e.apply();
                            }
                            // 连接成功后才把访问方式切到 adb（失败时不动用户原来的选择）
                            setBiliMode(BILI_MODE_ADB);
                            tvStatus.setText("状态：已连接，正在读取缓存…");
                            showBiliCache();
                        } else {
                            tvStatus.setText(fFail);
                        }
                    }
                });
            }
        }).start();
    }

    /** 本机端口是否可连（无线调试服务监听的端口）；用于连接前的快速预检 */
    private static boolean probeLocalPort(int port) {
        java.net.Socket sk = new java.net.Socket();
        try {
            sk.connect(new java.net.InetSocketAddress("127.0.0.1", port), 1200);
            return true;
        } catch (Throwable t) {
            return false;
        } finally {
            try {
                sk.close();
            } catch (Exception ignored) {
            }
        }
    }

    /** 面板里的单行输入框（与首页输入框同款圆角样式） */
    private EditText panelInput(String hint, int inputType) {
        EditText et = new EditText(this);
        et.setHint(hint);
        et.setHintTextColor(tp(R.attr.cHint));
        et.setTextColor(tp(R.attr.cTextMain));
        et.setTextSize(12);
        et.setInputType(inputType);
        et.setSingleLine(true);
        et.setBackgroundResource(R.drawable.bg_edit);
        et.setPadding(dp(10), dp(6), dp(10), dp(6));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(6), dp(3), dp(6), dp(3));
        et.setLayoutParams(lp);
        return et;
    }

    private int parseIntSafe(String s) {
        try {
            return Integer.parseInt(s.trim());
        } catch (Exception e) {
            return -1;
        }
    }

    /** 无线调试通道导入缓存（App 内直接执行 adb shell 命令） */
    private boolean runAdbImport() {
        try {
            BiliAdb adb = BiliAdb.get(this);
            String out = adb.exec(biliCopyCommand(true));
            if (out == null) {
                logError("adb 导入失败：未连接");
                return false;
            }
            if (!out.contains("DONE")) {
                appendLog("[adb] " + out.trim());
                return false;
            }
            return true;
        } catch (Throwable t) {
            logError("adb 导入异常：" + t);
            return false;
        }
    }


    /** 访问方式选择页 */
    private void showBiliModePanel() {
        final int cur = biliMode();
        final android.widget.TextView[] subtitle = new android.widget.TextView[1];
        curPanel = PANEL_MODE;
        LinearLayout root = panelRoot("B站缓存 · 访问方式",
                "当前：" + BILI_MODE_NAMES[cur] + " · 正在检测本机可用方式…");
        // panelRoot 里副标题是第 2 个子 View
        subtitle[0] = (android.widget.TextView) root.getChildAt(1);
        // 后台检测 root / Shizuku，避免主线程等 su 授权（纯净环境要能立刻给出结论）
        new Thread(new Runnable() {
            @Override
            public void run() {
                final boolean shiz = shizukuInstalled();
                final boolean shizOk = shiz && ShizukuShell.granted();
                final boolean rootOk = hasRoot();
                // 「自动」按钮显示的是自动模式实际会用的通道（root 优先）
                final int resolved = rootOk ? BILI_MODE_ROOT
                        : ((shizOk && !ShizukuShell.recentlyFailed()) ? BILI_MODE_SHIZUKU
                        : BILI_MODE_TRAD);
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (!subtitle[0].isAttachedToWindow()) {
                            return;
                        }
                        StringBuilder b = new StringBuilder();
                        b.append("当前：").append(BILI_MODE_NAMES[cur]).append(" · 本机：");
                        b.append("Shizuku ").append(!shiz ? "未运行"
                                : (shizOk ? "已授权" : "未授权"));
                        b.append(" / root ").append(rootOk ? "可用" : "未授权");
                        b.append(" / adb ").append(biliAdbConnected() ? "已连接"
                                : (prefs != null && prefs.getBoolean("adb_paired", false)
                                ? "已配对未连接" : "未配对"));
                        b.append(" / 传统 始终可用");
                        subtitle[0].setText(b.toString());
                        // 「自动」后面跟当前实际通道
                        updatePanelButtonLabel(root, "自动", (cur == BILI_MODE_AUTO ? "✓ " : "")
                                + "自动（当前：" + BILI_MODE_NAMES[resolved] + "）");
                    }
                });
            }
        }).start();
        LinearLayout card = panelCard(root);
        // 按「权限高→低、手续简→繁」排序：root / Shizuku / adb / 传统 / 自动
        String[] labels = new String[BILI_MODE_ORDER.length];
        for (int i = 0; i < labels.length; i++) {
            int m = BILI_MODE_ORDER[i];
            labels[i] = (m == cur ? "✓ " : "") + BILI_MODE_NAMES[m];
        }
        panelItemsStyled(card, labels, null, new PanelAction() {
            @Override
            public void run(int which) {
                final int mode = BILI_MODE_ORDER[which];
                if (mode == BILI_MODE_ADB) {
                    // v3.6：选 adb 时先不写 prefs——连不上就把模式留在原地，
                    // 否则用户点一下退回，自动模式会一直以为 adb 可用（resolveBiliMode 只看持久标记）
                    showBiliAdbPanel();
                    return;
                }
                setBiliMode(mode);
                if (mode == BILI_MODE_SHIZUKU) {
                    if (!shizukuInstalled()) {
                        toast("没有检测到正在运行的 Shizuku，已按传统方式读取");
                    } else if (!ShizukuShell.granted()) {
                        toast("请在弹出的 Shizuku 授权框中允许");
                        ShizukuShell.requestPermission(REQ_SHIZUKU);
                        panelDismiss(null);
                        return;
                    }
                    showBiliCache();
                } else {
                    showBiliCache();
                }
            }
        });
        card.addView(panelMessage(
                "· Shizuku：无 root 也能用 shell 身份读缓存（需装 Shizuku 并授权）\n"
                        + "· root：su 直接读原始缓存，最稳\n"
                        + "· adb：无线调试连上后同样直读，不用 root\n"
                        + "· 传统：直接选视频/音频文件（3.2 方式），不依赖任何权限\n\n"
                        + "直读模式不复制 m4s：由 shell 端 ffmpeg 直接读 B站 缓存、"
                        + "把成品写到 Download/ffmpeg-gui，只占成品大小的空间。"
                        + "读到的缓存路径会记住，下次进来不必重新扫描。"));
        LinearLayout testRow = panelRow(card);
        Button bTest = panelButton("通道自检", R.drawable.bg_btn_muted, R.attr.cBtnMutedText);
        bTest.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showBiliChannelTest();
            }
        });
        testRow.addView(bTest);
        // v3.9：返回上一级（列表 / 传统方式 / 引导页），不再直接关掉面板回主页
        panelBack(root, null, null);
        panelShow(root);
    }

    /** 封面解码缓存 */
    private final android.util.LruCache<String, android.graphics.Bitmap> biliCoverCache =
            new android.util.LruCache<String, android.graphics.Bitmap>(6 * 1024) {
                @Override
                protected int sizeOf(String key, android.graphics.Bitmap b) {
                    return b == null ? 0 : b.getByteCount() / 1024;
                }
            };
    /** 列表分页：每页 6 个（2 列 × 3 行） */
    private static final int BILI_PAGE_SIZE = 6;
    /** 卡片点击后的短暂动效中，避免连点重复进入 */
    private boolean biliCardBusy = false;

    /* ---------- B站缓存直读：路径缓存 + shell 端 ffmpeg ---------- */

    /** 当前实际生效的访问方式（扫描/读取时确定） */
    private int biliActive = BILI_MODE_TRAD;
    /** 最近一次列表（合成完成后返回列表用） */
    private java.util.List<BiliItem> lastBiliItems = null;
    private int lastBiliPage = 0;
    /** shell 端 ffmpeg：/data/local/tmp 可执行；App 私有目录 shell 读不到，所以先落到 /sdcard 再让 shell 复制 */
    private static final String SHELL_FFMPEG_DIR = "/data/local/tmp/ffg";
    private static final String SHELL_FFMPEG = SHELL_FFMPEG_DIR + "/ffmpeg";

    /** 缓存索引 prefs key：路径 + 列表直接存下来，下次秒开 */
    private static final String PREF_BILI_INDEX = "bili_index";

    /** shell 单引号转义 */
    private static String shq(String s) {
        if (s == null) {
            return "";
        }
        return s.replace("'", "'\\''");
    }

    /** 用当前方式执行一条命令（Shizuku / root / adb）；不可用返回 null */
    private String privExec(String cmd) {
        if (cmd == null || cmd.length() == 0) {
            return null;
        }
        try {
            if (biliActive == BILI_MODE_SHIZUKU) {
                return ShizukuShell.exec(cmd);
            } else if (biliActive == BILI_MODE_ROOT) {
                return execSu(cmd);
            } else if (biliActive == BILI_MODE_ADB) {
                return BiliAdb.get(this).exec(cmd);
            }
        } catch (Throwable t) {
            logError("通道命令异常：" + t);
        }
        return null;
    }

    /**
     * 把内置 ffmpeg 放到 shell 能执行的位置（/data/local/tmp）。
     * 安全（v3.5）：/sdcard 上的中转副本任何应用都能写，所以这里全程用 SHA-256 校验：
     * 1) 中转副本长度或哈希与内置二进制不一致就重写；
     * 2) 复制到 /data/local/tmp 后再在 shell 端算一次哈希，不一致就删掉并拒绝执行。
     */
    /**
     * 把内置 ffmpeg 放到 shell 能执行的位置 /data/local/tmp/ffg/ffmpeg（v3.9 重写）。
     *
     * v3.8 及以前的问题：每次调用都要跑一遍「sha256sum 13MB + 可能完整 cp 13MB」，
     * 最坏路径要串行 4~5 次 privExec。Shizuku 通道每次最多等 40 秒，
     * 合计可达 200 秒——用户看到的就是「B站缓存：正在准备 shell 端 ffmpeg…」卡死不动。
     *
     * 现在改成：
     *  1) 进程内记住「本版本已经落位成功」，同一版本不再重复校验（只 stat 一下目标文件存在）；
     *  2) 落位时只算一次哈希，校验失败才走重试，且重试不再重复 App 侧写 13MB；
     *  3) 给整个流程一个总预算，超时直接失败并给明确提示，不让 UI 无限等待。
     */
    private static final long STAGE_BUDGET_MS = 60000;
    /** 已确认落位的 ffmpeg 版本哈希（进程内记忆，避免每页/每次合成都重新校验 13MB） */
    private volatile String stagedHashOk = null;

    private synchronized boolean stageShellFfmpeg() {
        try {
            String base = ffmpegAssetHash;
            if (base == null) {
                base = sha256Of(ffmpegBin);
            }
            final String wantHash = base;
            if (wantHash == null) {
                logError("准备 shell ffmpeg 失败：无法计算内置二进制哈希");
                return false;
            }
            // ① 本进程已经确认过这个版本落位成功：只 stat 一下，不再算哈希
            if (wantHash.equals(stagedHashOk) && shellFfmpegExists()) {
                return true;
            }
            final long deadline = System.currentTimeMillis() + STAGE_BUDGET_MS;

            // ② root：su 能直接读 App 私有目录，不需要中转
            if (biliActive == BILI_MODE_ROOT && copyFromPrivateViaSu(wantHash)) {
                stagedHashOk = wantHash;
                return true;
            }
            // ③ Shizuku / adb：shell 读不到私有目录，App 先写公共区，再由 shell 通道搬
            if (!writeSharedBin()) {
                return false;
            }
            if (copyFromRelay(wantHash)) {
                stagedHashOk = wantHash;
                return true;
            }
            // ④ 校验没过：清掉重来一次（只重试一次，且不再重写 App 侧副本）
            if (System.currentTimeMillis() > deadline) {
                logError("准备 shell ffmpeg 失败：超时（" + (STAGE_BUDGET_MS / 1000) + "s）");
                return false;
            }
            privExec("rm -f '" + SHELL_FFMPEG + "'");
            if (copyFromRelay(wantHash)) {
                stagedHashOk = wantHash;
                return true;
            }
            privExec("rm -f '" + SHELL_FFMPEG + "'");
            logError("准备 shell ffmpeg 失败：校验不一致，已拒绝执行（通道="
                    + BILI_MODE_NAMES[biliActive] + "）");
            return false;
        } catch (Throwable t) {
            logError("准备 shell ffmpeg 失败：" + t);
            return false;
        }
    }

    /** 目标文件是否存在（不校验内容，成本几乎为零） */
    private boolean shellFfmpegExists() {
        String r = privExec("[ -x '" + SHELL_FFMPEG + "' ] && echo YES || echo NO");
        return r != null && r.contains("YES");
    }

    /** 目标路径上是否已经是一个哈希正确的 ffmpeg */
    private boolean verifyStagedShell(String wantHash) {
        String r = privExec("sha256sum '" + SHELL_FFMPEG + "' 2>/dev/null | cut -d' ' -f1");
        return r != null && r.toLowerCase(java.util.Locale.US).contains(wantHash);
    }

    /** root 通道：su 直接读 App 私有目录落位 */
    private boolean copyFromPrivateViaSu(String wantHash) {
        return stageFrom(shq(ffmpegBin.getAbsolutePath()), wantHash);
    }

    /** Shizuku / adb 通道：从公共中转区 cp 到 /data/local/tmp */
    private boolean copyFromRelay(String wantHash) {
        return stageFrom(shq(sharedBinPath()), wantHash);
    }

    /**
     * 把 src 落位到 /data/local/tmp/ffg/ffmpeg 并校验。
     * v3.9：先比对目标文件的哈希，**已经一致就不拷贝**——cp 13MB 是这里最大的开销，
     * 而绝大多数调用场景下目标早已就位。
     */
    private boolean stageFrom(String srcQuoted, String wantHash) {
        String r = privExec("mkdir -p '" + SHELL_FFMPEG_DIR + "'"
                + "; if [ -x '" + SHELL_FFMPEG + "' ]; then"
                + " h=$(sha256sum '" + SHELL_FFMPEG + "' 2>/dev/null | cut -d' ' -f1);"
                + " [ \"$h\" = '" + wantHash + "' ] && { echo SAME; exit 0; };"
                + " fi"
                + "; cp '" + srcQuoted + "' '" + SHELL_FFMPEG + "' && chmod 755 '" + SHELL_FFMPEG
                + "' && sha256sum '" + SHELL_FFMPEG + "' 2>/dev/null | cut -d' ' -f1");
        if (r == null) {
            return false;
        }
        String low = r.toLowerCase(java.util.Locale.US);
        return low.contains("same") || low.contains(wantHash);
    }

    /**
     * App 侧把内置 ffmpeg 写进**公共中转区** `Download/ffmpeg-gui/.bin/ffmpeg`（v3.7）。
     * 为什么不让 App 直接写 /data/local/tmp：那里是 root 拥有的目录，App 和 Shizuku 的 shell
     * 身份（uid 2000）都没有写权限——v3.6 之前正是这样，Shizuku 通道永远「准备 ffmpeg 失败」。
     * 公共区 App 能写、shell 能读，再由 shell 通道 cp 到 /data/local/tmp 即可。
     */
    private boolean writeSharedBin() {
        File dst = new File(sharedBinPath());
        File dir = dst.getParentFile();
        // v3.9：中转副本已存在且大小一致就不重写（写 13MB 在慢存储上要好几秒）
        if (dst.isFile() && ffmpegBin != null && dst.length() == ffmpegBin.length()) {
            return true;
        }
        if (dir == null) {
            return false;
        }
        if (!dir.isDirectory() && !dir.mkdirs()) {
            logError("准备 shell ffmpeg 失败：无法创建中转目录 " + dir.getAbsolutePath());
            return false;
        }
        File tmp = new File(dst.getAbsolutePath() + ".part");
        tmp.delete();
        java.io.FileInputStream in = null;
        java.io.FileOutputStream out = null;
        try {
            in = new java.io.FileInputStream(ffmpegBin);
            out = new java.io.FileOutputStream(tmp);
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            out.getFD().sync();
        } catch (Throwable t) {
            logError("准备 shell ffmpeg 失败：写中转副本出错 " + t);
            return false;
        } finally {
            try {
                if (out != null) {
                    out.close();
                }
            } catch (Exception ignored) {
            }
            try {
                if (in != null) {
                    in.close();
                }
            } catch (Exception ignored) {
            }
        }
        if (tmp.length() != ffmpegBin.length()) {
            tmp.delete();
            logError("准备 shell ffmpeg 失败：中转副本写入不完整");
            return false;
        }
        return tmp.renameTo(dst);
    }

    /** 内置 ffmpeg 资产哈希（启动时算一次），作为暂存/解压的校验基准 */
    private volatile String ffmpegAssetHash = null;

    /* ---------- 内置 ffmpeg（v3.6 起以 gzip 压缩形式打包） ---------- */
    /** assets 里的压缩包名；构建脚本会生成它并替换掉原始二进制 */
    private static final String FFMPEG_ASSET = "ffmpeg.gz";
    /** 解压后二进制的 SHA-256：由构建脚本写入，作为解压结果的唯一可信基准 */
    private static final String FFMPEG_SHA256 =
            "05f6a6117c6a21d82a7cecc967b2756b73bc8121d7cf47540960bf040e116ac9";
    /** 解压后二进制的字节数（0 表示不校验长度） */
    private static final long FFMPEG_SIZE = 13309280L;

    /** 计算 assets 中某个文件的 SHA-256；失败返回 null */
    private String sha256OfAsset(String name) {
        java.io.InputStream in = null;
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            in = getAssets().open(name);
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) {
                md.update(buf, 0, n);
            }
            return hex(md.digest());
        } catch (Throwable t) {
            return null;
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (Exception ignored) {
                }
            }
        }
    }

    /** 计算文件 SHA-256（小写十六进制）；失败返回 null */
    private static String sha256Of(File f) {
        java.io.FileInputStream in = null;
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            in = new java.io.FileInputStream(f);
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) {
                md.update(buf, 0, n);
            }
            return hex(md.digest());
        } catch (Throwable t) {
            return null;
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (Exception ignored) {
                }
            }
        }
    }

    /** 计算字节数组 SHA-256；失败返回 null */
    private static String sha256Of(byte[] data) {
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            md.update(data);
            return hex(md.digest());
        } catch (Throwable t) {
            return null;
        }
    }

    private static String hex(byte[] d) {
        StringBuilder sb = new StringBuilder(d.length * 2);
        for (byte b : d) {
            sb.append(Character.forDigit((b >> 4) & 0xF, 16)).append(Character.forDigit(b & 0xF, 16));
        }
        return sb.toString();
    }

    /**
     * 单个空间的扫描脚本：输出
     * ==E|<条目目录> / 一行 entry.json / Q|<清晰度目录>|视频字节|音频字节 / C|<封面> / ==Z
     */
    /**
     * 扫描脚本（v3.5 优化版）。
     * 旧版对每个清晰度目录都要 fork 一次 `wc -c`（视频+音频各一次），残损检测又加了一遍目录遍历，
     * 扫描一个空间要几十上百次 fork，实测明显拖慢。现在改成：
     *  · 视频/音频大小用一次 `stat -c '%s|%n'` 批量拿到（一次 fork 拿一个条目的全部清晰度）
     *  · 判空（hasmedia）也只用一次 stat，不再逐目录 [ -f ] 循环
     * 输出格式：V|视频路径|字节  A|音频路径|字节  C|封面路径  ==E/==N/==Z 分隔条目。
     */
    private String biliScanScript(String root) {
        StringBuilder s = new StringBuilder();
        s.append("R='").append(shq(root)).append("'; ");
        s.append("if [ ! -d \"$R\" ]; then echo NODIR; exit 0; fi; echo \"ROOT|$R\"; ");
        s.append("emit(){ d=\"$1\"; if [ -f \"$d/entry.json\" ]; then echo \"==E|$d\"; head -c 8000 \"$d/entry.json\"; echo; else echo \"==N|$d\"; fi; ");
        s.append("stat -c '%s|%n' \"$d\"/*/video.m4s \"$d\"/video.m4s 2>/dev/null | while IFS='|' read -r sz p; do echo \"V|$p|$sz\"; done; ");
        s.append("stat -c '%s|%n' \"$d\"/*/audio.m4s \"$d\"/audio.m4s 2>/dev/null | while IFS='|' read -r sz p; do echo \"A|$p|$sz\"; done; ");
        // 封面：同目录 / 上级 / 上上级，任意图片扩展名（cover.jpg 实际可能是 PNG）
        s.append("for cp in \"$d\"/cover.* \"$d\"/../cover.* \"$d\"/../../cover.*; do [ -f \"$cp\" ] && { echo \"C|$cp\"; break; }; done; echo \"==Z\"; }; ");
        // 判空用 shell 内建 glob + [ -f ]（零 fork）；不能用 stat 的退出码——只要有参数路径不存在，
        // stat 就会返回非零，「视频只在子目录里」的残损项会被漏掉
        s.append("hasmedia(){ set -- \"$1\"/*/video.m4s \"$1\"/video.m4s; for f in \"$@\"; do [ -f \"$f\" ] && return 0; done; return 1; }; ");
        s.append("n=0; for a in \"$R\"/*; do [ -d \"$a\" ] || continue; ");
        s.append("if [ -f \"$a/entry.json\" ] || hasmedia \"$a\"; then n=$((n+1)); emit \"$a\"; else ");
        s.append("for b in \"$a\"/*; do [ -d \"$b\" ] || continue; ");
        s.append("if [ -f \"$b/entry.json\" ] || hasmedia \"$b\"; then n=$((n+1)); emit \"$b\"; fi; done; fi; ");
        s.append("[ $n -ge 120 ] && break; done; echo \"==DONE\"");
        return s.toString();
    }

    /** 解析扫描结果到条目列表 */
    private void parseBiliScan(String space, String out, java.util.List<BiliItem> into) {
        if (out == null) {
            return;
        }
        String dir = null;
        StringBuilder json = null;
        boolean noEntry = false;
        String cover = "";
        java.util.Map<String, Long> vids = new java.util.HashMap<String, Long>();
        java.util.Map<String, Long> auds = new java.util.HashMap<String, Long>();
        for (String raw : out.split("\n")) {
            String line = raw.trim();
            if (line.length() == 0) {
                continue;
            }
            if (line.startsWith("==E|")) {
                dir = line.substring(4);
                json = new StringBuilder();
                noEntry = false;
                cover = "";
                vids.clear();
                auds.clear();
            } else if (line.startsWith("==N|")) {
                // 残损项：有源文件但没有 entry.json
                dir = line.substring(4);
                json = null;
                noEntry = true;
                cover = "";
                vids.clear();
                auds.clear();
            } else if (line.startsWith("V|")) {
                String[] p = line.split("\\|");
                if (p.length >= 3) {
                    try {
                        vids.put(p[1], Long.parseLong(p[2].trim()));
                    } catch (Exception ignored) {
                    }
                }
            } else if (line.startsWith("A|")) {
                String[] p = line.split("\\|");
                if (p.length >= 3) {
                    try {
                        auds.put(p[1], Long.parseLong(p[2].trim()));
                    } catch (Exception ignored) {
                    }
                }
            } else if (line.startsWith("C|")) {
                cover = line.substring(2);
            } else if (line.startsWith("==Z")) {
                // 从所有清晰度里挑视频最大的那一档，音频取同目录
                String bestQ = null;
                long bestV = -1;
                long bestA = 0;
                for (java.util.Map.Entry<String, Long> e : vids.entrySet()) {
                    String vp = e.getKey();
                    long sz = e.getValue() == null ? 0 : e.getValue();
                    if (!vp.endsWith("/video.m4s")) {
                        continue;
                    }
                    String qd = vp.substring(0, vp.length() - "/video.m4s".length());
                    if (sz > bestV) {
                        bestV = sz;
                        bestQ = qd;
                        Long a = auds.get(qd + "/audio.m4s");
                        bestA = a == null ? 0 : a;
                    }
                }
                BiliItem it = buildDirectItem(space, dir, json == null ? "" : json.toString(),
                        bestQ, bestV, bestA, cover, noEntry);
                if (it != null) {
                    into.add(it);
                }
                dir = null;
                json = null;
                noEntry = false;
                vids.clear();
                auds.clear();
            } else if (json != null) {
                json.append(line);
            }
        }
    }

    private BiliItem buildDirectItem(String space, String dir, String json, String bestQ,
                                     long videoBytes, long audioBytes, String cover, boolean noEntry) {
        if (dir == null) {
            return null;
        }
        BiliItem it = new BiliItem();
        it.direct = true;
        it.dirPath = dir;
        it.space = "999".equals(space) ? 999 : 0;
        it.hasEntry = !noEntry;
        it.hasVideo = bestQ != null && videoBytes > 0;
        it.hasAudio = bestQ != null && audioBytes > 0;
        it.hasCover = cover.length() > 0;
        if (it.hasVideo) {
            it.remoteDir = bestQ;
            it.videoPath = bestQ + "/video.m4s";
            it.audioPath = it.hasAudio ? bestQ + "/audio.m4s" : null;
            it.totalSize = videoBytes + Math.max(0, audioBytes);
        }
        if (noEntry) {
            // 残损项：没有 entry.json，用目录名当标题，封面从目录里取
            it.title = lastSegment(dir);
            it.subTitle = "";
        } else {
            String title = jsonStr(json, "title");
            String season = jsonStr(json, "season_title");
            String part = jsonStr(json, "part");
            it.title = title.length() > 0 ? title : (part.length() > 0 ? part : lastSegment(dir));
            it.subTitle = season.length() > 0 && !season.equals(it.title) ? season
                    : (part.length() > 0 && !part.equals(it.title) ? part : "");
        }
        if (it.title.length() == 0) {
            it.title = "未知标题";
        }
        it.quality = bestQ == null || bestQ.equals(dir) ? "" : lastSegment(bestQ);
        it.qualityDesc = noEntry ? "" : jsonStr(json, "quality_pithy_description");
        long ms = noEntry ? 0 : jsonLong(json, "total_time_milli");
        if (ms <= 0 && !noEntry) {
            ms = jsonLong(json, "total_time") * 1000L;
        }
        it.durationMs = ms;
        it.coverRemote = cover.length() > 0 ? cover : dir + "/cover.jpg";
        return it;
    }

    private static String lastSegment(String path) {
        if (path == null) {
            return "";
        }
        int i = path.lastIndexOf('/');
        return i >= 0 ? path.substring(i + 1) : path;
    }

    private String jsonStr(String json, String key) {
        if (json == null || json.length() == 0) {
            return "";
        }
        try {
            java.util.regex.Matcher m = java.util.regex.Pattern
                    .compile("\"" + key + "\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"").matcher(json);
            if (m.find()) {
                return jsonUnescape(m.group(1));
            }
        } catch (Throwable ignored) {
        }
        return "";
    }

    private long jsonLong(String json, String key) {
        if (json == null || json.length() == 0) {
            return 0;
        }
        try {
            java.util.regex.Matcher m = java.util.regex.Pattern
                    .compile("\"" + key + "\"\\s*:\\s*(-?\\d+)").matcher(json);
            if (m.find()) {
                return Long.parseLong(m.group(1));
            }
        } catch (Throwable ignored) {
        }
        return 0;
    }

    private static String jsonUnescape(String s) {
        if (s.indexOf('\\') < 0) {
            return s;
        }
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                char n = s.charAt(++i);
                if (n == 'n') {
                    b.append('\n');
                } else if (n == 'r') {
                    b.append('\r');
                } else if (n == 't') {
                    b.append('\t');
                } else if (n == 'u' && i + 4 < s.length()) {
                    try {
                        b.append((char) Integer.parseInt(s.substring(i + 1, i + 5), 16));
                        i += 4;
                    } catch (Exception e) {
                        b.append(n);
                    }
                } else {
                    b.append(n);
                }
            } else {
                b.append(c);
            }
        }
        return b.toString();
    }

    /** 通过特权通道扫描两个空间；通道不可用返回 null，扫到但没条目返回空列表 */
    private java.util.List<BiliItem> scanBiliChannel(int mode) {
        biliActive = mode;
        java.util.List<BiliItem> items = new java.util.ArrayList<BiliItem>();
        boolean rootFound = false;
        StringBuilder roots = new StringBuilder();
        for (String[] src : BILI_SRC_ALL) {
            String out = privExec(biliScanScript(src[1]));
            if (out == null) {
                return null;
            }
            if (!out.contains("NODIR")) {
                rootFound = true;
                if (roots.length() > 0) {
                    roots.append("  ");
                }
                roots.append(src[0]).append(':').append(src[1]);
            }
            parseBiliScan(src[0], out, items);
            if (!out.contains("==DONE")) {
                logWarn("扫描 " + src[1] + " 输出不完整（可能条目多被截断）");
            }
        }
        if (prefs != null && roots.length() > 0) {
            prefs.edit().putString("bili_paths", roots.toString()).apply();
        }
        if (!rootFound) {
            return new java.util.ArrayList<BiliItem>();
        }
        java.util.Collections.sort(items, new java.util.Comparator<BiliItem>() {
            @Override
            public int compare(BiliItem a, BiliItem b) {
                if (a.space != b.space) {
                    return a.space - b.space;
                }
                return a.title.compareTo(b.title);
            }
        });
        return items;
    }

    /** 缓存索引存取（路径缓存：下次进来先用这个，再后台刷新） */
    private void saveBiliIndex(java.util.List<BiliItem> items) {
        if (prefs == null) {
            return;
        }
        try {
            org.json.JSONArray arr = new org.json.JSONArray();
            for (BiliItem it : items) {
                org.json.JSONObject o = new org.json.JSONObject();
                o.put("t", it.title);
                o.put("s", it.subTitle);
                o.put("d", it.dirPath);
                o.put("v", it.videoPath == null ? "" : it.videoPath);
                o.put("a", it.audioPath == null ? "" : it.audioPath);
                o.put("q", it.quality);
                o.put("qd", it.qualityDesc);
                o.put("sz", it.totalSize);
                o.put("ms", it.durationMs);
                o.put("sp", it.space);
                o.put("cr", it.coverRemote == null ? "" : it.coverRemote);
                o.put("cp", it.coverPath == null ? "" : it.coverPath);
                o.put("di", it.direct);
                o.put("he", it.hasEntry);
                o.put("hv", it.hasVideo);
                o.put("ha", it.hasAudio);
                o.put("hc", it.hasCover);
                arr.put(o);
            }
            prefs.edit().putString(PREF_BILI_INDEX, arr.toString()).apply();
        } catch (Throwable t) {
            logDebug("保存缓存索引失败：" + t);
        }
    }

    private java.util.List<BiliItem> loadBiliIndex() {
        java.util.List<BiliItem> out = new java.util.ArrayList<BiliItem>();
        if (prefs == null) {
            return out;
        }
        try {
            String str = prefs.getString(PREF_BILI_INDEX, "");
            if (str == null || str.length() == 0) {
                return out;
            }
            org.json.JSONArray arr = new org.json.JSONArray(str);
            for (int i = 0; i < arr.length(); i++) {
                org.json.JSONObject o = arr.getJSONObject(i);
                BiliItem it = new BiliItem();
                it.title = o.optString("t", "");
                it.subTitle = o.optString("s", "");
                it.dirPath = o.optString("d", "");
                String v = o.optString("v", "");
                String a = o.optString("a", "");
                it.videoPath = v.length() > 0 ? v : null;
                it.audioPath = a.length() > 0 ? a : null;
                it.hasEntry = o.optBoolean("he", true);
                it.hasVideo = o.optBoolean("hv", v.length() > 0);
                it.hasAudio = o.optBoolean("ha", a.length() > 0);
                it.hasCover = o.optBoolean("hc", true);
                it.quality = o.optString("q", "");
                it.qualityDesc = o.optString("qd", "");
                it.totalSize = o.optLong("sz", 0);
                it.durationMs = o.optLong("ms", 0);
                it.space = o.optInt("sp", 0);
                it.coverRemote = o.optString("cr", "");
                String cp = o.optString("cp", "");
                it.coverPath = cp.length() > 0 ? cp : null;
                it.direct = o.optBoolean("di", false);
                out.add(it);
            }
        } catch (Throwable t) {
            logDebug("读取缓存索引失败：" + t);
        }
        return out;
    }

    /** 封面落盘的最大宽度：列表卡片只有 74dp 高、预览页约一整屏宽，1080 足够且省 80% 空间 */
    private static final int COVER_MAX_WIDTH = 1080;
    /** 封面 JPEG 质量（约 q6）：实测 570KB 原图 → 40KB 量级 */
    private static final int COVER_QUALITY = 80;
    /** 旧版原图缓存目录（v3.5 起改用压缩目录，旧目录首次进入列表时清掉） */
    private static final String COVER_DIR_OLD = "bili-cover";
    private static final String COVER_DIR = "bili-cover-v2";

    private File coverCacheFile(String remote) {
        File dir = new File(getCacheDir(), COVER_DIR);
        String h = Integer.toHexString(remote.hashCode()) + "_" + remote.length();
        return new File(dir, h + ".jpg");
    }

    /** 把原图压成「最大宽 1080 + JPEG q80」再落盘；失败返回 false（调用方回退写原图） */
    private boolean saveCoverCompressed(byte[] jpeg, File cache) {
        android.graphics.Bitmap bmp = null;
        android.graphics.Bitmap scaled = null;
        try {
            android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            android.graphics.BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length, o);
            if (o.outWidth <= 0 || o.outHeight <= 0) {
                return false;
            }
            int sample = 1;
            while (o.outWidth / (sample * 2) >= COVER_MAX_WIDTH) {
                sample *= 2;
            }
            android.graphics.BitmapFactory.Options o2 = new android.graphics.BitmapFactory.Options();
            o2.inSampleSize = sample;
            bmp = android.graphics.BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length, o2);
            if (bmp == null) {
                return false;
            }
            scaled = bmp;
            if (bmp.getWidth() > COVER_MAX_WIDTH) {
                int h = Math.max(1, Math.round(bmp.getHeight() * (COVER_MAX_WIDTH / (float) bmp.getWidth())));
                scaled = android.graphics.Bitmap.createScaledBitmap(bmp, COVER_MAX_WIDTH, h, true);
            }
            File tmp = new File(cache.getAbsolutePath() + ".part");
            java.io.FileOutputStream fos = new java.io.FileOutputStream(tmp);
            boolean ok;
            try {
                ok = scaled.compress(android.graphics.Bitmap.CompressFormat.JPEG, COVER_QUALITY, fos);
            } finally {
                fos.close();
            }
            if (!ok || tmp.length() <= 0) {
                tmp.delete();
                return false;
            }
            cache.delete();
            if (!tmp.renameTo(cache)) {
                tmp.delete();
                return false;
            }
            return true;
        } catch (Throwable t) {
            logDebug("封面压缩失败，回退原图：" + t);
            return false;
        } finally {
            if (scaled != null && scaled != bmp) {
                scaled.recycle();
            }
            if (bmp != null && bmp != scaled) {
                bmp.recycle();
            }
        }
    }

    /** 一次性清理旧版原图封面缓存（v3.4 及更早留下的 bili-cover/） */
    private void migrateCoverCacheOnce() {
        if (coverMigrated) {
            return;
        }
        coverMigrated = true;
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    File old = new File(getCacheDir(), COVER_DIR_OLD);
                    if (old.isDirectory()) {
                        int n = deleteTree(old);
                        logDebug("封面缓存迁移：已清理旧版原图缓存 " + n + " 项（自动重新按压缩尺寸缓存）");
                    }
                } catch (Throwable ignored) {
                }
            }
        }).start();
    }

    private static volatile boolean coverMigrated = false;

    /** 封面加载：本地文件直接用；直读条目走特权通道取 base64 再解码缓存 */
    private void loadBiliCoverAny(final ImageView iv, final BiliItem it) {
        if (it.coverPath != null && new File(it.coverPath).isFile()) {
            loadBiliCover(iv, it.coverPath);
            return;
        }
        final String remote = it.coverRemote != null && it.coverRemote.length() > 0
                ? it.coverRemote : (it.dirPath.length() > 0 ? it.dirPath + "/cover.jpg" : "");
        if (remote.length() == 0 || it.space >= 0 && biliActive == BILI_MODE_TRAD) {
            showCoverPlaceholder(iv);   // v3.6：拿不到封面时给明确占位，别留一片白
            return;
        }
        final File cache = coverCacheFile(remote);
        if (cache.isFile() && cache.length() > 0) {
            it.coverPath = cache.getAbsolutePath();
            loadBiliCover(iv, it.coverPath);
            return;
        }
        iv.setTag("R:" + remote);
        new Thread(new Runnable() {
            @Override
            public void run() {
                byte[] bytes = fetchCoverBytes(remote);
                if (bytes == null || bytes.length == 0) {
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            showCoverPlaceholder(iv);
                        }
                    });
                    return;
                }
                try {
                    File dir = cache.getParentFile();
                    if (dir != null && !dir.isDirectory() && !dir.mkdirs()) {
                        return;
                    }
                    // v3.5：先压成「宽 ≤1080 + JPEG q80」再存，实测单张从 100~570KB 降到 30~55KB
                    if (!saveCoverCompressed(bytes, cache)) {
                        java.io.FileOutputStream o = new java.io.FileOutputStream(cache);
                        o.write(bytes);
                        o.close();
                    }
                } catch (Throwable ignored) {
                    return;
                }
                it.coverPath = cache.getAbsolutePath();
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (("R:" + remote).equals(iv.getTag()) && iv.isAttachedToWindow()) {
                            loadBiliCover(iv, cache.getAbsolutePath());
                        }
                    }
                });
            }
        }).start();
    }

    /**
     * 封面取不到时的占位（v3.7：只做底色，不再叠「无图片」文字）。
     * v3.9 起文字提示统一用 MISSING_COVER_OR_INFO，不再猜是封面缺还是信息缺；
     * 调用方可自行决定要不要叠这行字（预览页的封面层会被播放器覆盖，就不叠）。
     */
    private void showCoverPlaceholder(final ImageView iv) {
        if (iv == null) {
            return;
        }
        iv.post(new Runnable() {
            @Override
            public void run() {
                if (!iv.isAttachedToWindow()) {
                    return;
                }
                Object tag = iv.getTag();
                if (tag != null && String.valueOf(tag).startsWith("P:")) {
                    return;   // 已经放过占位
                }
                iv.setTag("P:" + System.currentTimeMillis());
                iv.setImageDrawable(null);
                iv.setBackgroundResource(R.drawable.bg_cover_round);
            }
        });
    }

    /**
     * 通过特权通道把 cover.jpg 读成字节。
     * 输出用 `tr -d '\n'` 压成一行（避免被服务端按行数截断），且不再依赖任何尾部标记；
     * 当前通道失败而本机有 root 时，自动用 root 再读一次（Shizuku SELinux 限制的兜底）。
     */
    private byte[] fetchCoverBytes(String remote) {
        final int used = biliActive;
        String b64 = privExec("base64 '" + shq(remote) + "' 2>/dev/null | tr -d '\\n'");
        byte[] bytes = decodeCoverB64(b64);
        if (bytes == null && used != BILI_MODE_ROOT && hasRoot()) {
            byte[] again = decodeCoverB64(
                    execSu("base64 '" + shq(remote) + "' 2>/dev/null | tr -d '\\n'"));
            if (again != null) {
                logDebug("封面：" + BILI_MODE_NAMES[used] + " 通道读取失败，已回落 root 读取成功");
                return again;
            }
        }
        if (bytes == null) {
            logDebug("封面读取失败（" + BILI_MODE_NAMES[used] + "）：" + remote
                    + " b64=" + (b64 == null ? "null" : String.valueOf(b64.trim().length())));
        }
        return bytes;
    }

    /** base64 文本 → JPEG 字节；兼容旧版 Shizuku 服务尾部残留的 __RC__= 标记 */
    private byte[] decodeCoverB64(String b64) {
        if (b64 == null) {
            return null;
        }
        String s = b64.trim();
        int cut = s.indexOf("__RC__=");
        if (cut >= 0) {
            s = s.substring(0, cut).trim();
        }
        if (s.length() == 0) {
            return null;
        }
        try {
            byte[] bytes = android.util.Base64.decode(s, android.util.Base64.DEFAULT);
            if (bytes == null || bytes.length < 4) {
                return null;
            }
            // 必须是图片（JPEG/PNG/WebP/GIF/BMP），防止通道返回错误文本被当成图片缓存；
            // v3.5：B站 部分番剧的 cover.jpg 实际是 PNG（魔数 89 50 4E 47），只认 JPEG 会整条空白
            if (!looksLikeImage(bytes)) {
                return null;
            }
            return bytes;
        } catch (Throwable t) {
            return null;
        }
    }

    /** 图片魔数识别：JPEG / PNG / WebP / GIF / BMP（BitmapFactory 都能解） */
    private static boolean looksLikeImage(byte[] b) {
        if (b == null || b.length < 12) {
            return false;
        }
        int b0 = b[0] & 0xFF, b1 = b[1] & 0xFF;
        if (b0 == 0xFF && b1 == 0xD8) {
            return true;   // JPEG
        }
        if (b0 == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G') {
            return true;   // PNG
        }
        if (b0 == 'G' && b[1] == 'I' && b[2] == 'F') {
            return true;   // GIF
        }
        if (b0 == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F'
                && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P') {
            return true;   // WebP
        }
        if (b0 == 'B' && b1 == 'M') {
            return true;   // BMP
        }
        return false;
    }

    /** 「通道自检」里显示封面读取结果：找到的路径 + base64 长度 + 解码出的字节 */
    private String describeCoverProbe(String out) {
        if (out == null) {
            return "通道不可用";
        }
        String s = out;
        String path = "";
        int fi = s.indexOf("F=");
        if (fi >= 0) {
            int e = s.indexOf('\n', fi);
            path = e < 0 ? s.substring(fi + 2) : s.substring(fi + 2, e).trim();
            s = e < 0 ? "" : s.substring(e + 1);
        }
        byte[] jpg = decodeCoverB64(s);
        if (path.length() == 0) {
            return "没找到 cover.jpg";
        }
        if (jpg == null) {
            return path + "\n  解码失败（b64=" + s.trim().length() + "）";
        }
        return path + "\n  b64=" + s.trim().length() + " → " + jpg.length + " 字节 JPEG=是";
    }

    /** 损坏项：把还存在的 video.m4s / audio.m4s 提取到输出目录（extract 后名带 _video/_audio） */
    private void doBiliExtractRemaining(final BiliItem it) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                final StringBuilder okPaths = new StringBuilder();
                final StringBuilder err = new StringBuilder();
                try {
                    new File(OUT_DIR).mkdirs();
                    String base = safeFileName(it.title) + "_" + ts();
                    if (it.hasVideo && it.videoPath != null) {
                        String dst = OUT_DIR + "/" + base + "_video.m4s";
                        if (copyForExtract(it.videoPath, dst)) {
                            okPaths.append(dst).append('\n');
                        } else {
                            err.append("视频复制失败\n");
                        }
                    }
                    if (it.hasAudio && it.audioPath != null) {
                        String dst = OUT_DIR + "/" + base + "_audio.m4s";
                        if (copyForExtract(it.audioPath, dst)) {
                            okPaths.append(dst).append('\n');
                        } else {
                            err.append("音频复制失败\n");
                        }
                    }
                } catch (Throwable t) {
                    err.append(t).append('\n');
                }
                final String out = okPaths.toString().trim();
                final String e = err.toString().trim();
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (out.length() > 0) {
                            appendLog("[信息] 提取剩余文件：" + out.replace('\n', '；'));
                        }
                        if (e.length() > 0) {
                            appendLog("[错误] 提取失败：" + e);
                        }
                        showResultPanel(out.length() > 0 ? "已提取剩余文件" : "提取失败",
                                it.title,
                                (out.length() > 0 ? out.replace("\n", "\n") : "")
                                        + (e.length() > 0 ? "\n" + e : ""),
                                new String[]{"知道了"}, null, null);
                    }
                });
            }
        }).start();
    }

    /** 复制单个文件：直读条目走特权通道，传统条目直接 Java 复制 */
    private boolean copyForExtract(String src, String dst) {
        try {
            if (src.startsWith("/storage/") || src.startsWith("/sdcard/")) {
                // 原始缓存路径：走特权通道（root/shizuku/adb）
                String r = privExec("cp '" + shq(src) + "' '" + shq(dst) + "' && echo OK");
                if (r != null && r.contains("OK")) {
                    return true;
                }
                // 通道不可用（传统模式）时回退 Java 复制（仅当 App 可读）
            }
            java.io.FileInputStream in = new java.io.FileInputStream(src);
            java.io.FileOutputStream out = new java.io.FileOutputStream(dst);
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            out.close();
            in.close();
            return new File(dst).length() > 0;
        } catch (Throwable t) {
            logDebug("复制失败 " + src + " → " + dst + "：" + t);
            return false;
        }
    }

    /**
     * 残损项（缺 entry.json）的预览播放器：
     * shell 端 ffmpeg 从 video.m4s 转出 60 秒 480p 片段（约 5-10MB），再交给 VideoView 播放，
     * 配一个可拖动的 SeekBar。片段放在 Download/ffmpeg-gui/.preview/，退出页面即删。
     */
    /**
     * 残损项（缺 entry.json）的预览播放器（v3.5 帧播放版）：
     * 弹窗窗口是半透明的，SurfaceView/Surface 画面层会被窗口盖住（表现为「有进度条无画面」），
     * 而本项目构建用的 android.jar 也裁掉了 TextureView/SurfaceView，所以改用最稳的方案：
     * shell 端 ffmpeg 从 video.m4s 按 2fps 抽 60 秒小图（约 120 张），App 内逐帧显示在 cover 框里，
     * 进度条按帧索引拖动。无音频（B站缓存预览本来就是画面预览），退出即删。
     */
    private void buildBiliPreviewPlayer(LinearLayout card, final android.widget.FrameLayout coverBox,
                                        final ImageView coverIv, final BiliItem it) {
        final TextView status = panelMessage("正在生成 60 秒预览帧…（首次约 2~5 秒）");
        card.addView(status);

        final android.widget.SeekBar sb = new android.widget.SeekBar(this);
        card.addView(sb);
        sb.setVisibility(android.view.View.GONE);

        final java.util.List<File> frames = new java.util.ArrayList<File>();
        final int[] idx = {0};
        final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
        final Runnable[] tick = new Runnable[1];

        final Runnable showFrame = new Runnable() {
            @Override
            public void run() {
                if (idx[0] < 0 || idx[0] >= frames.size() || !coverIv.isAttachedToWindow()) {
                    return;
                }
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        final android.graphics.Bitmap bmp = decodePreviewFrame(frames.get(idx[0]));
                        ui.post(new Runnable() {
                            @Override
                            public void run() {
                                if (bmp != null && coverIv.isAttachedToWindow()) {
                                    coverIv.setImageBitmap(bmp);
                                }
                            }
                        });
                    }
                }).start();
            }
        };

        tick[0] = new Runnable() {
            @Override
            public void run() {
                if (frames.isEmpty() || !coverIv.isAttachedToWindow()) {
                    return;
                }
                if (idx[0] < frames.size() - 1) {
                    idx[0]++;
                    sb.setProgress(idx[0]);
                    showFrame.run();
                    h.postDelayed(this, 500);   // 2fps
                } else {
                    status.setText("预览播放结束（只生成 60 秒片段）");
                }
            }
        };

        sb.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(android.widget.SeekBar b, int progress, boolean fromUser) {
                if (fromUser) {
                    idx[0] = Math.max(0, Math.min(progress, frames.size() - 1));
                    showFrame.run();
                }
            }

            @Override
            public void onStartTrackingTouch(android.widget.SeekBar b) {
                h.removeCallbacks(tick[0]);
            }

            @Override
            public void onStopTrackingTouch(android.widget.SeekBar b) {
                h.postDelayed(tick[0], 300);
            }
        });

        final int myPrevSeq = ++previewSeq;
        new Thread(new Runnable() {
            @Override
            public void run() {
                // v3.6：帧目录只能落在「shell 与 App 都能读写」的位置。
                // 私有缓存 getCacheDir() 是 700 且 SELinux 禁止 shell/app 互写，
                // 之前优先写私有目录 → ffmpeg 静默写 0 帧 → 面板永远停在「正在生成」。
                if (myPrevSeq != previewSeq) {
                    return;   // 面板已关闭
                }
                File dir = new File(new File(OUT_DIR), PREVIEW_DIR + "/f_" + System.currentTimeMillis());
                if (!dir.isDirectory() && !dir.mkdirs()) {
                    uiPostStatus(status, "预览生成失败：无法在输出目录下创建预览临时目录");
                    return;
                }
                final File fdir = dir;
                previewFrameDir = fdir;
                if (!stageShellFfmpeg()) {
                    stopBiliPreview();
                    // 说清楚是哪个通道、卡在哪一步，而不是笼统的「shell 端 ffmpeg 不可用」
                    uiPostStatus(status, "预览生成失败：" + stageFailReason());
                    return;
                }
                final int appUid = android.os.Process.myUid();
                // v3.7 提速要点（原来一上来就 -t 60 + fps=2，等于把前 60 秒逐帧解一遍，
                // 1.2GB 的 1080P60 AV1 要几十秒才出第一帧）：
                //  ① -skip_frame nokey：只解关键帧。B站缓存的 GOP 通常 1~4 秒，
                //     关键帧之间直接跳过，解码量从「1800 帧」降到「十几个关键帧」；
                //  ② 有关键帧就够用了——预览是给用户看画面的，不需要严格 2fps 时间轴；
                //  ③ -probesize/-analyzeduration 压小，省掉开头的深度探测。
                // v3.9：只解关键帧虽然快，但 GOP 大的源 60 秒可能只出 2~6 帧，拖起来像幻灯片。
                // 所以分两段：先抽前 60 秒；帧数不足 PREVIEW_MIN_FRAMES 时，
                // 再追加抽取整段时间轴上的关键帧（最多 PREVIEW_SECONDS_LONG 秒），保证够拖。
                final String cmd = "'" + SHELL_FFMPEG + "' -y -hide_banner -nostdin -loglevel error"
                        + " -skip_frame nokey -probesize 2M -analyzeduration 1M"
                        + " -i '" + shq(it.videoPath) + "' -t " + PREVIEW_SECONDS
                        + " -fps_mode vfr -vf scale=480:-2 -q:v 4"
                        + " '" + shq(fdir.getAbsolutePath() + "/f_%04d.jpg") + "'"
                        + " 2>&1; echo PREVIEW_RC=$?"
                        + "; n=$(ls '" + shq(fdir.getAbsolutePath()) + "'/*.jpg 2>/dev/null | wc -l);"
                        + " if [ \"$n\" -gt 0 ] && [ \"$n\" -lt " + PREVIEW_MIN_FRAMES + " ]; then"
                        + " rm -f '" + shq(fdir.getAbsolutePath()) + "'/*.jpg;"
                        + " '" + SHELL_FFMPEG + "' -y -hide_banner -nostdin -loglevel error"
                        + " -skip_frame nokey -probesize 2M -analyzeduration 1M"
                        + " -i '" + shq(it.videoPath) + "' -t " + PREVIEW_SECONDS_LONG
                        + " -fps_mode vfr -vf scale=480:-2 -q:v 4"
                        + " '" + shq(fdir.getAbsolutePath() + "/f_%04d.jpg") + "' 2>&1; fi"
                        + "; chmod -R 644 '" + shq(fdir.getAbsolutePath()) + "' 2>/dev/null"
                        + "; chown -R " + appUid + " '" + shq(fdir.getAbsolutePath()) + "' 2>/dev/null";

                // 生成放到独立线程，主流程只负责「轮询出第一帧 / 收尾」：
                // 大文件（1GB+ AV1）读一帧就要好几秒，不能用固定延时去碰运气
                final String[] execRes = new String[]{null};
                final boolean[] execDone = new boolean[]{false};
                Thread gen = new Thread(new Runnable() {
                    @Override
                    public void run() {
                        String r;
                        try {
                            r = privExec(cmd);
                        } catch (Throwable t) {
                            r = "EXCEPTION: " + t;
                        }
                        synchronized (execRes) {
                            execRes[0] = r;
                            execDone[0] = true;
                        }
                    }
                });
                gen.setDaemon(true);
                gen.start();

                // 1) 等第一帧出现（最多 PREVIEW_FIRST_FRAME_MS），期间给帧数进度
                long deadline = System.currentTimeMillis() + PREVIEW_FIRST_FRAME_MS;
                int shownCount = 0;
                while (System.currentTimeMillis() < deadline) {
                    if (myPrevSeq != previewSeq) {
                        return;   // 面板已关闭：不再写界面、不再留目录
                    }
                    File[] fs = fdir.listFiles();
                    int n = 0;
                    if (fs != null) {
                        for (File f : fs) {
                            if (f.getName().endsWith(".jpg")) {
                                n++;
                            }
                        }
                    }
                    if (n > 0) {
                        shownCount = n;
                        final int shown = n;
                        ui.post(new Runnable() {
                            @Override
                            public void run() {
                                status.setText("正在生成 60 秒预览帧…（已 " + shown + " 帧，可先拖动查看）");
                            }
                        });
                        break;
                    }
                    try {
                        Thread.sleep(200);
                    } catch (InterruptedException ie) {
                        return;
                    }
                }
                if (shownCount == 0) {
                    // 等不到第一帧：再看生成线程是否已经结束（结束了就是失败）
                    synchronized (execRes) {
                        if (!execDone[0]) {
                            // 还在跑：不再阻塞界面，转成后台完成
                            new Thread(new Runnable() {
                                @Override
                                public void run() {
                                    joinQuietly(gen);
                                    finishPreview(fdir, execRes[0], frames,
                                            status, sb, idx, showFrame, tick[0], myPrevSeq);
                                }
                            }).start();
                            uiPostStatus(status, "预览生成较慢（大文件），仍在后台继续…");
                            return;
                        }
                    }
                }
                if (shownCount > 0) {
                    // 第一帧已经有了：立刻回报，让用户看到画面在动
                    final File[] fs0 = fdir.listFiles();
                    final java.util.List<File> first = new java.util.ArrayList<File>();
                    if (fs0 != null) {
                        java.util.Arrays.sort(fs0);
                        for (File f : fs0) {
                            if (f.getName().endsWith(".jpg")) {
                                first.add(f);
                            }
                        }
                    }
                    if (!first.isEmpty()) {
                        final File f0 = first.get(0);
                        new Thread(new Runnable() {
                            @Override
                            public void run() {
                                final android.graphics.Bitmap bmp = decodePreviewFrame(f0);
                                ui.post(new Runnable() {
                                    @Override
                                    public void run() {
                                        if (bmp != null && coverIv.isAttachedToWindow()) {
                                            coverIv.setImageBitmap(bmp);
                                        }
                                    }
                                });
                            }
                        }).start();
                    }
                    // 等生成线程结束再收尾（正常几十秒内）
                    joinQuietly(gen);
                }
                finishPreview(fdir, execRes[0], frames,
                        status, sb, idx, showFrame, tick[0], myPrevSeq);
            }
        }).start();
    }

    /** 暂存失败时给人看的说明（区分通道与常见原因） */
    private String stageFailReason() {
        String ch = BILI_MODE_NAMES[biliActive];
        if (biliActive == BILI_MODE_SHIZUKU && !ShizukuShell.granted()) {
            return "Shizuku 未授权，请在 Shizuku 里允许本应用";
        }
        if (biliActive == BILI_MODE_ROOT && !hasRoot()) {
            return "root 未授权，请在授权弹窗里允许，或改用 Shizuku";
        }
        if (biliActive == BILI_MODE_ADB && !biliAdbConnected()) {
            return "adb 未连接，请先在「访问方式 → adb」里连接";
        }
        return ch + " 通道准备了 ffmpeg 但校验没通过（详见控制台/日志）";
    }

    /** 预览覆盖的秒数（只用于限制 -t，实际帧数取决于关键帧密度） */
    private static final int PREVIEW_SECONDS = 60;
    /** 关键帧太少（GOP 大的源）时扩大的取样窗口 */
    private static final int PREVIEW_SECONDS_LONG = 600;
    /** 少于这个帧数就重新按长窗口抽，保证进度条能拖 */
    private static final int PREVIEW_MIN_FRAMES = 8;

    /** 首帧等待上限：超过就转后台，不让用户干等 */
    private static final long PREVIEW_FIRST_FRAME_MS = 8000;
    /** 整个抽帧的总预算：超时视为失败（大文件/存储慢） */
    private static final long PREVIEW_TOTAL_MS = 25000;


    private static void joinQuietly(Thread t) {
        try {
            t.join(PREVIEW_TOTAL_MS);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
    }

    /** 后台线程里往面板上写状态（面板可能已关闭） */
    private static void uiPostStatus(final TextView tv, final String text) {
        if (tv == null) {
            return;
        }
        tv.post(new Runnable() {
            @Override
            public void run() {
                if (tv.isAttachedToWindow()) {
                    tv.setText(text);
                }
            }
        });
    }

    /** 预览抽帧收尾：成功则启动逐帧播放，失败则给出可读的错误摘要 */
    private void finishPreview(final File fdir, final String res,
                               final java.util.List<File> frames,
                               final TextView status, final android.widget.SeekBar sb,
                               final int[] idx, final Runnable showFrame, final Runnable tick,
                               final int prevSeq) {
        if (prevSeq != previewSeq) {
            // 面板在生成期间已关闭：把这一轮的临时目录清掉，不要留在输出文件夹里
            if (fdir != null) {
                deleteTree(fdir);
            }
            if (previewFrameDir != null && previewFrameDir.equals(fdir)) {
                previewFrameDir = null;
            }
            return;
        }
        final File[] fs = fdir == null ? null : fdir.listFiles();
        final java.util.List<File> jpgs = new java.util.ArrayList<File>();
        if (fs != null) {
            java.util.Arrays.sort(fs);
            for (File f : fs) {
                if (f.isFile() && f.getName().endsWith(".jpg")) {
                    jpgs.add(f);
                }
            }
        }
        final boolean ok = !jpgs.isEmpty()
                && (res == null || !res.contains("PREVIEW_RC=") || res.contains("PREVIEW_RC=0"));
        if (ok) {
            for (File f : jpgs) {
                // chown 之后 App 才读得到；这里再兜底设一次可读
                f.setReadable(true, false);
            }
        }
        ui.post(new Runnable() {
            @Override
            public void run() {
                if (status == null || !status.isAttachedToWindow()) {
                    if (!ok && previewFrameDir != null) {
                        stopBiliPreview();
                    }
                    return;
                }
                if (!ok) {
                    if (fdir != null) {
                        deleteTree(fdir);
                    }
                    previewFrameDir = null;
                    status.setText("预览生成失败：" + previewErrorText(res));
                    return;
                }
                frames.clear();
                frames.addAll(jpgs);
                status.setText("预览已就绪：" + frames.size() + " 帧（2fps，共 60 秒）· 拖动进度条可跳转");
                appendLog("[信息] 预览帧：" + fdir.getAbsolutePath() + " 帧数=" + frames.size());
                sb.setMax(Math.max(1, frames.size() - 1));
                sb.setProgress(0);
                sb.setVisibility(android.view.View.VISIBLE);
                idx[0] = 0;
                showFrame.run();
                status.postDelayed(tick, 500);
            }
        });
    }

    /** 把 ffmpeg 的报错压成一句人能看懂的提示（不再把整段 stderr 塞进面板） */
    private static String previewErrorText(String res) {
        if (res == null || res.length() == 0) {
            return "通道无返回（root/Shizuku/adb 都没拿到结果）";
        }
        if (res.contains("No such file")) {
            return "源文件读不到（缓存可能已被删除）";
        }
        if (res.contains("Permission denied")) {
            return "没有权限写入预览目录";
        }
        if (res.contains("Invalid data") || res.contains("moov atom not found")) {
            return "源文件不完整（video.m4s 可能未下载完）";
        }
        String[] lines = res.trim().split("\n");
        StringBuilder sb = new StringBuilder();
        int n = 0;
        for (String l : lines) {
            String t = l.trim();
            if (t.length() == 0 || t.startsWith("PREVIEW_RC=")) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append(" | ");
            }
            sb.append(t);
            if (++n >= 3) {
                break;
            }
        }
        if (sb.length() == 0) {
            return (res != null && res.contains("PREVIEW_RC=0"))
                    ? "未抽到关键帧（源 GOP 可能过大，可改用 -c 流合并或转 H.264）"
                    : "未知错误（详见日志）";
        }
        return sb.toString();
    }

    /** 解码预览帧（按 cover 框宽度降采样，避免大图占内存） */
    private static android.graphics.Bitmap decodePreviewFrame(File f) {
        try {
            android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            android.graphics.BitmapFactory.decodeFile(f.getAbsolutePath(), o);
            int sample = 1;
            while (o.outWidth / (sample * 2) >= 720) {
                sample *= 2;
            }
            android.graphics.BitmapFactory.Options o2 = new android.graphics.BitmapFactory.Options();
            o2.inSampleSize = sample;
            return android.graphics.BitmapFactory.decodeFile(f.getAbsolutePath(), o2);
        } catch (Throwable t) {
            return null;
        }
    }

    /** 当前预览片段文件（退出页面时删除） */
    private File previewFile = null;
    /** 当前预览帧目录（离开页面时删除） */
    private File previewFrameDir = null;
    /** 预览代次：离开预览页时自增，让还在跑的抽帧线程知道自己已作废 */
    private volatile int previewSeq = 0;

    private void stopBiliPreview() {
        previewSeq++;   // 作废当前这一轮预览
        File d = previewFrameDir;
        previewFrameDir = null;
        if (d != null) {
            deleteTree(d);
        }
        cleanupPreviewFile();
    }

    private void cleanupPreviewFile() {
        File f = previewFile;
        previewFile = null;
        if (f != null) {
            f.delete();
            // /sdcard 上给系统播放器用的副本也一起删
            new File(OUT_DIR + "/" + PREVIEW_DIR, f.getName()).delete();
        }
    }

    /**
     * 启动时清理遗留的预览帧（异常退出时可能残留）。
     * v3.6：帧写在 .preview/f_<ts>/ **子目录**里，只删顶层文件删不到，必须递归。
     */
    private void cleanupPreviewDir() {
        int n = 0;
        try {
            File dir = new File(OUT_DIR + "/" + PREVIEW_DIR);
            File[] fs = dir.listFiles();
            if (fs != null) {
                for (File f : fs) {
                    n += f.isDirectory() ? deleteTree(f) : (f.delete() ? 1 : 0);
                }
            }
            // 预览帧现在只写公共目录，私有缓存里的旧版残留一并清掉
            n += deleteTree(new File(getCacheDir(), "bili-preview"));
        } catch (Throwable ignored) {
        }
        if (n > 0) {
            appendLog("[信息] 已清理上次残留的预览文件 " + n + " 个");
        }
    }

    /**
     * 清理旧版写在输出文件夹里的日志/中转二进制/自检标记（v3.5 起统一搬到 App 专属目录）。
     * v3.6：**不再自动删除**「属性信息」目录——那里现在存放用户主动分享的 md 副本，
     * 可能是用户自己放进去的文件。旧版残留改由「存储与缓存」面板统计并提示用户自己处理。
     */
    private void cleanupLegacyExternalDirs() {
        try {
            new File(OUT_DIR + "/bili-selftest.flag").delete();
            deleteTree(new File(OUT_DIR + "/Log"));
            deleteTree(new File(OUT_DIR + "/bin"));
            new File(OUT_DIR + "/selftest.txt").delete();
        } catch (Throwable ignored) {
        }
    }

    /**
     * 清理 App 私有缓存里会一直涨的东西（v3.6）：
     * - SAF 选择的文件被整份复制到 cache/<ts>_<name>，从没人删（选个 62MB 视频就多占 62MB）
     * - 每次「打包并反馈」生成的 cache/export/debug_*.zip
     * 调试包保留最近 MAX_DEBUG_ZIPS 份，其余删除，避免误删用户刚生成的反馈包。
     */
    private void cleanupStaleCaches() {
        try {
            File cache = getCacheDir();
            int n = 0;
            // 注意：不处理 files/update-install.apk——启动时它可能正被安装器读取，
            // 删掉会让自动更新静默失败；该文件下次更新时会被 priv.delete() 覆盖。
            // 1) 选文件副本：只认 cache/ 下一级、且文件名严格是「13 位数时间戳_原名」的文件。
            //    copyToCache() 用的就是 System.currentTimeMillis()（13 位），长度固定，
            //    这样不会误删 concat_list.txt / 开源许可.md 之类由 App 别处写入的文件。
            long cutoff = System.currentTimeMillis() - CACHE_COPY_KEEP_DAYS * 24L * 3600L * 1000L;
            File[] fs = cache.listFiles();
            if (fs != null) {
                for (File f : fs) {
                    if (!f.isFile() || !COPY_TEMP_NAME.matcher(f.getName()).matches()) {
                        continue;
                    }
                    if (f.lastModified() < cutoff && f.delete()) {
                        n++;
                    }
                }
            }
            // 2) 调试包：只清 cache/export/ 下的 debug_*.zip，保留最近 MAX_DEBUG_ZIPS 个
            File exp = new File(cache, "export");
            File[] zips = exp.listFiles();
            java.util.List<File> dbg = new java.util.ArrayList<File>();
            if (zips != null) {
                for (File z : zips) {
                    if (z.isFile() && z.getName().startsWith("debug_") && z.getName().endsWith(".zip")) {
                        dbg.add(z);
                    }
                }
            }
            if (dbg.size() > MAX_DEBUG_ZIPS) {
                java.util.Collections.sort(dbg, new java.util.Comparator<File>() {
                    @Override
                    public int compare(File a, File b) {
                        return Long.compare(b.lastModified(), a.lastModified());
                    }
                });
                for (int i = MAX_DEBUG_ZIPS; i < dbg.size(); i++) {
                    if (dbg.get(i).delete()) {
                        n++;
                    }
                }
            }
            if (n > 0) {
                appendLog("[信息] 已清理应用缓存 " + n + " 个过期文件");
            }
        } catch (Throwable ignored) {
        }
    }

    /** copyToCache 生成的副本名：13 位毫秒时间戳 + 下划线 + 原文件名 */
    private static final java.util.regex.Pattern COPY_TEMP_NAME =
            java.util.regex.Pattern.compile("^\\d{13}_.+$");

    /** 私有缓存里「选文件副本」的保留天数 */
    private static final int CACHE_COPY_KEEP_DAYS = 7;
    /** 保留的调试包份数 */
    private static final int MAX_DEBUG_ZIPS = 3;

    /** 按「日志保留天数」清理日志；0 = 不自动删除 */
    private void cleanupOldLogs() {
        try {
            int days = prefs == null ? 30 : prefs.getInt("log_keep_days", 30);
            if (days <= 0) {
                return;
            }
            File dir = new File(logDir());
            File[] fs = dir.listFiles();
            if (fs == null) {
                return;
            }
            long cutoff = System.currentTimeMillis() - days * 24L * 3600L * 1000L;
            int n = 0;
            for (File f : fs) {
                if (f.isFile() && f.lastModified() < cutoff && f.delete()) {
                    n++;
                }
            }
            if (n > 0) {
                appendLog("[信息] 日志保留 " + days + " 天：已清理 " + n + " 个旧日志");
            }
        } catch (Throwable ignored) {
        }
    }

    /** 直读条目：从 m4s 头部读编码标签（av01/hvc1/avc1/vp09） */
    private void probeDirectCodec(BiliItem it) {
        if (it == null || it.videoPath == null || it.codec.length() > 0) {
            return;
        }
        String tag = privExec("head -c 65536 '" + shq(it.videoPath)
                + "' 2>/dev/null | grep -E -o 'av01|hvc1|hev1|avc1|vp09' | head -1");
        if (tag == null) {
            return;
        }
        tag = tag.trim();
        if (tag.startsWith("av01")) {
            it.codec = "av1";
        } else if (tag.startsWith("hvc1") || tag.startsWith("hev1")) {
            it.codec = "hevc";
        } else if (tag.startsWith("avc1")) {
            it.codec = "h264";
        } else if (tag.startsWith("vp09")) {
            it.codec = "vp9";
        }
    }

    /** 通道不可用时的说明文字 */
    private String channelProblemText(int mode) {
        StringBuilder b = new StringBuilder();
        if (mode == BILI_MODE_SHIZUKU) {
            b.append("Shizuku 通道执行失败。\n").append(ShizukuShell.diagnose());
        } else if (mode == BILI_MODE_ROOT) {
            b.append("root 通道不可用：su 未授权或超时。\n请在 root 授权弹窗里允许，"
                    + "或到「访问方式」改回自动/Shizuku。");
        } else if (mode == BILI_MODE_ADB) {
            b.append("adb 未连接：请先在「访问方式 → adb」里完成无线调试的配对与连接。");
        } else {
            b.append("访问通道不可用。");
        }
        String saved = prefs == null ? "" : prefs.getString("bili_paths", "");
        if (saved.length() > 0) {
            b.append("\n上次缓存的路径：").append(saved);
        }
        return b.toString();
    }

    /** 直读合成：shell 端 ffmpeg 直接读 B站 缓存、把成品写到 Download，不复制几个 GB 的 m4s */
    private void doBiliMergeDirect(final BiliItem it, final boolean transcode) {
        if (!it.direct) {
            return;
        }
        setStatus("B站缓存：正在准备 shell 端 ffmpeg…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                final long t0 = System.currentTimeMillis();
                if (!stageShellFfmpeg()) {
                    final String why = stageFailReason();
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            toast("准备失败：" + why);
                            setStatus("B站缓存：准备失败（" + why + "）");
                            appendLog("[错误] 合成前准备 ffmpeg 失败：" + why);
                        }
                    });
                    return;
                }
                File out = uniqueFile(new File(OUT_DIR, safeFileName(it.title) + "_" + ts() + ".mp4"));
                StringBuilder c = new StringBuilder();
                c.append("'").append(SHELL_FFMPEG).append("' -y -hide_banner -nostdin -loglevel warning ");
                c.append("-i '").append(shq(it.videoPath)).append("' ");
                if (it.audioPath != null) {
                    c.append("-i '").append(shq(it.audioPath)).append("' ");
                }
                c.append("-map 0:v:0 ");
                if (it.audioPath != null) {
                    c.append("-map 1:a:0? ");
                }
                if (transcode) {
                    c.append("-c:v libx264 -crf 23 -preset medium -c:a aac -b:a 192k ")
                            .append("-movflags +faststart ");
                } else {
                    c.append("-c copy ");
                }
                c.append("'").append(shq(out.getAbsolutePath())).append("' 2>&1; echo MERGE_RC=$?");
                appendLog("[信息] B站缓存直读合成：" + (transcode ? "转 H.264" : "-c 流合并")
                        + "（不复制原缓存）");
                String res = privExec(c.toString());
                final long cost = System.currentTimeMillis() - t0;
                appendDirectMergeLog(c.toString(), res, out, cost);
                boolean ok = out.isFile() && out.length() > 0;
                if (res != null) {
                    String tail = res.trim();
                    appendLog("[合成] " + tail.substring(Math.max(0, tail.length() - 300))
                            .replace("\n", " | "));
                    if (res.contains("MERGE_RC=") && !res.contains("MERGE_RC=0")) {
                        ok = false;
                    }
                } else {
                    logError("B站缓存直读合成：通道无返回");
                    ok = false;
                }
                final boolean fok = ok;
                final String fout = out.getAbsolutePath();
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        showBiliMergeDone(it, fout, fok, cost);
                    }
                });
            }
        }).start();
    }

    /** 直读合成的持久日志（App 控制台看不到时用来排查） */
    private void appendDirectMergeLog(String cmd, String res, File out, long costMs) {
        try {
            new File(logDir()).mkdirs();
            java.io.File f = new java.io.File(logDir(), "bili-direct-merge.log");
            java.io.FileOutputStream fos = new java.io.FileOutputStream(f, true);
            StringBuilder b = new StringBuilder();
            b.append("=== ").append(ts()).append(" cost=").append(costMs).append("ms ===\n");
            b.append("CMD: ").append(cmd).append('\n');
            b.append("RES: ").append(res == null ? "null" : res.trim()).append('\n');
            b.append("OUT: ").append(out.getAbsolutePath()).append(" exists=").append(out.isFile())
                    .append(" size=").append(out.length()).append("\n\n");
            fos.write(b.toString().getBytes("UTF-8"));
            fos.close();
        } catch (Throwable ignored) {
        }
    }

    private void showBiliMergeDone(final BiliItem it, final String outPath,
                                   final boolean ok, final long costMs) {
        setStatus(ok ? "B站缓存：合成完成" : "B站缓存：合成失败");
        appendLog("[信息] B站缓存合成" + (ok ? "完成：" : "失败：") + outPath);
        curPanel = PANEL_OTHER;
        LinearLayout root = panelRoot(ok ? "合成完成" : "合成失败", it.title);
        LinearLayout card = panelCard(root);
        if (ok) {
            card.addView(panelMessage("输出文件：\n" + outPath
                    + "\n\n大小：" + human(new File(outPath).length())
                    + " · 用时约 " + Math.max(1, costMs / 1000) + " 秒"
                    + "\n方式：直读 B站 原始缓存（没有复制原片，只占成品大小）"));
        } else {
            card.addView(panelMessage("没有生成成品。常见原因：\n"
                    + "· 访问通道中途失效（可点「通道自检」确认）\n"
                    + "· 内置 ffmpeg 不支持该编码（AV1 转码需要 AV1 解码器）\n"
                    + "· 手机空间不足\n\n"
                    + "也可以点「选文件合成」，手动选 video.m4s 和 audio.m4s 来合并。"));
        }
        LinearLayout row = panelRow(card);
        Button bOpen = panelButton("打开输出文件夹", R.drawable.bg_btn_muted, R.attr.cBtnMutedText);
        bOpen.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openFolder(new File(OUT_DIR));
            }
        });
        row.addView(bOpen);
        Button bBack = panelButton("返回列表", R.drawable.bg_btn_muted, R.attr.cBtnMutedText, FLASH_TEXT);
        bBack.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                panelDismiss(null);
                if (lastBiliItems != null && !lastBiliItems.isEmpty()) {
                    showBiliListPanel(lastBiliItems, lastBiliPage);
                } else {
                    showBiliCache();
                }
            }
        });
        row.addView(bBack);
        panelBack(root, null, null);
        panelShow(root);
    }

    /** 通道自检：把 Shizuku / root / adb 三条通道逐条跑一遍，结果直接显示，方便定位卡点 */
    private void showBiliChannelTest() {
        curPanel = PANEL_OTHER;
        LinearLayout root = panelRoot("B站缓存 · 通道自检", "逐条检测可用方式");
        ScrollView sv = new ScrollView(this);
        sv.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(300)));
        root.addView(sv);
        LinearLayout card = panelCard(sv);
        final TextView out = panelMessage("正在检测…（root 那条首次可能弹授权）");
        card.addView(out);
        // 通道自检是从「访问方式」进来的，返回固定回去（显式给，不依赖返回栈）
        panelBack(root, null, new Runnable() {
            @Override
            public void run() {
                showBiliModePanel();
            }
        });
        panelShow(root);
        new Thread(new Runnable() {
            @Override
            public void run() {
                StringBuilder b = new StringBuilder();
                String probe = "id; echo ---; ls -d /storage/emulated/0/Android/data/tv.danmaku.bili/download "
                        + "/storage/emulated/999/Android/data/tv.danmaku.bili/download 2>&1";
                b.append("【Shizuku】装=").append(shizukuInstalled())
                        .append(" 授权=").append(ShizukuShell.granted()).append('\n');
                b.append(ShizukuShell.diagnose()).append('\n');
                String r1 = ShizukuShell.exec(probe);
                b.append("exec→ ").append(r1 == null ? "null" : r1.trim().replace("\n", " | ")).append('\n');
                b.append("\n【root】可用=").append(hasRoot()).append('\n');
                String r2 = execSu(probe);
                b.append("exec→ ").append(r2 == null ? "null" : r2.trim().replace("\n", " | ")).append('\n');
                b.append("\n【adb 无线调试】");
                try {
                    String r3 = BiliAdb.get(getApplicationContext()).exec(probe);
                    b.append("exec→ ").append(r3 == null ? "null" : r3.trim().replace("\n", " | "));
                } catch (Throwable t) {
                    b.append("未连接（").append(t.getClass().getSimpleName()).append("）");
                }
                b.append("\n\n【封面读取】");
                // 各通道各取第一张 cover.jpg，看 base64 能否解码回 JPEG（封面读不到的现场诊断）
                String coverCmd = "f=$(find /storage/emulated/0/Android/data/tv.danmaku.bili/download "
                        + "/storage/emulated/999/Android/data/tv.danmaku.bili/download "
                        + "-name cover.jpg 2>/dev/null | head -1); "
                        + "echo \"F=$f\"; [ -n \"$f\" ] && base64 \"$f\" 2>/dev/null | tr -d '\\n'";
                b.append("\nShizuku → ").append(describeCoverProbe(ShizukuShell.exec(coverCmd)));
                b.append("\nroot → ").append(describeCoverProbe(execSu(coverCmd)));
                b.append("\n\n【当前实际方式】").append(BILI_MODE_NAMES[biliActive]);
                final String text = b.toString();
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (out.isAttachedToWindow()) {
                            out.setText(text);
                        }
                    }
                });
            }
        }).start();
    }

    /** 入口：直读 B站 缓存并展示（路径会缓存下来，下次直接进） */
    private void showBiliCache() {
        showBiliCache(0);
    }

    /** resumePage：扫描完成/显示缓存时停留的页码（刷新时传当前页，避免跳回第 1 页） */
    private void showBiliCache(final int resumePage) {
        if (!checkReady()) {
            return;
        }
        // 上次在别处时后台刷完了：先消费这份结果，避免再展示一遍旧索引
        final java.util.List<BiliItem> pending = pendingRefresh;
        pendingRefresh = null;
        final java.util.List<BiliItem> cachedNow =
                pending != null ? pending : loadBiliIndex();
        if (cachedNow.isEmpty()) {
            // 只在真正第一次（从没有缓存、也没提示过）时提醒，避免每次都弹
            boolean tipShown = prefs != null && prefs.getBoolean("bili_first_tip", false);
            setStatus("B站缓存：正在读取缓存目录……");
            if (!tipShown) {
                toast("第一次读取可能较慢，请耐心等待……");
                if (prefs != null) {
                    prefs.edit().putBoolean("bili_first_tip", true).apply();
                }
            }
            appendLog("[信息] B站缓存：正在扫描缓存目录");
            curPanel = PANEL_OTHER;
            LinearLayout root = panelRoot("B站缓存", "正在读取缓存目录…");
            panelCard(root).addView(panelMessage("稍候…"));
            panelBack(root, null, null);
            panelShow(root);
        } else {
            // 已有索引：先秒开列表，扫描放到后台，扫完再刷新（v3.5 速度优化）
            showBiliListPanel(cachedNow, resumePage);
            appendLog("[信息] B站缓存：先显示上次缓存的列表（" + cachedNow.size() + " 个），正在后台刷新…");
        }
        final int mySeq = ++scanSeq;
        new Thread(new Runnable() {
            @Override
            public void run() {
                final int mode = resolveBiliMode();
                // 传统：直接像 3.2 一样弹文件选择器，不建任何缓存区
                if (mode == BILI_MODE_TRAD) {
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            showBiliTradPanel();
                        }
                    });
                    return;
                }
                final long scanT0 = System.currentTimeMillis();
                java.util.List<BiliItem> items = null;
                // 通道失败自动降级：所选 → root → Shizuku → adb（权限高到低）
                for (int m : biliScanChain(mode)) {
                    items = scanBiliChannel(m);
                    if (items != null) {
                        if (m != mode) {
                            appendLog("[信息] B站缓存：" + BILI_MODE_NAMES[mode]
                                    + " 不可用，已改用 " + BILI_MODE_NAMES[m] + " 通道");
                        }
                        break;
                    }
                }
                appendLog("[信息] B站缓存：扫描用时 " + (System.currentTimeMillis() - scanT0) + " ms");
                if (items != null && !items.isEmpty()) {
                    saveBiliIndex(items);   // 每次扫描都刷新索引：刷新时逐条重新检测
                }
                final java.util.List<BiliItem> found = items;
                final int usedMode = biliActive;
                final java.util.List<BiliItem> cached = found == null ? cachedNow : null;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing()) {
                            return;
                        }
                        // 连点刷新：旧扫描的结果直接丢弃，只认最后一次
                        if (mySeq != scanSeq) {
                            appendLog("[信息] B站缓存：忽略一次过期的扫描结果");
                            return;
                        }
                        // 用户已经翻到别的页面：只写数据，不抢界面（v3.6）
                        final boolean userLeft = curPanel != PANEL_LIST;
                        if (found == null) {
                            if (userLeft) {
                                appendLog("[警告] B站缓存：后台刷新失败（通道="
                                        + BILI_MODE_NAMES[usedMode] + "），界面未改动");
                                return;
                            }
                            if (usedMode == BILI_MODE_ADB) {
                                showBiliAdbPanel();
                                return;
                            }
                            if (cached != null && !cached.isEmpty()) {
                                toast("通道暂时不可用，先显示上次缓存的列表");
                                appendLog("[警告] B站缓存：通道不可用，显示缓存列表（"
                                        + BILI_MODE_NAMES[usedMode] + "）");
                                showBiliListPanel(cached, 0);
                            } else {
                                showBiliGuidePanel("读不到 B站 缓存目录",
                                        channelProblemText(usedMode));
                            }
                            return;
                        }
                        if (found.isEmpty()) {
                            showBiliGuidePanel("缓存目录里没有可合并的视频",
                                    "扫描成功，但两个空间里都没有找到含 video.m4s 的条目。\n"
                                            + "请先在 B站 App 里把视频下载完成（只缓存不算下载）。");
                            return;
                        }
                        appendLog("[信息] B站缓存：直读到 " + found.size() + " 个缓存（方式："
                                + BILI_MODE_NAMES[usedMode] + "，路径已缓存，下次直接进）");
                        // v3.5：残损项记录 + 控制台逐条输出；弹窗只在“本次新发现”时出现，
                        // 已提醒过的损坏项不再重复弹（避免每次刷新都打扰）
                        // v3.7：残损项不再逐条插进正常日志中间（会把「扫描成功」这类信息切碎）。
                        // 控制台只留一条汇总；明细进「详情」日志，需要时可在反馈包里看。
                        int broken = countBroken(found);
                        int noEntry = 0;
                        int noCover = 0;
                        java.util.Set<String> seen = loadBrokenSeen();
                        java.util.List<BiliItem> newly = new java.util.ArrayList<BiliItem>();
                        java.util.Set<String> nowBroken = new java.util.HashSet<String>();
                        StringBuilder detail = new StringBuilder();
                        for (BiliItem x : found) {
                            if (x.damaged()) {
                                nowBroken.add(x.dirPath);
                                boolean isNew = !seen.contains(x.dirPath);
                                if (isNew) {
                                    newly.add(x);
                                }
                                detail.append("[警告] 损坏").append(isNew ? "（新发现）" : "（已提醒过）")
                                        .append("：").append(x.title).append("｜缺少 ")
                                        .append(x.missingText()).append("｜").append(x.dirPath)
                                        .append('\n');
                            } else if (!x.hasEntry) {
                                noEntry++;
                                detail.append("[警告] 缺 entry.json：").append(biliLogTitle(x))
                                        .append("｜").append(x.dirPath).append('\n');
                            } else if (!x.hasCover) {
                                noCover++;
                                detail.append("[警告] 缺封面：").append(x.title)
                                        .append("｜").append(x.dirPath).append('\n');
                            }
                        }
                        if (broken > 0 || noEntry > 0 || noCover > 0) {
                            StringBuilder sum = new StringBuilder("[警告] B站缓存：");
                            if (broken > 0) {
                                sum.append(broken).append(" 项源文件缺失（无法合成）");
                            }
                            if (noEntry > 0) {
                                sum.append(broken > 0 ? "，" : "")
                                        .append(noEntry).append(" 项缺 entry.json（仍可预览/合并）");
                            }
                            if (noCover > 0) {
                                sum.append((broken > 0 || noEntry > 0) ? "，" : "")
                                        .append(noCover).append(" 项缺封面");
                            }
                            sum.append("；明细见「详情」日志");
                            appendLog(sum.toString());
                        }
                        if (detail.length() > 0) {
                            appendLogDetail(detail.toString());
                        }
                        saveBrokenSeen(nowBroken);
                        // 刷新后停留在当前页（扫描期间用户可能翻过页，优先 lastBiliPage）
                        final int keepPage = biliListShown ? lastBiliPage : resumePage;
                        if (userLeft) {
                            // 用户正在看别的页面：静默完成，结果留给下次主动打开列表
                            pendingRefresh = found;
                            lastBiliItems = found;
                            appendLog("[信息] B站缓存：后台刷新完成，共 " + found.size()
                                    + " 个缓存" + (newly.isEmpty()
                                    ? "" : "（新发现 " + newly.size() + " 个不完整项）")
                                    + "；未打断当前界面");
                            return;
                        }
                        if (cachedNow.isEmpty() || biliListShown) {
                            showBiliListPanel(found, keepPage);
                            if (!cachedNow.isEmpty()) {
                                toast("已刷新：" + found.size() + " 个缓存");
                            }
                        }
                        if (!newly.isEmpty()) {
                            showDamagedPanel(newly, broken, found, keepPage);
                        }
                    }
                });
            }
        }).start();
    }

    /** 传统方式面板：不依赖任何权限，直接去选文件；也留一个进「访问方式」的入口 */
    private void showBiliTradPanel() {
        curPanel = PANEL_MODE;
        LinearLayout root = panelRoot("B站缓存", "传统方式：直接选两个文件合成");
        LinearLayout card = panelCard(root);
        card.addView(panelMessage("传统方式不需要任何权限：先选视频（video.m4s 或 mp4），"
                + "再选音频（audio.m4s 或 m4a），自动用 -c copy 合成 MP4。\n\n"
                + "想直接读 B站 缓存列表，点「访问方式」启用 Shizuku / root / adb；"
                + "配好后会自动扫描缓存目录。"));
        final Runnable selfTrad = new Runnable() {
            @Override
            public void run() {
                showBiliTradPanel();
            }
        };
        LinearLayout row = panelRow(card);
        Button bPick = panelButton("选择文件合成", R.drawable.bg_btn_primary, R.attr.cBtnPrimaryText);
        bPick.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                doBiliStart();
            }
        });
        row.addView(bPick);
        Button bMode = panelButton("访问方式", R.drawable.bg_btn_muted, R.attr.cBtnMutedText);
        bMode.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pushNav(selfTrad);
                showBiliModePanel();
            }
        });
        row.addView(bMode);
        panelBack(root, null, null);
        panelShow(root);
    }

    /** 读不到缓存时的引导页：直接给「选文件合成」入口，不再让人手动复制缓存区 */
        private void showBiliGuidePanel(final String subtitle, final String reason) {
        curPanel = PANEL_MODE;
        final Runnable selfGuide = new Runnable() {
            @Override
            public void run() {
                showBiliGuidePanel(subtitle, reason);
            }
        };
        LinearLayout root = panelRoot("B站缓存", subtitle);
        LinearLayout card = panelCard(root);
        card.addView(panelMessage(reason
                + "\n\n也可以直接用「选文件合成」（3.2 的方式）：不需要任何权限，"
                + "分别选中 video.m4s 和 audio.m4s 就能合并。"));
        LinearLayout row = panelRow(card);
        Button bPick = panelButton("选文件合成", R.drawable.bg_btn_primary, R.attr.cBtnPrimaryText);
        bPick.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                doBiliStart();
            }
        });
        row.addView(bPick);
        Button bMode = panelButton("访问方式", R.drawable.bg_btn_muted, R.attr.cBtnMutedText);
        bMode.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pushNav(selfGuide);
                showBiliModePanel();
            }
        });
        row.addView(bMode);
        LinearLayout row2 = panelRow(card);
        Button bRescan = panelButton("重新扫描", R.drawable.bg_btn_muted, R.attr.cBtnMutedText);
        bRescan.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showBiliCache();
            }
        });
        row2.addView(bRescan);
        if (biliActive == BILI_MODE_ADB) {
            Button bAdb = panelButton("adb 配对", R.drawable.bg_btn_muted, R.attr.cBtnMutedText);
            bAdb.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    showBiliAdbPanel();
                }
            });
            row2.addView(bAdb);
        }
        panelBack(root, null, null);
        panelShow(root);
    }

    /** 双栏分页列表 */
    /** 统计损坏条目（缺 video.m4s 或 audio.m4s；缺 entry/封面只记日志不弹窗） */
    private static int countBroken(java.util.List<BiliItem> items) {
        int n = 0;
        for (BiliItem x : items) {
            if (x.damaged()) {
                n++;
            }
        }
        return n;
    }

    /** 扫描后的残损项弹窗：只列本次新发现的条目（总数也会说明），明细在控制台 */
    private void showDamagedPanel(final java.util.List<BiliItem> newly, int brokenTotal,
                                  final java.util.List<BiliItem> allItems, final int page) {
        biliListShown = false;
        // 这个弹窗是从列表页弹出来的，用户仍停在「B站缓存」体系内：
        // 标成 LIST 才能让后台刷新继续原地更新列表，而不是误判为"用户已离开"
        curPanel = PANEL_LIST;
        StringBuilder b = new StringBuilder();
        int shown = 0;
        for (BiliItem x : newly) {
            if (shown >= 5) {
                break;
            }
            b.append("· ").append(biliLogTitle(x))
                    .append("：缺少 ").append(x.missingText()).append('\n');
            shown++;
        }
        if (newly.size() > shown) {
            b.append("…本次新发现还有 ").append(newly.size() - shown).append(" 项，见控制台\n");
        }
        b.append("\n本次新发现 ").append(newly.size()).append(" 项，累计不完整 ")
                .append(brokenTotal).append(" 项。\n");
        b.append("带红色「⚠损坏」角标的条目无法合成；\n"
                + "缺 entry.json 的条目仍可预览和合并，只是看不出原始标题。\n"
                + "（已提醒过的损坏项不会再弹窗）\n"
                + "刚下载完或文件有变动时，刷新一下可重新检测。");
        showResultPanel("发现不完整的缓存",
                "记录到 " + newly.size() + " 个新发现的不完整项，请看控制台输出",
                b.toString(), new String[]{"知道了"}, null, new PanelAction() {
                    @Override
                    public void run(int index) {
                        showBiliListPanel(allItems, page);
                    }
                });
    }

    /** 已提醒过的损坏项（按条目目录记录，修复后自动从集合里消失） */
    private java.util.Set<String> loadBrokenSeen() {
        java.util.Set<String> set = new java.util.HashSet<String>();
        try {
            String v = prefs == null ? "" : prefs.getString("bili_broken_seen", "");
            for (String x : v.split("\n")) {
                if (x.trim().length() > 0) {
                    set.add(x.trim());
                }
            }
        } catch (Throwable ignored) {
        }
        return set;
    }

    private void saveBrokenSeen(java.util.Set<String> set) {
        if (prefs == null) {
            return;
        }
        try {
            StringBuilder b = new StringBuilder();
            for (String x : set) {
                if (b.length() > 0) {
                    b.append('\n');
                }
                b.append(x);
            }
            prefs.edit().putString("bili_broken_seen", b.toString()).apply();
        } catch (Throwable ignored) {
        }
    }

    /** 列表页当前是否在前台（后台扫描完成时决定要不要自动刷新界面） */
    private boolean biliListShown = false;
    /** 当前正在显示的面板身份：后台任务完成时据此判断要不要动界面 */
    private int curPanel = PANEL_NONE;

    /* ---------- 面板返回栈（v3.9） ---------- */

    /**
     * B站缓存这套面板是多层叠起来的：列表 → 访问方式 → adb / 通道自检。
     * 以前子页的「返回」直接走 panelDismiss(null)，等于一路关到底回到主页，
     * 用户点「访问方式」看一眼再返回就丢了原来所在的页面。
     * 这里记下每层的入口方法（Runnable），子页「返回」时弹栈回到上一级。
     * 只在 B站缓存体系内使用；离开这套面板（panelDismiss 关窗）时栈会清空。
     */
    private final java.util.ArrayDeque<Runnable> navStack = new java.util.ArrayDeque<Runnable>();

    /** 进入下一层面板前登记「上一级怎么回去」，供该层的返回按钮使用 */
    private void pushNav(Runnable parent) {
        navStack.push(parent);
    }

    /** 弹栈得到上一级的入口；栈空返回 null（调用方按「关掉面板」处理） */
    private Runnable popNav() {
        return navStack.isEmpty() ? null : navStack.pop();
    }

    /** 清空返回栈：面板关掉、或跳到了体系外的页面时调用 */
    private void clearNav() {
        navStack.clear();
    }

    /** 扫描代次：连点刷新时只认最后一次的结果 */
    private int scanSeq = 0;
    /** 后台刷新完成、但用户当时不在列表页 → 暂存结果，下次打开列表直接用 */
    private java.util.List<BiliItem> pendingRefresh = null;

    private void showBiliListPanel(final java.util.List<BiliItem> items, final int page) {
        biliListShown = true;
        migrateCoverCacheOnce();   // v3.5：一次性清掉旧版未压缩的封面缓存
        final int pages = Math.max(1, (items.size() + BILI_PAGE_SIZE - 1) / BILI_PAGE_SIZE);
        final int cur = Math.max(0, Math.min(page, pages - 1));
        lastBiliItems = items;
        lastBiliPage = cur;
        int c999 = 0;
        for (BiliItem x : items) {
            if (x.space == 999) {
                c999++;
            }
        }
        curPanel = PANEL_LIST;
        LinearLayout root = panelRoot("B站缓存",
                "共 " + items.size() + " 个缓存"
                        + (c999 > 0 ? "（双开 " + c999 + "）" : "")
                        + " · 第 " + (cur + 1) + "/" + pages + " 页");
        // 卡片区：先给一个初值，布局完成后按「一整页」的实际内容高度加高，6 个卡片不用滚动就能看全；
        // 只有内容真的超过屏幕可用高度（超大字号等）才保留滚动
        ScrollView sv = new ScrollView(this);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(330));
        sv.setLayoutParams(slp);
        sv.setFillViewport(true);
        root.addView(sv);
        LinearLayout card = panelCard(sv);

        int from = cur * BILI_PAGE_SIZE;
        int to = Math.min(from + BILI_PAGE_SIZE, items.size());
        LinearLayout row = null;
        for (int i = from; i < to; i++) {
            if ((i - from) % 2 == 0) {
                row = panelRow(card);
            }
            final BiliItem it = items.get(i);
            row.addView(biliCard(it, new Runnable() {
                @Override
                public void run() {
                    showBiliPreview(items, it, cur);
                }
            }));
        }
        if (row != null && (to - from) % 2 == 1) {
            row.addView(panelSpacer());
        }

        // 布局完成后把卡片区加高到「一整页」的内容高度：一页 6 个卡片完整显示，不需要滚动
        final ScrollView svRef = sv;
        final LinearLayout cardRef = card;
        card.post(new Runnable() {
            @Override
            public void run() {
                int maxH = (int) (getResources().getDisplayMetrics().heightPixels * 0.62f);
                int h = cardRef.getHeight();
                if (h <= 0) {
                    return;
                }
                if (h < dp(240)) {
                    h = dp(240);
                }
                if (h > maxH) {
                    h = maxH;
                }
                android.view.ViewGroup.LayoutParams lp = svRef.getLayoutParams();
                if (lp != null && lp.height != h) {
                    lp.height = h;
                    svRef.setLayoutParams(lp);
                }
            }
        });

        // 分页条（放在滚动区外，不用翻到底也能点）
        LinearLayout footer = panelCard(root);
        LinearLayout nav = panelRow(footer);
        Button prev = panelButton("上一页", R.drawable.bg_btn_muted, R.attr.cBtnMutedText);
        prev.setEnabled(cur > 0);
        prev.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showBiliListPanel(items, cur - 1);
            }
        });
        nav.addView(prev);
        Button next = panelButton("下一页", R.drawable.bg_btn_muted, R.attr.cBtnMutedText);
        next.setEnabled(cur < pages - 1);
        next.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showBiliListPanel(items, cur + 1);
            }
        });
        nav.addView(next);

        // 访问方式与选文件入口
        LinearLayout extra = panelRow(footer);
        Button bMode = panelButton("访问方式", R.drawable.bg_btn_muted, R.attr.cBtnMutedText);
        bMode.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                // v3.9：登记「上一级 = 当前这一页列表」，访问方式页返回时回到这里
                pushNav(new Runnable() {
                    @Override
                    public void run() {
                        showBiliListPanel(items, page);
                    }
                });
                showBiliModePanel();
            }
        });
        extra.addView(bMode);
        Button bRefresh = panelButton("刷新", R.drawable.bg_btn_muted, R.attr.cBtnMutedText);
        bRefresh.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showBiliCache(lastBiliPage);   // 刷新后停在本页
            }
        });
        extra.addView(bRefresh);
        // 直读模式下不再提供「选文件合成」：避免让用户分心（传统方式入口在访问方式页里）

        panelBack(root, null, null);
        panelShow(root);
    }

    /** 旧的手动合成方式（3.2 原流程，保持不变） */
        private void showBiliManualPanel() {
        curPanel = PANEL_MODE;
        LinearLayout root = panelRoot("手动合成", "分别选择视频和音频文件");
        LinearLayout card = panelCard(root);
        card.addView(panelMessage("和 3.2 完全一样：先选视频（video.m4s 或 mp4），"
                + "再选音频（audio.m4s 或 m4a），自动用 -c copy 合成 MP4。\n"
                + "点「开始选择」会依次弹出两个文件选择框，不需要任何权限。"));
        LinearLayout row = panelRow(card);
        Button bStart = panelButton("开始选择", R.drawable.bg_btn_primary, R.attr.cBtnPrimaryText);
        bStart.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                doBiliStart();
            }
        });
        row.addView(bStart);
        panelBack(root, null, null);
        panelShow(root);
    }

    /** 单个缓存卡片：圆角封面 + 标题（点击有 0.2s 缩放动效，低优先级） */
    private View biliCard(final BiliItem it, final Runnable onClick) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMargins(dp(4), dp(4), dp(4), dp(4));
        box.setLayoutParams(lp);
        box.setBackgroundResource(R.drawable.bg_card);
        int p = dp(5);
        box.setPadding(p, p, p, p);

        // 封面 +（双开空间时）左下角「双开」角标
        android.widget.FrameLayout coverBox = new android.widget.FrameLayout(this);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(74));
        coverBox.setLayoutParams(clp);
        box.addView(coverBox);

        ImageView iv = new ImageView(this);
        iv.setLayoutParams(new android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT));
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setBackgroundResource(R.drawable.bg_cover_round);
        iv.setClipToOutline(true);
        coverBox.addView(iv);
        loadBiliCoverAny(iv, it);

        // 左下角角标行：双开版（如有）+ 源文件缺失（红色，如有）
        android.widget.LinearLayout badgeRow = new android.widget.LinearLayout(this);
        badgeRow.setOrientation(android.widget.LinearLayout.HORIZONTAL);
        badgeRow.setGravity(android.view.Gravity.CENTER_VERTICAL);
        android.widget.FrameLayout.LayoutParams rlp = new android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
                android.widget.FrameLayout.LayoutParams.WRAP_CONTENT);
        rlp.gravity = android.view.Gravity.BOTTOM | android.view.Gravity.START;
        rlp.setMargins(dp(4), 0, 0, dp(4));
        badgeRow.setLayoutParams(rlp);
        coverBox.addView(badgeRow);
        if (it.space == 999) {
            // 双开空间角标：两个重叠圆角方块（系统双开标志的简化画法）+「双开版」
            android.widget.LinearLayout badge = new android.widget.LinearLayout(this);
            badge.setOrientation(android.widget.LinearLayout.HORIZONTAL);
            badge.setGravity(android.view.Gravity.CENTER_VERTICAL);
            badge.setBackgroundResource(R.drawable.bg_badge_dual);
            int bp = dp(3);
            badge.setPadding(bp, bp / 2, bp, bp / 2);
            ImageView dualIcon = new ImageView(this);
            dualIcon.setImageResource(R.drawable.ic_dual_app);
            dualIcon.setLayoutParams(new android.widget.LinearLayout.LayoutParams(dp(10), dp(10)));
            badge.addView(dualIcon);
            android.widget.TextView spaceTv = new android.widget.TextView(this);
            spaceTv.setText("双开版");
            spaceTv.setTextSize(7);
            spaceTv.setTextColor(0xFFFFFFFF);
            spaceTv.setPadding(dp(2), 0, 0, 0);
            badge.addView(spaceTv);
            android.widget.LinearLayout.LayoutParams blp =
                    new android.widget.LinearLayout.LayoutParams(
                            android.widget.LinearLayout.LayoutParams.WRAP_CONTENT,
                            android.widget.LinearLayout.LayoutParams.WRAP_CONTENT);
            blp.setMargins(0, 0, dp(3), 0);
            badge.setLayoutParams(blp);
            badgeRow.addView(badge);
        }
        if (it.damaged()) {
            TextView err = new TextView(this);
            // \u26A0\uFE0E：警告符号 + 文本样式选择符，避免被渲染成彩色 emoji
            err.setText("\u26A0\uFE0E损坏");
            err.setTextSize(7);
            err.setTextColor(0xFFFFFFFF);
            err.setBackgroundResource(R.drawable.bg_badge_error);
            int ep = dp(3);
            err.setPadding(ep, ep / 2, ep, ep / 2);
            badgeRow.addView(err);
        }

        // 缺失提示（v3.9）：画在封面框的外面、标题的上面。
        // 不能在 coverBox 里加 View——那是 FrameLayout，文字会浮在封面图上，
        // 封面加载出来以后依然压在画面上；放成 box 的一行才真正「沉在画框之外」。
        // 文案不猜缺哪一样，统一用 MISSING_COVER_OR_INFO。
        if (!it.hasEntry || !it.hasCover) {
            TextView miss = new TextView(this);
            miss.setText(MISSING_COVER_OR_INFO);
            miss.setTextSize(9);
            miss.setTextColor(0xFF888888);
            miss.setMaxLines(1);
            miss.setEllipsize(android.text.TextUtils.TruncateAt.END);
            miss.setGravity(android.view.Gravity.CENTER);
            miss.setPadding(0, dp(3), 0, 0);
            box.addView(miss);
        }

        TextView tv = new TextView(this);
        // 卡片标题（v3.9）：有 entry 用真实标题；没 entry 但扫到了目录名/清晰度等有效信息，
        // 就显示这些内容（上面已经在缺失项里标过缺 entry 了），
        // 只有连信息都拼不出来（比如 no_entry 目录本身没有可识别的名字）才写兜底文案。
        tv.setText(biliCardTitle(it));
        tv.setTextSize(11);
        tv.setTextColor(tp(R.attr.cTextMain));
        tv.setMaxLines(2);
        tv.setEllipsize(android.text.TextUtils.TruncateAt.END);
        tv.setLineSpacing(0, 1.1f);
        tv.setPadding(dp(1), dp(4), dp(1), dp(1));
        tv.setMinHeight(dp(30));
        box.addView(tv);

        box.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(final View v) {
                if (biliCardBusy) {
                    return;
                }
                biliCardBusy = true;
                // 0.08s 按下 + 0.12s 回弹，与全局动画时长保持一致（0.2s）
                v.animate().scaleX(0.95f).scaleY(0.95f).setDuration(80)
                        .withEndAction(new Runnable() {
                            @Override
                            public void run() {
                                v.animate().scaleX(1f).scaleY(1f).setDuration(120)
                                        .withEndAction(new Runnable() {
                                            @Override
                                            public void run() {
                                                biliCardBusy = false;
                                                if (v.isAttachedToWindow()) {
                                                    onClick.run();
                                                }
                                            }
                                        }).start();
                            }
                        }).start();
            }
        });
        return box;
    }

    /** 后台解码封面，带内存缓存；错位用 tag 校验 */
    private void loadBiliCover(final ImageView iv, final String path) {
        if (path == null || path.length() == 0) {
            iv.setTag(null);
            return;
        }
        iv.setTag(path);
        android.graphics.Bitmap cached = biliCoverCache.get(path);
        if (cached != null) {
            iv.setImageBitmap(cached);
            return;
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
                o.inJustDecodeBounds = true;
                android.graphics.BitmapFactory.decodeFile(path, o);
                int req = dp(220);
                int sample = 1;
                while (o.outWidth / (sample * 2) >= req || o.outHeight / (sample * 2) >= req) {
                    sample *= 2;
                }
                android.graphics.BitmapFactory.Options o2 = new android.graphics.BitmapFactory.Options();
                o2.inSampleSize = sample;
                final android.graphics.Bitmap bmp = android.graphics.BitmapFactory.decodeFile(path, o2);
                if (bmp == null) {
                    return;
                }
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        biliCoverCache.put(path, bmp);
                        if (path.equals(iv.getTag()) && iv.isAttachedToWindow()) {
                            iv.setImageBitmap(bmp);
                        }
                    }
                });
            }
        }).start();
    }

    /** 预览页：封面 + 信息 + 两种合并方式（附时间与兼容性对比） */
    private void showBiliPreview(final java.util.List<BiliItem> items, final BiliItem it, final int page) {
        biliListShown = false;
        curPanel = PANEL_PREVIEW;
        LinearLayout root = panelRoot("缓存预览", biliCardTitle(it));
        LinearLayout card = panelCard(root);

        // cover 框：既能显示封面，也能复用成播放器画面（不额外加高弹窗）
        android.widget.FrameLayout coverBox = new android.widget.FrameLayout(this);
        coverBox.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(150)));
        card.addView(coverBox);
        ImageView iv = new ImageView(this);
        iv.setLayoutParams(new android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT));
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setBackgroundResource(R.drawable.bg_cover_round);
        iv.setClipToOutline(true);
        // 封面层：缺 entry 时这里是预览播放器区域，之后会画出真实画面，所以不挂文字；
        // 有 entry 但没封面就保持空白（封面框本身就是空框，不再单独写一行字），
        // 缺哪一样已在标题和下面的信息区说明。
        coverBox.addView(iv);
        loadBiliCoverAny(iv, it);

        final TextView info = panelMessage(biliItemInfoText(it, false));
        card.addView(info);
        panelGap(dp(2));

        // ---- 损坏项（缺 video/audio）：合成按钮换成「提取剩余文件」 ----
        if (it.damaged()) {
            final boolean hasV = it.hasVideo;
            final boolean hasA = it.hasAudio;
            String exist = hasV ? "视频" : (hasA ? "音频" : "无");
            String existLine;
            if (!hasV && !hasA) {
                existLine = "当前存在：无\n视频和音频都不存在，没有可提取的内容。";
            } else if (hasV) {
                existLine = "当前存在：视频\n音频轨道已缺失，无法恢复；只能提取还存在的视频。";
            } else {
                existLine = "当前存在：音频\n视频轨道已缺失，无法恢复；只能提取还存在的音频。";
            }
            card.addView(panelMessage(existLine));
            LinearLayout rowE = panelRow(card);
            final Button bExtract = panelButton("提取剩余文件",
                    (hasV || hasA) ? R.drawable.bg_btn_primary : R.drawable.bg_btn_muted,
                    (hasV || hasA) ? R.attr.cBtnPrimaryText : R.attr.cBtnMutedText);
            if (!hasV && !hasA) {
                bExtract.setAlpha(0.5f);
            }
            bExtract.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (!hasV && !hasA) {
                        // v3.9：「知道了」关掉提示后回到这个预览页本身。
                        // 结果面板会覆盖同一个窗口的内容，不给 after 的话关掉就一路退回主页了。
                        showResultPanel("无法提取", biliCardTitle(it),
                                "视频（video.m4s）和音频（audio.m4s）都不存在，\n"
                                        + "这条缓存没有可提取的内容。\n\n请重新下载该缓存。",
                                new String[]{"知道了"}, null, new PanelAction() {
                                    @Override
                                    public void run(int index) {
                                        showBiliPreview(items, it, page);
                                    }
                                });
                        return;
                    }
                    doBiliExtractRemaining(it);
                }
            });
            rowE.addView(bExtract);
            panelBack(root, null, new Runnable() {
                @Override
                public void run() {
                    showBiliListPanel(items, page);
                }
            });
            panelShow(root);
            return;
        }

        // ---- 缺 entry.json：只有源文件，在 cover 框里播 60 秒预览 ----
        // v3.7：抽帧改成「只解关键帧」后，1.2GB 的 1080P60 AV1 也能在几秒内出首帧，
        // 所以不再按体积拦着不给预览——缺 entry 的项目一律自动生成。
        if (!it.hasEntry) {
            buildBiliPreviewPlayer(card, coverBox, iv, it);
        }

        // 两个合并方式：-c 流合并（快）用高对比度，转 H.264（稳）用低对比度
        final boolean[] transcodable = {true};
        LinearLayout row = panelRow(card);
        final Button bCopy = panelButton("-c 流合并", R.drawable.bg_btn_primary, R.attr.cBtnPrimaryText);
        bCopy.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                doBiliMergeV3(it, false);
            }
        });
        row.addView(bCopy);
        final Button bTrans = panelButton("转 H.264", R.drawable.bg_btn_muted, R.attr.cBtnMutedText);
        bTrans.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!transcodable[0]) {
                    toast("当前内置 ffmpeg 没有 AV1 解码器，这条缓存无法转码，请用 -c 流合并");
                    return;
                }
                doBiliMergeV3(it, true);
            }
        });
        row.addView(bTrans);

        card.addView(panelMessage(
                "· -c 流合并：只把两路轨道复制进 MP4，几秒完成，画面无损、体积不变；"
                        + "但源是 AV1/HEVC 时，部分老播放器、剪辑软件打不开。\n"
                        + "· 转 H.264：重新编码，耗时约视频时长的 1/3～1 倍（看机型和分辨率）；"
                        + "兼容性最好，手机、电脑、剪辑软件都能播，但画质略有损失、体积可能变大。"));

        panelBack(root, null, new Runnable() {
            @Override
            public void run() {
                stopBiliPreview();
                showBiliListPanel(items, page);
            }
        });
        panelShow(root);

        // 后台探测编码与时长，回来再补到信息区（探测期间按钮照常可点）
        new Thread(new Runnable() {
            @Override
            public void run() {
                probeBiliItem(it);
                final boolean ok = canTranscodeBili(it.codec);
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        transcodable[0] = ok;
                        if (!info.isAttachedToWindow()) {
                            return;
                        }
                        info.setText(biliItemInfoText(it, true)
                                + (ok ? "" : "\n\n注意：内置 ffmpeg 没有 AV1 解码器，"
                                + "这条缓存只能用 -c 流合并（AV1 封装进 MP4）。"));
                        if (!ok) {
                            bTrans.setAlpha(0.5f);
                        }
                    }
                });
            }
        }).start();
    }

    /** 预览页的信息文本；probed=true 时补上编码与探测到的时长 */
    /**
     * 列表卡片标题（v3.9）。
     * hasEntry 为 false 时不再一律写「视频信息缺失或损坏」——那条目录名本身就是有效信息，
     * 缺 entry 的事实已经由封面框里的中性文案表达。只有标题确实是空（扫不到可读名字）才兜底。
     */
    private static String biliCardTitle(BiliItem it) {
        if (it.title != null && it.title.length() > 0
                && !biliSyntheticName(it.title)) {
            return it.title;
        }
        return MISSING_COVER_OR_INFO;
    }

    /**
     * 判断标题是不是「凑出来的假名字」：纯数字/纯哈希/unknown 这类识别不出内容的目录名。
     * 这类名字显示出来没意义，不如让位给兜底文案。
     */
    private static boolean biliSyntheticName(String name) {
        if (name == null || name.length() == 0) {
            return true;
        }
        String n = name.trim();
        if (n.equalsIgnoreCase("unknown") || n.equals("未知") || n.equals("null")) {
            return true;
        }
        // 纯数字（如 116146217030279）或纯十六进制哈希（如 3c9a1b2d），没有可读语义
        return n.matches("\\d+") || n.matches("[0-9a-fA-F]{8,}");
    }

    /**
     * 日志里指代一条缓存的名字（v3.9）。
     * 以前缺 entry 一律写「（无 entry.json）」，真正可用的目录名反而没印出来，
     * 在控制台里没法对照是哪一个；现在优先给目录名。
     */
    private static String biliLogTitle(BiliItem it) {
        String t = biliCardTitle(it);
        boolean unreadable = t.equals(MISSING_COVER_OR_INFO);
        if (!it.hasEntry) {
            return unreadable
                    ? "（无 entry.json｜" + lastSegment(it.dirPath) + "）"
                    : t + "（无 entry.json）";
        }
        // hasEntry=true 但标题是纯数字/哈希/unknown：不是缺 entry，是标题不可读
        return unreadable ? "（标题不可读｜" + lastSegment(it.dirPath) + "）" : t;
    }

    private String biliItemInfoText(BiliItem it, boolean probed) {
        StringBuilder b = new StringBuilder();
        if (it.subTitle.length() > 0) {
            b.append(it.subTitle).append('\n');
        }
        if (it.space == 999) {
            b.append("双开空间 · ");
        }
        b.append("大小：").append(human(it.totalSize));
        String q = it.qualityDesc.length() > 0 ? it.qualityDesc : biliQualityName(it.quality);
        if (q.length() > 0) {
            b.append(" · 清晰度：").append(q);
        }
        String dur = it.durationMs > 0 ? msToClock(it.durationMs) : (probed ? it.duration : "");
        if (dur != null && dur.length() > 0) {
            b.append(" · 时长：").append(dur);
        }
        if (probed) {
            b.append(" · 编码：").append(it.codec.length() > 0 ? it.codec : "未知");
        }
        b.append('\n').append("位置：").append(it.dirPath);
        return b.toString();
    }

    /** 毫秒转 h:mm:ss / mm:ss */
    private String msToClock(long ms) {
        if (ms <= 0) {
            return "";
        }
        long sec = ms / 1000;
        long h = sec / 3600;
        long m = (sec % 3600) / 60;
        long ss = sec % 60;
        if (h > 0) {
            return String.format(java.util.Locale.US, "%d:%02d:%02d", h, m, ss);
        }
        return String.format(java.util.Locale.US, "%02d:%02d", m, ss);
    }

    /** 清晰度目录名转中文（B站用码率档位做目录名） */
    private String biliQualityName(String q) {
        try {
            int v = Integer.parseInt(q);
            if (v >= 112) {
                return "1080P60/更高";
            } else if (v >= 80) {
                return "1080P";
            } else if (v >= 64) {
                return "720P";
            } else if (v >= 32) {
                return "480P";
            } else if (v >= 16) {
                return "360P";
            }
        } catch (Exception ignored) {
        }
        return q;
    }

    /** 执行合成：copy=流复制；transcode 时转 H.264 */
    private void doBiliMergeV3(final BiliItem it, final boolean transcode) {
        if (it.direct) {
            // 直读：m4s 还在 B站 的 Android/data 里，App 读不到，
            // 交给 shell 端 ffmpeg 直接读、直接写成品，不复制几个 GB 到本地
            doBiliMergeDirect(it, transcode);
            return;
        }
        if ((it.videoPath == null || !new File(it.videoPath).isFile()) && it.mediaRemote) {
            toast("正在从 B站缓存拉取视频文件…");
            setStatus("B站缓存：正在拉取缓存文件…");
            new Thread(new Runnable() {
                @Override
                public void run() {
                    final boolean ok = ensureLocalMedia(it);
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            if (ok) {
                                doBiliMergeV3(it, transcode);
                            } else {
                                toast("拉取失败：请检查访问方式，或看控制台日志");
                                setStatus("B站缓存：拉取缓存文件失败");
                            }
                        }
                    });
                }
            }).start();
            return;
        }
        if (it.videoPath == null) {
            toast("缓存文件缺失");
            return;
        }
        List<String> cmd = newCmd();
        if (transcode) {
            cmd.addAll(Arrays.asList(
                    "-i", it.videoPath,
                    "-i", it.audioPath != null ? it.audioPath : it.videoPath,
                    "-map", "0:v:0", "-map", "1:a:0?",
                    "-c:v", "libx264", "-crf", "23", "-preset", "medium",
                    "-c:a", "aac", "-b:a", "192k", "-movflags", "+faststart"));
        } else {
            if (it.audioPath != null) {
                cmd.addAll(Arrays.asList("-i", it.audioPath, "-i", it.videoPath,
                        "-map", "0:a:0", "-map", "1:v:0", "-c", "copy"));
            } else {
                cmd.addAll(Arrays.asList("-i", it.videoPath, "-c", "copy"));
            }
        }
        File out = uniqueFile(new File(OUT_DIR, safeFileName(it.title) + "_" + ts() + ".mp4"));
        cmd.add(out.getAbsolutePath());
        appendLog("[信息] B站缓存合成：" + (transcode ? "转 H.264" : "-c 流合并")
                + " ← " + it.dirPath);
        setStatus("B站缓存：" + (transcode ? "正在转码 H.264…" : "正在流合并…"));
        executeAsync(cmd, out, "B站缓存合成");
    }

    /** 文件名清洗：去掉路径分隔符等非法字符 */
    private String safeFileName(String s) {
        if (s == null || s.length() == 0) {
            return "B站缓存";
        }
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length() && b.length() < 60; i++) {
            char c = s.charAt(i);
            if ("\\/:*?\"<>|".indexOf(c) >= 0 || c < ' ') {
                b.append('_');
            } else {
                b.append(c);
            }
        }
        String r = b.toString().trim();
        return r.length() > 0 ? r : "B站缓存";
    }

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
        if (biliVideo == null || biliAudio == null) {
            logError("B站合成：视频或音频文件缺失，已中止");
            setStatus("B站合成失败：文件缺失，请重新选择");
            toast("请先选好视频和音频文件");
            return;
        }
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
        if (video == null || audio == null) {
            logError("加背景音：视频或背景音乐缺失，已中止");
            setStatus("加背景音失败：文件缺失，请重新选择");
            toast("请先选好视频和背景音乐");
            return;
        }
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
                        // 换行/回车会把 concat 列表撑出多余条目，先抹掉
                        String clean = p.replace("\n", " ").replace("\r", " ");
                        String esc = clean.replace("'", "'\\''");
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
                    releaseSessionCopies();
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
        // 具体命令由 syncRun 统一回显（[信息] 执行命令），这里不再重复打一遍
        running = true;
        startLogFile("自定义");
        // 记录执行前输出目录里已有的文件，执行完只把「新产生的」当成输出，
        // 不能把整个目录当文件弹出来（否则「分享文件」会把整个 ffmpeg-gui 文件夹分享出去）
        final java.util.Set<String> before = listOutDir();
        new Thread(new Runnable() {
            @Override
            public void run() {
                int code = syncRun(Arrays.asList("/system/bin/sh", "-c", cmdStr));
                running = false;
                closeLogFile();
                releaseSessionCopies();
                final int c = code;
                final File produced = newestNewFile(before);
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (c != 0) {
                            String why = explainExit(c);
                            setStatus(why == null
                                    ? "结束（退出码 " + c + "，见日志）"
                                    : "结束：" + why + "（退出码 " + c + "）");
                            return;
                        }
                        if (produced != null) {
                            setStatus("完成：" + produced.getAbsolutePath() + "  (" + human(produced.length()) + ")");
                            showOutputDialog(produced);
                        } else {
                            // 没有新文件（查信息 / 列编码器这类），结果在控制台里
                            setStatus("完成（退出码 0）· 结果见上方控制台");
                        }
                    }
                });
            }
        }).start();
    }

    /* ---------- 执行引擎 ---------- */

    /** 最近一次执行输出的尾部（失败时用来解释原因） */
    private volatile String lastRunTail = "";

    /**
     * 把「退出码」翻译成用户能看懂的一句话（v3.7 回归发现的体验问题：
     * ffmpeg 对残缺 mp4 只返回 183，界面只显示数字，用户无从判断）。
     */
    private String explainExit(int code) {
        String t = lastRunTail == null ? "" : lastRunTail;
        if (t.contains("moov atom not found") || t.contains("Invalid data found")) {
            return "源文件不完整（下载没完成或合成中途断了）";
        }
        if (t.contains("No such file or directory")) {
            return "找不到输入文件";
        }
        if (t.contains("Permission denied")) {
            return "没有读写权限";
        }
        if (t.contains("No space left on device")) {
            return "存储空间不足";
        }
        if (t.contains("Unknown encoder") || t.contains("Encoder not found")) {
            return "内置 ffmpeg 不支持该编码器";
        }
        if (t.contains("Invalid argument")) {
            return "参数不合法（检查滤镜或数值）";
        }
        return null;
    }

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
                int code = -1;
                // v3.8：running 必须在 finally 里复位。v3.7 放在 syncRun 之后，
                // 一旦中间抛异常就会永远「已有任务在运行」，后续按钮全废——也是「一会儿行一会儿不行」的来源之一。
                try {
                    code = syncRun(cmd);
                } finally {
                    running = false;
                    releaseSessionCopies();
                }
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
                            String why = explainExit(c);
                            setStatus(why == null
                                    ? "失败（退出码 " + c + "），详见日志"
                                    : "失败：" + why + "（退出码 " + c + "）");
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
        releaseSessionCopies();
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

    /** 把命令参数拼成一行可读文本，含空格的参数加双引号 */
    private String joinCmd(List<String> cmd) {
        StringBuilder sb = new StringBuilder();
        for (String a : cmd) {
            if (sb.length() > 0) {
                sb.append(' ');
            }
            if (a == null) {
                continue;
            }
            if (a.indexOf(' ') >= 0 || a.indexOf('"') >= 0) {
                sb.append('"').append(a.replace("\"", "\\\"")).append('"');
            } else {
                sb.append(a);
            }
        }
        return sb.toString();
    }

    private int syncRun(List<String> cmd) {
        try {
            // 回显实际执行的命令：反馈日志里光有「退出码=1」无法定位问题
            appendLog("[信息] 执行命令：" + joinCmd(cmd));
            ProcessBuilder pb = new ProcessBuilder(cmd);
            // 工作目录设为输出目录：指令集里的模板用的是 video.m4s / 视频.mp4 这类相对路径，
            // 不设的话会落在 App 私有目录，必然「No such file or directory」。
            // 注意：不能用 isDirectory() 当开关——存储权限未就绪/路径不可见时会返回 false，
            // 那样就悄悄退化成 App 私有目录，问题依旧。这里直接设，真设不上再兜底。
            File wd = new File(OUT_DIR);
            try {
                if (!wd.isDirectory()) {
                    wd.mkdirs();
                }
                pb.directory(wd);
            } catch (Exception e1) {
                logWarn("设置工作目录失败：" + e1);
            }
            appendLog("[信息] 工作目录：" + pb.directory());
            pb.redirectErrorStream(true);
            // v3.8 修复：探测总时长必须放在主进程启动【之前】。
            // v3.7 把它放在 p.start() 之后，会额外起一个 ffmpeg 进程与主任务抢 CPU/内存，
            // 而且这段时间主进程的输出没人读，管道写满就会卡住——
            // 表现为「同一命令一会儿行一会儿不行」（重编码更容易触发）。
            final double knownDuration = probeDurationSec(cmd);
            Process p = pb.start();
            curProcess = p;
            BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), "UTF-8"));
            String line;
            // ffmpeg 的进度行（size=... time=... bitrate=...）后面追加剩余时长预估
            final ProgressEta eta = new ProgressEta(knownDuration);
            StringBuilder tail = new StringBuilder();
            while ((line = r.readLine()) != null) {
                appendLog(eta.decorate(line));
                // 留住最后几行，失败时用来给用户一句人话（而不是只甩一个退出码）
                tail.append(line).append('\n');
                if (tail.length() > 4000) {
                    tail.delete(0, tail.length() - 4000);
                }
            }
            lastRunTail = tail.toString();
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

    /** 探测总时长的时间预算：超时就放弃 ETA，绝不拖慢主任务（v3.8） */
    private static final long PROBE_TIMEOUT_MS = 3000;

    /** 从命令里的 -i 参数取第一个输入文件，读出总时长（秒）；拿不到返回 -1 */
    private double probeDurationSec(java.util.List<String> cmd) {
        if (cmd == null) {
            return -1;
        }
        try {
            String in = null;
            for (int i = 0; i < cmd.size() - 1; i++) {
                if ("-i".equals(cmd.get(i))) {
                    in = cmd.get(i + 1);
                    break;
                }
            }
            // sh -c 路径下 -i 藏在整串命令里，探不出；直接放弃 ETA（但命令本身照常执行）
            if (in == null || !new File(in).isFile()) {
                return -1;
            }
            String out = runCaptureWithTimeout(
                    Arrays.asList(ffmpegBin.getAbsolutePath(), "-hide_banner", "-i", in),
                    PROBE_TIMEOUT_MS);
            java.util.regex.Matcher md = java.util.regex.Pattern
                    .compile("Duration:\\s*(\\d+):(\\d{2}):(\\d{2})(?:\\.(\\d+))?").matcher(out);
            if (!md.find()) {
                return -1;
            }
            double sec = Integer.parseInt(md.group(1)) * 3600.0
                    + Integer.parseInt(md.group(2)) * 60.0
                    + Integer.parseInt(md.group(3));
            if (md.group(4) != null) {
                sec += Double.parseDouble("0." + md.group(4));
            }
            return sec > 0 ? sec : -1;
        } catch (Throwable t) {
            return -1;
        }
    }

    /**
     * 剩余时长预估（v3.7）。
     * 思路：ffmpeg 的进度行里带 `time=HH:MM:SS.ms`（已处理时长）与 `speed=1.23x`（处理倍数）。
     * - 能拿到总时长（探测过源文件、或输出里出现过 `Duration:`）时：
     *   剩余 = (总时长 − 已处理) / speed，最直接；
     * - 拿不到 speed（部分命令不打）时退化为「按已用时 / 已处理进度」的倍数关系估算；
     * - 同一任务里对 speed 做指数平滑（新值权重 0.35），避免抖动让读数乱跳。
     */
    private static final class ProgressEta {
        private static final java.util.regex.Pattern RE_TIME =
                java.util.regex.Pattern.compile("time=(\\d+):(\\d{2}):(\\d{2})(?:\\.(\\d+))?");
        private static final java.util.regex.Pattern RE_SPEED =
                java.util.regex.Pattern.compile("speed=\\s*(\\d+(?:\\.\\d+)?)x");
        private static final java.util.regex.Pattern RE_DURATION =
                java.util.regex.Pattern.compile("Duration:\\s*(\\d+):(\\d{2}):(\\d{2})");

        ProgressEta() {
        }

        /** 已知总时长时直接给，免得等 Duration: 出现（部分命令不打印它） */
        ProgressEta(double totalSec) {
            this.totalSec = totalSec;
        }

        private double totalSec = -1;      // 源文件总时长（秒），未知为 -1
        private double smoothSpeed = -1;   // 平滑后的处理倍数
        private long startWall = -1;       // 第一次拿到进度行的时间
        private double lastDoneSec = -1;
        private long lastEmitAt = 0;

        String decorate(String line) {
            if (line == null) {
                return "";
            }
            if (totalSec < 0) {
                java.util.regex.Matcher md = RE_DURATION.matcher(line);
                if (md.find()) {
                    totalSec = toSec(md.group(1), md.group(2), md.group(3));
                }
            }
            java.util.regex.Matcher mt = RE_TIME.matcher(line);
            if (!mt.find()) {
                return line;
            }
            double done = toSec(mt.group(1), mt.group(2), mt.group(3))
                    + (mt.group(4) == null ? 0 : Double.parseDouble("0." + mt.group(4)));
            long now = System.currentTimeMillis();
            if (startWall < 0) {
                startWall = now;
            }
            lastDoneSec = done;

            // 优先用 ffmpeg 自报的 speed
            double inst = -1;
            java.util.regex.Matcher ms = RE_SPEED.matcher(line);
            if (ms.find()) {
                inst = Double.parseDouble(ms.group(1));
            }
            if (inst > 0) {
                smoothSpeed = smoothSpeed <= 0 ? inst : smoothSpeed * 0.65 + inst * 0.35;
            } else if (smoothSpeed <= 0 && done > 0) {
                // 没有 speed：用「墙钟已用时 / 已处理时长」反推倍数（只在前几秒才准，做兜底）
                double wall = (now - startWall) / 1000.0;
                if (wall > 0.5) {
                    smoothSpeed = done / wall;
                }
            }
            if (totalSec <= 0 || smoothSpeed <= 0 || done <= 0) {
                return line;
            }
            double remain = Math.max(0, (totalSec - done) / smoothSpeed);
            // 进度行本身刷新很快，控制台限流到每 2 秒追加一次，避免刷屏
            if (now - lastEmitAt < 2000 && remain > 0) {
                return line;
            }
            lastEmitAt = now;
            int pct = (int) Math.min(100, Math.round(done / totalSec * 100));
            return line + "  → " + pct + "% · 已用 " + clock(done) + " / 总 "
                    + clock(totalSec) + " · 剩余约 " + humanRemain(remain)
                    + "（" + String.format(java.util.Locale.US, "%.2fx", smoothSpeed) + "）";
        }

        private static double toSec(String h, String m, String sec) {
            try {
                return Integer.parseInt(h) * 3600 + Integer.parseInt(m) * 60 + Double.parseDouble(sec);
            } catch (Exception e) {
                return 0;
            }
        }

        private static String clock(double sec) {
            int s = (int) Math.round(sec);
            int h = s / 3600;
            int m = (s % 3600) / 60;
            int ss = s % 60;
            return h > 0 ? String.format(java.util.Locale.US, "%d:%02d:%02d", h, m, ss)
                    : String.format(java.util.Locale.US, "%d:%02d", m, ss);
        }

        private static String humanRemain(double sec) {
            if (sec < 60) {
                return Math.max(1, (int) Math.round(sec)) + " 秒";
            }
            int m = (int) Math.round(sec / 60);
            if (m < 60) {
                return m + " 分钟";
            }
            return (m / 60) + " 小时 " + (m % 60) + " 分";
        }
    }

    /* ---------- 日志文件 / 输出提示 / 打开文件夹 ---------- */

    private void startLogFile(String tag) {
        closeLogFile();
        try {
            File dir = new File(logDir());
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

    /** 输出目录里现有文件的文件名集合（用于判断本次执行新增了什么） */
    private java.util.Set<String> listOutDir() {
        java.util.Set<String> set = new java.util.HashSet<String>();
        File dir = new File(OUT_DIR);
        File[] fs = dir.listFiles();
        if (fs != null) {
            for (File f : fs) {
                set.add(f.getName());
            }
        }
        return set;
    }

    /** 本次执行新产生的最新文件；没有新增返回 null */
    private File newestNewFile(java.util.Set<String> before) {
        File dir = new File(OUT_DIR);
        File[] fs = dir.listFiles();
        if (fs == null) {
            return null;
        }
        File best = null;
        for (File f : fs) {
            if (!f.isFile()) {
                continue;
            }
            if (before.contains(f.getName())) {
                continue;
            }
            if (best == null || f.lastModified() > best.lastModified()) {
                best = f;
            }
        }
        return best;
    }

    /** 生成文件后的提示：完整路径 + 分享/复制路径（同款面板） */
    private void showOutputDialog(final File out) {
        if (isFinishing()) {
            return;
        }
        if (out == null || !out.isFile()) {
            // 只对具体文件提供「分享文件」，目录没有可分享的实体
            return;
        }
        showResultPanel("已输出", out.getName(),
                "已输出至：\n" + out.getAbsolutePath() + "\n\n所在文件夹：\n" + OUT_DIR + "/",
                new String[]{"分享文件", "复制路径"}, null, new PanelAction() {
                    @Override
                    public void run(int which) {
                        if (which == 0) {
                            shareFile(out);
                        } else {
                            copyToClipboard(out.getAbsolutePath());
                            toast("路径已复制");
                        }
                    }
                });
    }

    private void showBatchDialog(int total, int ok) {
        if (isFinishing()) {
            return;
        }
        showResultPanel("批量处理完成", "成功 " + ok + " / " + total + " 个",
                "输出至：\n" + OUT_DIR + "/",
                new String[]{"打开文件夹"}, null, new PanelAction() {
                    @Override
                    public void run(int which) {
                        openOutputFolder();
                    }
                });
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
        // 只分享文件，绝不分享目录（曾经把整个 ffmpeg-gui 文件夹丢进分享面板）
        if (f.isDirectory()) {
            toast("不能分享文件夹，请分享具体文件");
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
            String path = f.getCanonicalPath();
            // 输出目录：直接相对路径；私有导出目录：加 export/ 前缀（ShareProvider 只读映射）
            String base = new File(OUT_DIR).getCanonicalPath();
            if (path.startsWith(base + File.separator)) {
                String rel = path.substring(base.length() + 1);
                return Uri.parse("content://" + ShareProvider.AUTHORITY + "/" + Uri.encode(rel, "/"));
            }
            String exp = new File(getCacheDir(), "export").getCanonicalPath();
            if (path.startsWith(exp + File.separator)) {
                String rel = "export/" + path.substring(exp.length() + 1);
                return Uri.parse("content://" + ShareProvider.AUTHORITY + "/" + Uri.encode(rel, "/"));
            }
            return Uri.parse("content://" + ShareProvider.AUTHORITY + "/" + Uri.encode(f.getName(), "/"));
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
            File d = new File(logDir());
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

    /** 主题色（自定义 attr）取值 */
    private int tp(int attr) {
        android.util.TypedValue tv = new android.util.TypedValue();
        getTheme().resolveAttribute(attr, tv, true);
        return tv.data;
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    /** 按钮闪变动画时长：0.2s */
    private static final long FLASH_MS = 200L;
    /** 面板淡入淡出时长：0.2s */
    private static final long PANEL_FADE_MS = 200L;
    /** 整块闪变（底色 + 文字一起渐变） */
    private static final int FLASH_FULL = 0;
    /** 只闪文字、不加底色（返回键用） */
    private static final int FLASH_TEXT = 1;
    /** 文字色与底色对换再换回（取消键这种不同色系的按钮用） */
    private static final int FLASH_SWAP = 2;
    /** 点按后先让按钮闪出目标样式的时长（0.1s），到点再执行操作：
     *  操作优先于「播放完整动画」，所以后半段由操作接管（被切走也不会残留样式）。 */
    private static final long FLASH_PEEK_MS = 100L;

    /** 按钮的闪变参数：对比度方向、动画样态、被打断时的还原信息 */
    private static final class FlashSpec {
        final boolean high;
        final int mode;
        android.animation.Animator anim;
        boolean pending;

        FlashSpec(boolean high, int mode) {
            this.high = high;
            this.mode = mode;
        }
    }

    /** 和首页同款的按钮（横向成对，weight=1） */
    private Button panelButton(String text, int bgRes, int colorAttr) {
        return panelButton(text, bgRes, colorAttr, FLASH_FULL);
    }

    /** 和首页同款的按钮，可指定闪变样态（FLASH_FULL / FLASH_TEXT） */
    private Button panelButton(String text, int bgRes, int colorAttr, int flashMode) {
        Button b = new Button(this);
        b.setTag(new FlashSpec(colorAttr == R.attr.cBtnPrimaryText, flashMode));
        b.setText(text);
        b.setTextSize(13);
        b.setAllCaps(false);
        b.setTextColor(tp(colorAttr));
        b.setBackgroundResource(bgRes);
        b.setMinHeight(0);
        b.setMinWidth(0);
        b.setStateListAnimator(null);
        b.setPadding(dp(4), 0, dp(4), 0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(46), 1f);
        lp.setMargins(dp(5), dp(5), dp(5), dp(5));
        b.setLayoutParams(lp);
        attachFlash(b);
        return b;
    }

    private interface PanelAction {
        void run(int index);
    }

    /**
     * 按钮点击闪变：低对比度按钮渐变成高对比度再变回来，高对比度按钮反之；
     * 返回键只闪文字、不加底色。全程 0.2s，优先级最低——不阻塞点击本身，
     * 弹窗/页面切换等操作照常立即执行，动画没播完被切走也不留错乱样式。
     */
    private void flashButton(final Button b) {
        Object tag = b.getTag();
        final FlashSpec spec = tag instanceof FlashSpec
                ? (FlashSpec) tag : new FlashSpec(false, FLASH_FULL);
        // 打断上一次未播完的动画：cancel 会先走 onAnimationEnd 把样式还原
        if (spec.anim != null && spec.anim.isRunning()) {
            spec.anim.cancel();
        }

        final android.graphics.drawable.Drawable origBg = b.getBackground();
        final int origText = b.getCurrentTextColor();

        final int lowBg = tp(R.attr.cBtnMuted);
        final int highBg = tp(R.attr.cBtnPrimary);
        final int lowText = tp(R.attr.cBtnMutedText);
        final int highText = tp(R.attr.cBtnPrimaryText);
        final int accent = tp(R.attr.cAccent);
        final boolean textOnly = spec.mode == FLASH_TEXT;
        final int fromBg;
        final int toBg;
        final int fromText;
        final int toText;
        if (textOnly) {
            fromBg = 0;
            toBg = 0;
            fromText = origText;
            toText = accent;
        } else if (spec.mode == FLASH_SWAP) {
            // 高对比度 = 常态按钮的文字色与底色对换（红底白字 ↔ 白底红字）
            fromBg = tp(R.attr.cBtnDanger);
            toBg = tp(R.attr.cBtnDangerText);
            fromText = tp(R.attr.cBtnDangerText);
            toText = tp(R.attr.cBtnDanger);
        } else {
            fromBg = spec.high ? highBg : lowBg;
            toBg = spec.high ? lowBg : highBg;
            fromText = spec.high ? highText : lowText;
            toText = spec.high ? lowText : highText;
        }

        final android.graphics.drawable.GradientDrawable flashBg;
        if (textOnly) {
            // 不加底色：背景完全不动，只让文字颜色渐变
            flashBg = null;
        } else {
            flashBg = new android.graphics.drawable.GradientDrawable();
            flashBg.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
            flashBg.setCornerRadius(dp(12));
            flashBg.setColor(fromBg);
            b.setBackground(flashBg);
        }
        b.setTextColor(fromText);

        final android.animation.ArgbEvaluator ev = new android.animation.ArgbEvaluator();
        android.animation.ValueAnimator va = android.animation.ValueAnimator.ofFloat(0f, 1f);
        va.setDuration(FLASH_MS);
        va.setInterpolator(new android.view.animation.LinearInterpolator());
        va.addUpdateListener(new android.animation.ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(android.animation.ValueAnimator a) {
                float t = a.getAnimatedFraction();
                float phase = t <= 0.5f ? t * 2f : (1f - t) * 2f;
                if (flashBg != null) {
                    flashBg.setColor((Integer) ev.evaluate(phase, fromBg, toBg));
                }
                b.setTextColor((Integer) ev.evaluate(phase, fromText, toText));
            }
        });
        va.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(android.animation.Animator a) {
                // 页面已切走时按钮可能被回收，还原样式没有意义，直接放手
                if (b.isAttachedToWindow()) {
                    b.setBackground(origBg);
                    b.setTextColor(origText);
                }
                if (spec.anim == a) {
                    spec.anim = null;
                }
            }
        });
        spec.anim = va;
        va.start();
    }

    /**
     * 给按钮挂上闪变动画 + 延后执行点击：
     * 按下不消费事件，抬起时先启动闪变（0.1s 渐变到目标样式再往回走），
     * FLASH_PEEK_MS 后才把点击交给按钮的 OnClickListener。
     * 这样页面切换/弹窗不会立刻把按钮换掉导致「看不到动画」，
     * 同时操作只等前半段、不等完整动画（动画优先级最低，后半段由操作接管）。
     * 滑动列表时抬起不算点击，不误闪也不误触发。
     */
    private void attachFlash(final Button b) {
        final int slop = android.view.ViewConfiguration.get(this).getScaledTouchSlop();
        final float[] down = new float[2];
        b.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, android.view.MotionEvent e) {
                Object tag = b.getTag();
                final FlashSpec spec = tag instanceof FlashSpec ? (FlashSpec) tag : null;
                int action = e.getActionMasked();
                if (action == android.view.MotionEvent.ACTION_DOWN) {
                    down[0] = e.getX();
                    down[1] = e.getY();
                    return false;
                }
                if (action == android.view.MotionEvent.ACTION_CANCEL) {
                    v.setPressed(false);
                    return false;
                }
                if (action != android.view.MotionEvent.ACTION_UP) {
                    return false;
                }
                boolean inView = e.getX() >= 0 && e.getX() <= v.getWidth()
                        && e.getY() >= 0 && e.getY() <= v.getHeight();
                boolean notScroll = Math.abs(e.getX() - down[0]) <= slop
                        && Math.abs(e.getY() - down[1]) <= slop;
                if (!inView || !notScroll) {
                    v.setPressed(false);
                    return false;
                }
                v.setPressed(false);
                if (!v.isEnabled()) {
                    return false;
                }
                if (spec == null) {
                    flashButton(b);
                    return false;
                }
                if (spec.pending) {
                    return true; // 已在等执行，忽略连点
                }
                flashButton(b);
                spec.pending = true;
                v.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        spec.pending = false;
                        // 这 0.1s 里页面可能已被切走/面板已关：按钮不在可见窗口上就别执行，
                        // 否则会在已关闭的页面上误触发操作
                        if (!b.isAttachedToWindow() || !b.isShown()) {
                            return;
                        }
                        b.performClick();
                    }
                }, FLASH_PEEK_MS);
                return true; // 消费抬起事件，避免立即触发点击
            }
        });
    }

    /** 遍历首页视图，标记对比度并挂动画：主按钮/危险按钮算高对比度 */
    private void installButtonFlash(View root) {
        if (root instanceof Button) {
            Button b = (Button) root;
            int id = b.getId();
            boolean high = id == R.id.btnPick || id == R.id.btnRun;
            int mode = id == R.id.btnCancel ? FLASH_SWAP : FLASH_FULL;
            b.setTag(new FlashSpec(high, mode));
            attachFlash(b);
        } else if (root instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) root;
            for (int i = 0; i < g.getChildCount(); i++) {
                installButtonFlash(g.getChildAt(i));
            }
        }
    }

    private View panelGap(int h) {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, h));
        return v;
    }

    /** 圆角面板根：标题 + 副标题，内容往随后的 card 里加 */
    private LinearLayout panelRoot(String title, String subtitle) {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundResource(R.drawable.bg_dialog_panel);
        int pad = dp(16);
        root.setPadding(pad, pad, pad, pad);

        TextView t = new TextView(this);
        t.setText(title);
        t.setTextSize(21);
        t.setTypeface(null, android.graphics.Typeface.BOLD);
        t.setTextColor(tp(R.attr.cTextMain));
        root.addView(t);

        if (subtitle != null && subtitle.length() > 0) {
            TextView st = new TextView(this);
            st.setText(subtitle);
            st.setTextSize(10);
            st.setTextColor(tp(R.attr.cTextSecondary));
            st.setPadding(0, dp(2), 0, dp(10));
            root.addView(st);
        } else {
            root.addView(panelGap(dp(10)));
        }
        return root;
    }

    /** 首页同款卡片（parent 可以是面板根，也可以是 ScrollView） */
    private LinearLayout panelCard(android.view.ViewGroup root) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.bg_card);
        int cpad = dp(7);
        card.setPadding(cpad, cpad, cpad, cpad);
        root.addView(card);
        return card;
    }

    private LinearLayout panelRow(LinearLayout parent) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        parent.addView(row);
        return row;
    }

    /** 占位块：让奇数个选项的最后一个按钮保持半宽，和首页网格对齐 */
    private View panelSpacer() {
        View v = new View(this);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(46), 1f);
        lp.setMargins(dp(5), dp(5), dp(5), dp(5));
        v.setLayoutParams(lp);
        return v;
    }

    /** 两列排布的选项按钮 */
    private void panelItems(LinearLayout card, String[] items, final PanelAction action) {
        panelItemsStyled(card, items, null, action);
    }

    /**
     * 两列排布的选项按钮，可逐项指定背景样式（null=全部低对比度）。
     * 高对比度用 bg_btn_primary，其余用 bg_btn_muted。
     */
    private void panelItemsStyled(LinearLayout card, String[] items, int[] bgRes,
                                  final PanelAction action) {
        LinearLayout row = null;
        for (int i = 0; i < items.length; i++) {
            if (i % 2 == 0) {
                row = panelRow(card);
            }
            final int idx = i;
            boolean primary = bgRes != null && bgRes[i] == R.drawable.bg_btn_primary;
            Button b = panelButton(items[i],
                    primary ? R.drawable.bg_btn_primary : R.drawable.bg_btn_muted,
                    primary ? R.attr.cBtnPrimaryText : R.attr.cBtnMutedText);
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    action.run(idx);
                }
            });
            row.addView(b);
        }
        if (row != null && items.length % 2 == 1) {
            row.addView(panelSpacer());
        }
    }

    private TextView panelMessage(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(12);
        tv.setTextColor(tp(R.attr.cTextMain));
        tv.setPadding(dp(8), dp(8), dp(8), dp(4));
        return tv;
    }

    /** 底部「返回」：有上一级就原位切回上一级，否则淡出关闭面板 */
    private void panelBack(LinearLayout root, final AlertDialog[] ref, final Runnable onBack) {
        LinearLayout row = panelRow(root);
        Button b = panelButton("返回", R.drawable.bg_btn_muted, R.attr.cBtnMutedText, FLASH_TEXT);
        b.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (onBack != null) {
                    onBack.run();
                } else {
                    // v3.9：没显式给上一级就查返回栈，回到进入本页之前的那一层；
                    // 栈空才是真的「没有上一级」，关掉面板回主页。
                    Runnable up = popNav();
                    if (up != null) {
                        up.run();
                    } else {
                        panelDismiss(null);
                    }
                }
            }
        });
        row.addView(b);
    }

    /** 当前面板窗口：页面间切换时复用同一个窗口，做到原位淡入淡出 */
    private AlertDialog panelDialog = null;

    /** 显示/切换圆角面板（窗口透明，圆角由 bg_dialog_panel 决定，左右留边） */
    private AlertDialog panelShow(LinearLayout root) {
        if (panelDialog != null && panelDialog.isShowing()) {
            // 复用同一个窗口：只换内容，窗口位置不变，内容淡入
            panelDialog.setContentView(root);
            root.setAlpha(0f);
            root.animate().alpha(1f).setDuration(PANEL_FADE_MS).start();
            return panelDialog;
        }
        final AlertDialog dialog = new AlertDialog.Builder(this).setView(root).create();
        dialog.setOnShowListener(new DialogInterface.OnShowListener() {
            @Override
            public void onShow(DialogInterface d) {
                android.view.Window w = dialog.getWindow();
                if (w == null) {
                    return;
                }
                w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(
                        android.graphics.Color.TRANSPARENT));
                int width = (int) (getResources().getDisplayMetrics().widthPixels * 0.88f);
                w.setLayout(width, android.view.WindowManager.LayoutParams.WRAP_CONTENT);
            }
        });
        dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(DialogInterface d) {
                if (panelDialog == dialog) {
                    panelDialog = null;
                }
            }
        });
        dialog.show();
        panelDialog = dialog;
        root.setAlpha(0f);
        root.animate().alpha(1f).setDuration(PANEL_FADE_MS).start();
        return dialog;
    }

    /** 关闭面板（内容淡出后关窗），再执行后续动作 */
    private void panelDismiss(final Runnable after) {
        final AlertDialog d = panelDialog;
        // 面板真正关掉 = 离开 B站缓存这套页面，返回栈作废
        clearNav();
        if (d == null || !d.isShowing()) {
            curPanel = PANEL_NONE;
            if (after != null) {
                after.run();
            }
            return;
        }
        android.view.View content = d.getWindow() == null ? null : d.getWindow().getDecorView();
        if (content != null) {
            content.animate().alpha(0f).setDuration(PANEL_FADE_MS).withEndAction(new Runnable() {
                @Override
                public void run() {
                    d.dismiss();
                    // 关窗后才算离开页面：之后的 after.run() 往往会立刻打开下一个面板并重新赋值
                    curPanel = PANEL_NONE;
                    if (after != null) {
                        after.run();
                    }
                }
            }).start();
        } else {
            d.dismiss();
            curPanel = PANEL_NONE;
            if (after != null) {
                after.run();
            }
        }
    }

    /** 递归找按钮、按包含关系改文字：「自动」后面显示当前通道用（按钮可能带 ✓ 前缀） */
    private boolean updatePanelButtonLabel(android.view.ViewGroup parent, String contains, String newText) {
        for (int i = 0; i < parent.getChildCount(); i++) {
            android.view.View v = parent.getChildAt(i);
            if (v instanceof android.widget.Button) {
                String t = ((android.widget.Button) v).getText().toString();
                if (t.contains(contains)) {
                    ((android.widget.Button) v).setText(newText);
                    return true;
                }
            } else if (v instanceof android.view.ViewGroup) {
                if (updatePanelButtonLabel((android.view.ViewGroup) v, contains, newText)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** 自更新：把新 APK 放到 Download/ffmpeg-gui/auto-update.apk，App 启动/回前台时用 root 静默安装并重启自己 */
    private static long autoUpdateStartedAt = 0;

    private void maybeAutoUpdate() {
        final File apk = new File(extFilesDir() + "/update/auto-update.apk");
        if (!apk.isFile() || apk.length() < 1024 * 1024) {
            return;
        }
        long now = System.currentTimeMillis();
        if (autoUpdateStartedAt != 0 && now - autoUpdateStartedAt < 30000) {
            return;
        }
        autoUpdateStartedAt = now;
        final String apkPath = apk.getAbsolutePath();
        final String logPath = logDir() + "/auto-update.log";
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    // 安全（v3.5）：源目录其他应用可写，先复制到 App 私有目录再校验，
                    // 校验和安装用同一个不可变文件，消除 TOCTOU；同时要求同包+同签名集+版本更高。
                    File priv = new File(getFilesDir(), "update-install.apk");
                    File tmp = new File(getFilesDir(), "update-install.part");
                    tmp.delete();
                    java.io.FileInputStream in = new java.io.FileInputStream(apk);
                    java.io.FileOutputStream out = new java.io.FileOutputStream(tmp);
                    byte[] buf = new byte[64 * 1024];
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        out.write(buf, 0, n);
                    }
                    out.close();
                    in.close();
                    priv.delete();
                    if (!tmp.renameTo(priv)) {
                        tmp.delete();
                        logError("自动更新失败：无法保存安装副本");
                        return;
                    }
                    String why = verifyUpdateApk(priv);
                    if (why != null) {
                        logError("自动更新已拒绝：" + why + "，已删除该文件");
                        priv.delete();
                        apk.delete();
                        return;
                    }
                    String privPath = priv.getAbsolutePath();
                    String cmd = "mkdir -p '" + shq(logDir()) + "'; "
                            + "echo \"== auto-update\" > '" + shq(logPath) + "'; "
                            + "pm install -r '" + shq(privPath) + "' >> '" + shq(logPath) + "' 2>&1; "
                            + "echo \"PM_RC=$?\" >> '" + shq(logPath) + "'; "
                            + "grep -q Success '" + shq(logPath) + "' && rm -f '" + shq(privPath) + "' '" + shq(apkPath) + "'; "
                            + "am start -n com.gui_ffmpeg.synchron/.MainActivity >> '" + shq(logPath) + "' 2>&1; "
                            + "echo DONE >> '" + shq(logPath) + "'";
                    execSu(cmd);
                } catch (Throwable t) {
                    logError("自动更新异常：" + t);
                }
            }
        }).start();
    }

    /**
     * 校验 auto-update.apk 是否可信。
     * 返回 null 表示通过；否则返回拒绝原因（中文，写日志用）。
     */
    private String verifyUpdateApk(File apk) {
        try {
            android.content.pm.PackageManager pm = getPackageManager();
            int flag;
            if (android.os.Build.VERSION.SDK_INT >= 28) {
                flag = android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES;
            } else {
                flag = android.content.pm.PackageManager.GET_SIGNATURES;
            }
            android.content.pm.PackageInfo cur = pm.getPackageInfo(getPackageName(), flag);
            java.util.Set<String> curSigs = signerHashes(cur);
            if (curSigs.isEmpty()) {
                return "无法读取当前安装包签名";
            }
            android.content.pm.PackageInfo pi = pm.getPackageArchiveInfo(apk.getAbsolutePath(), flag);
            if (pi == null || pi.packageName == null) {
                return "不是有效的 APK";
            }
            if (!getPackageName().equals(pi.packageName)) {
                return "包名不是本应用（" + pi.packageName + "）";
            }
            if (pi.versionCode <= cur.versionCode) {
                return "版本号不比当前新（" + pi.versionCode + " <= " + cur.versionCode + "）";
            }
            java.util.Set<String> newSigs = signerHashes(pi);
            if (newSigs.isEmpty() || !newSigs.equals(curSigs)) {
                return "签名与已安装版本不一致";
            }
            return null;
        } catch (Throwable t) {
            return "解析失败：" + t;
        }
    }

    /** 取某个 PackageInfo 的签名证书 SHA-256 集合（API28+ 用 SigningInfo） */
    private java.util.Set<String> signerHashes(android.content.pm.PackageInfo pi) {
        java.util.Set<String> out = new java.util.HashSet<String>();
        try {
            if (pi == null) {
                return out;
            }
            if (android.os.Build.VERSION.SDK_INT >= 28) {
                android.content.pm.SigningInfo si = pi.signingInfo;
                if (si != null) {
                    android.content.pm.Signature[] arr = si.hasMultipleSigners()
                            ? si.getApkContentsSigners() : si.getSigningCertificateHistory();
                    if (arr != null) {
                        for (android.content.pm.Signature sg : arr) {
                            String h = sha256Of(sg.toByteArray());
                            if (h != null) {
                                out.add(h);
                            }
                        }
                    }
                }
            }
            if (out.isEmpty() && pi.signatures != null) {
                for (android.content.pm.Signature sg : pi.signatures) {
                    String h = sha256Of(sg.toByteArray());
                    if (h != null) {
                        out.add(h);
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    private Runnable toMore() {
        return new Runnable() {
            @Override
            public void run() {
                showMorePanel();
            }
        };
    }

    private Runnable toLog() {
        return new Runnable() {
            @Override
            public void run() {
                showLogMenu();
            }
        };
    }

    private Runnable toAbout() {
        return new Runnable() {
            @Override
            public void run() {
                showAboutMenu();
            }
        };
    }

    /** 通用「一列选项」面板：点选后关闭本期面板，再执行 action */
    private void showActionsPanel(String title, String subtitle, String[] labels,
                                  Runnable onBack, final PanelAction action) {
        final AlertDialog[] ref = new AlertDialog[1];
        LinearLayout root = panelRoot(title, subtitle);
        LinearLayout card = panelCard(root);
        panelItems(card, labels, new PanelAction() {
            @Override
            public void run(int index) {
                action.run(index);
            }
        });
        panelBack(root, ref, onBack);
        ref[0] = panelShow(root);
    }

    /** 通用「结果」面板：说明文字 + 按钮 + 返回 */
    private void showResultPanel(String title, String subtitle, String message,
                                 String[] btnLabels, Runnable onBack, final PanelAction action) {
        showResultPanelStyled(title, subtitle, message, btnLabels, null, onBack, action);
    }

    private void showResultPanelStyled(String title, String subtitle, String message,
                                       String[] btnLabels, int[] btnStyles,
                                       Runnable onBack, final PanelAction action) {
        final AlertDialog[] ref = new AlertDialog[1];
        LinearLayout root = panelRoot(title, subtitle);
        LinearLayout card = panelCard(root);
        if (message != null && message.length() > 0) {
            card.addView(panelMessage(message));
        }
        // v3.9：action 可以是 null（纯提示弹窗，按钮只是「知道了」）。
        // 以前这里无条件 action.run(index)，传 null 的弹窗一点按钮就 NPE 闪退，
        // 比如缓存预览页「无法提取」的纯提示。null 时按「关闭面板」处理。
        panelItemsStyled(card, btnLabels, btnStyles, new PanelAction() {
            @Override
            public void run(int index) {
                if (action == null) {
                    panelDismiss(null);
                } else {
                    action.run(index);
                }
            }
        });
        panelBack(root, ref, onBack);
        ref[0] = panelShow(root);
    }

    /** 「更多」页面：与首页同一套圆角卡片 + 按钮 */
    private void showMorePanel() {
        final AlertDialog[] ref = new AlertDialog[1];
        curPanel = PANEL_OTHER;
        LinearLayout root = panelRoot("更多", "外观 / 日志与反馈 / 存储与缓存 / 关于");
        LinearLayout card = panelCard(root);

        LinearLayout row1 = panelRow(card);
        Button bTheme = panelButton("外观：" + ThemeUtil.MODE_NAMES[ThemeUtil.getMode(this)],
                R.drawable.bg_btn_muted, R.attr.cBtnMutedText);
        bTheme.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showThemePicker();
            }
        });
        row1.addView(bTheme);
        Button bLog = panelButton("日志与反馈", R.drawable.bg_btn_muted, R.attr.cBtnMutedText);
        bLog.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showLogMenu();
            }
        });
        row1.addView(bLog);

        LinearLayout row2 = panelRow(card);
        // v3.5：「关于」里已有「检查更新」，这里不再重复，换成存储与缓存（统计 + 输出文件 + 快捷入口）
        Button bStore = panelButton("存储与缓存", R.drawable.bg_btn_muted, R.attr.cBtnMutedText);
        bStore.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showStoragePanel();
            }
        });
        row2.addView(bStore);
        Button bAbout = panelButton("关于", R.drawable.bg_btn_muted, R.attr.cBtnMutedText);
        bAbout.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showAboutMenu();
            }
        });
        row2.addView(bAbout);

        panelBack(root, ref, null);
        ref[0] = panelShow(root);
    }

    /** 卡片内可换行信息文本（存储统计用） */
    private TextView panelInfo(LinearLayout card) {
        TextView tv = new TextView(this);
        tv.setTextSize(12);
        tv.setLineSpacing(0, 1.25f);
        tv.setTextColor(tp(R.attr.cTextMain));
        tv.setPadding(dp(8), dp(6), dp(8), dp(6));
        card.addView(tv);
        return tv;
    }

    /**
     * 存储与缓存（v3.5）：
     * 1) 应用内占用：内置 ffmpeg / 封面缓存 / 日志 / 中转副本
     * 2) 输出目录：总大小、文件数、按大小排前 5
     * 3) 快捷入口：打开输出文件夹、清理封面缓存、刷新
     * 目录遍历全部放后台线程，避免主线程 IO 卡顿。
     */
    private void showStoragePanel() {
        final AlertDialog[] ref = new AlertDialog[1];
        curPanel = PANEL_OTHER;
        LinearLayout root = panelRoot("存储与缓存", "占用统计 / 输出文件 / 快捷入口");
        LinearLayout card = panelCard(root);
        final TextView tvOverview = panelInfo(card);
        tvOverview.setText("正在统计…");
        LinearLayout card2 = panelCard(root);
        final TextView tvFiles = panelInfo(card2);
        tvFiles.setText("正在统计输出文件…");

        LinearLayout row1 = panelRow(card2);
        Button bOpen = panelButton("打开输出文件夹", R.drawable.bg_btn_muted, R.attr.cBtnMutedText);
        bOpen.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openOutputFolder();
            }
        });
        row1.addView(bOpen);
        Button bClean = panelButton("清理封面缓存", R.drawable.bg_btn_muted, R.attr.cBtnMutedText);
        bClean.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                int n = deleteTree(new File(getCacheDir(), COVER_DIR))
                        + deleteTree(new File(getCacheDir(), COVER_DIR_OLD));
                biliCoverCache.evictAll();
                toast("已清理封面缓存 " + n + " 项");
                showStoragePanel();
            }
        });
        row1.addView(bClean);

        refreshStorageAsync(tvOverview, tvFiles);
        panelBack(root, ref, toMore());
        ref[0] = panelShow(root);
    }

    /** 后台统计存储占用并回填两个文本块 */
    private void refreshStorageAsync(final TextView tvOverview, final TextView tvFiles) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                final StringBuilder ov = new StringBuilder();
                final StringBuilder fl = new StringBuilder();
                try {
                    long ffg = ffmpegBin == null ? 0 : ffmpegBin.length();
                    File coverDir = new File(getCacheDir(), COVER_DIR);
                    File coverOld = new File(getCacheDir(), COVER_DIR_OLD);
                    long coverBytes = dirBytes(coverDir) + dirBytes(coverOld);
                    int coverN = countFiles(coverDir) + countFiles(coverOld);
                    long logBytes = dirBytes(new File(logDir()));
                    int logN = countFiles(new File(logDir()));
                    File shared = new File(sharedBinPath());
                    long sharedBytes = shared.isFile() ? shared.length() : 0;
                    // v3.6：旧版在 ffg-data/bin 下留过一份 13MB 的中转副本，需清掉
                    File legacyBin = new File(extFilesDir(), "bin");
                    long legacyBytes = dirBytes(legacyBin);

                    ov.append("数据目录：").append(extFilesDir()).append('\n');
                    ov.append("内置 ffmpeg：").append(human(ffg)).append('\n');
                    ov.append("封面缓存：").append(human(coverBytes))
                            .append("（").append(coverN).append(" 张，已压缩）\n");
                    ov.append("日志：").append(human(logBytes))
                            .append("（").append(logN).append(" 个文件）\n");
                    // v3.6：旧版 ffg-data/bin 中转副本不再自动删，只统计并提示用户自己处理
                    if (legacyBytes > 0) {
                        ov.append("旧版中转副本：").append(human(legacyBytes))
                                .append("（").append(legacyBin.getAbsolutePath())
                                .append("，可手动删除）\n");
                    }
                    ov.append("shell 端 ffmpeg：").append(sharedBytes > 0 ? human(sharedBytes) : "未落位");
                    if (sharedBytes > 0) {
                        ov.append("（/data/local/tmp，重启后自动重建，不占存储空间统计）");
                    }
                    ov.append('\n');
                    // v3.6：属性信息导出的分享副本——只统计，不自动删除（目录里可能也有用户自己放的文件）
                    File infoDir = new File(OUT_DIR, "属性信息");
                    long infoBytes = dirBytes(infoDir);
                    int infoN = countFiles(infoDir);
                    if (infoN > 0) {
                        ov.append("属性信息副本：").append(human(infoBytes))
                                .append("（").append(infoN)
                                .append(" 个，分享时生成，不会自动删除）");
                    }

                    // 输出目录：只统计顶层文件，避免递归进子目录
                    File outDir = new File(OUT_DIR);
                    File[] fs = outDir.listFiles();
                    java.util.List<File> media = new java.util.ArrayList<File>();
                    long outBytes = 0;
                    if (fs != null) {
                        for (File f : fs) {
                            if (!f.isFile()) {
                                continue;
                            }
                            outBytes += f.length();
                            String n = f.getName().toLowerCase(java.util.Locale.US);
                            for (String e : VIDEO_EXT) {
                                if (n.endsWith(e)) {
                                    media.add(f);
                                    break;
                                }
                            }
                        }
                    }
                    fl.append("输出目录：").append(human(outBytes))
                            .append("（视频 ").append(media.size()).append(" 个）\n");
                    java.util.Collections.sort(media, new java.util.Comparator<File>() {
                        @Override
                        public int compare(File a, File b) {
                            return Long.compare(b.length(), a.length());
                        }
                    });
                    if (media.isEmpty()) {
                        fl.append("\n还没有输出文件。");
                    } else {
                        fl.append("\n最大的文件：\n");
                        int n = Math.min(5, media.size());
                        for (int i = 0; i < n; i++) {
                            File f = media.get(i);
                            fl.append(i + 1).append(". ").append(f.getName())
                                    .append("  ").append(human(f.length())).append('\n');
                        }
                        if (media.size() > n) {
                            fl.append("…还有 ").append(media.size() - n).append(" 个，点「打开输出文件夹」查看");
                        }
                    }
                } catch (Throwable t) {
                    ov.append("统计失败：").append(t);
                }
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        tvOverview.setText(ov.toString());
                        tvFiles.setText(fl.toString());
                    }
                });
            }
        }).start();
    }

    /** 目录内所有文件的字节数合计（不递归子目录） */
    private static long dirBytes(File dir) {
        File[] fs = dir.listFiles();
        long n = 0;
        if (fs != null) {
            for (File f : fs) {
                if (f.isFile()) {
                    n += f.length();
                }
            }
        }
        return n;
    }

    /** 目录内文件数（不递归子目录） */
    private static int countFiles(File dir) {
        File[] fs = dir.listFiles();
        return fs == null ? 0 : fs.length;
    }

    /** 外观：浅色/深色一行，跟随系统整行（与第一行等宽），当前项标「（当前）」 */
    private void showThemePicker() {
        final int current = ThemeUtil.getMode(this);
        final AlertDialog[] ref = new AlertDialog[1];
        curPanel = PANEL_OTHER;
        LinearLayout root = panelRoot("外观", "选择后立即生效");
        LinearLayout card = panelCard(root);
        LinearLayout row1 = panelRow(card);
        addThemeButton(row1, ThemeUtil.MODE_LIGHT, "浅色", current);
        addThemeButton(row1, ThemeUtil.MODE_DARK, "深色", current);
        LinearLayout row2 = panelRow(card);
        addThemeButton(row2, ThemeUtil.MODE_SYSTEM, "跟随系统", current);
        panelBack(root, ref, toMore());
        ref[0] = panelShow(root);
    }

    private void addThemeButton(LinearLayout row, final int mode, String name, int current) {
        boolean isCur = mode == current;
        Button b = panelButton(name + (isCur ? "（当前）" : ""),
                isCur ? R.drawable.bg_btn_primary : R.drawable.bg_btn_muted,
                isCur ? R.attr.cBtnPrimaryText : R.attr.cBtnMutedText);
        b.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (mode == ThemeUtil.getMode(MainActivity.this)) {
                    showMorePanel();
                    return;
                }
                ThemeUtil.setMode(MainActivity.this, mode);
                sReopenMoreAfterRecreate = true;
                recreate();
            }
        });
        row.addView(b);
    }

    /** 「关于」（同款面板） */
    private void showAboutMenu() {
        String[] labels = {"开源许可", "复制作者邮箱", "GitHub 仓库", "检查更新"};
        showActionsPanel("关于", "版本 v" + appVersion(), labels, toMore(), new PanelAction() {
            @Override
            public void run(int which) {
                if (which == 0) {
                    // 先在原位淡出面板再打开许可页；返回时 onActivityResult 会重新停在「关于」
                    panelDismiss(new Runnable() {
                        @Override
                        public void run() {
                            showOssNotice();
                        }
                    });
                } else if (which == 1) {
                    copyToClipboard(FEEDBACK_EMAIL);
                    toast("邮箱已复制：" + FEEDBACK_EMAIL);
                } else if (which == 2) {
                    panelDismiss(new Runnable() {
                        @Override
                        public void run() {
                            openUrl(GITHUB_URL);
                        }
                    });
                } else {
                    checkUpdate(true, toAbout());
                }
            }
        });
    }

    /** 「日志与反馈」（同款面板） */
    private void showLogMenu() {
        final AlertDialog[] ref = new AlertDialog[1];
        curPanel = PANEL_OTHER;
        LinearLayout root = panelRoot("日志与反馈", "采集 / 分级 / 打包 / 保留天数 / 清空");
        LinearLayout card = panelCard(root);

        LinearLayout row1 = panelRow(card);
        final Button bLevel = panelButton(
                sCapturing ? "日志分级（锁定：调试）" : "日志分级：" + LOG_LEVEL_NAMES[logLevel],
                R.drawable.bg_btn_muted, R.attr.cBtnMutedText);
        bLevel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (sCapturing) {
                    toast("采集调试信息期间日志固定在「调试」级别");
                    return;
                }
                showLevelPopup(bLevel);
            }
        });
        row1.addView(bLevel);
        Button bCap = panelButton(sCapturing ? "结束采集调试信息" : "采集调试信息",
                R.drawable.bg_btn_muted, R.attr.cBtnMutedText);
        bCap.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (sCapturing) {
                    stopCapture();
                } else {
                    startCapture();
                }
                showLogMenu();
            }
        });
        row1.addView(bCap);

        LinearLayout row2 = panelRow(card);
        Button bPkg = panelButton("打包并反馈", R.drawable.bg_btn_muted, R.attr.cBtnMutedText);
        bPkg.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showPackageDialog();
            }
        });
        row2.addView(bPkg);
        final Button bKeep = panelButton(keepDaysLabel(), R.drawable.bg_btn_muted,
                R.attr.cBtnMutedText);
        bKeep.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showLogKeepPopup(bKeep);
            }
        });
        row2.addView(bKeep);

        LinearLayout row3 = panelRow(card);
        Button bClearConsole = panelButton("清空控制台日志", R.drawable.bg_btn_muted,
                R.attr.cBtnMutedText);
        bClearConsole.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                clearConsole();
                showLogMenu();
            }
        });
        row3.addView(bClearConsole);
        Button bClearAll = panelButton("清空应用日志", R.drawable.bg_btn_danger,
                R.attr.cBtnDangerText);
        bClearAll.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showClearLogsConfirm();
            }
        });
        row3.addView(bClearAll);

        panelBack(root, ref, toMore());
        ref[0] = panelShow(root);
    }

    /** 日志保留标签 */
    private String keepDaysLabel() {
        int d = prefs == null ? 30 : prefs.getInt("log_keep_days", 30);
        return "日志保留：" + (d <= 0 ? "不自动删除" : d + " 天");
    }

    /** 一级内联可选项回调 */
    private interface InlinePick {
        void onPick(int index);
    }

    /**
     * 一级内联可选项：锚在按钮旁的圆角弹层（自绘，风格与应用一致）。
     * items 已含 "✓ " 前缀；宽度自适应，最多 5 项。
     */
    private void showInlineOptions(View anchor, final String[] items, final InlinePick pick) {
        boolean dark = ThemeUtil.isDark(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        android.graphics.drawable.GradientDrawable bg =
                new android.graphics.drawable.GradientDrawable();
        bg.setColor(dark ? 0xFF2C2C2E : 0xFFFFFFFF);
        bg.setCornerRadius(dp(14));
        bg.setStroke(dp(1), dark ? 0x33FFFFFF : 0x14000000);
        box.setBackground(bg);
        int p = dp(6);
        box.setPadding(p, p, p, p);
        final android.widget.PopupWindow pw = new android.widget.PopupWindow(box,
                dp(190), android.view.ViewGroup.LayoutParams.WRAP_CONTENT, true);
        pw.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0x00000000));
        pw.setOutsideTouchable(true);
        pw.setElevation(dp(10));
        for (int i = 0; i < items.length; i++) {
            TextView tv = new TextView(this);
            tv.setText(items[i]);
            tv.setTextSize(13);
            tv.setTextColor(dark ? 0xFFEDEDED : 0xFF202124);
            tv.setPadding(dp(12), dp(10), dp(12), dp(10));
            final int idx = i;
            tv.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    pw.dismiss();
                    pick.onPick(idx);
                }
            });
            box.addView(tv);
        }
        pw.showAsDropDown(anchor, 0, dp(4));
    }

    /** 日志保留天数：一级内联可选项 */
    private void showLogKeepPopup(final View anchor) {
        final int[] opts = {7, 15, 30, 90, 0};
        int cur = prefs == null ? 30 : prefs.getInt("log_keep_days", 30);
        String[] items = new String[opts.length];
        String[] names = {"保留 7 天", "保留 15 天", "保留 30 天", "保留 90 天", "不自动删除"};
        for (int i = 0; i < opts.length; i++) {
            items[i] = (opts[i] == cur ? "✓ " : "") + names[i];
        }
        showInlineOptions(anchor, items, new InlinePick() {
            @Override
            public void onPick(int index) {
                int days = opts[index];
                if (prefs != null) {
                    prefs.edit().putInt("log_keep_days", days).apply();
                }
                cleanupOldLogs();
                toast(days <= 0 ? "日志不再自动删除" : "日志保留 " + days + " 天");
                if (anchor instanceof Button) {
                    ((Button) anchor).setText(keepDaysLabel());
                }
            }
        });
    }

    /** 日志分级：一级内联可选项 */
    private void showLevelPopup(View anchor) {
        String[] items = new String[LOG_LEVEL_NAMES.length];
        for (int i = 0; i < items.length; i++) {
            items[i] = (i == logLevel ? "✓ " : "") + LOG_LEVEL_NAMES[i];
        }
        showInlineOptions(anchor, items, new InlinePick() {
            @Override
            public void onPick(int index) {
                logLevel = index;
                if (prefs != null) {
                    prefs.edit().putInt("log_level", index).apply();
                }
                toast("日志分级：" + LOG_LEVEL_NAMES[index]);
                showLogMenu();
            }
        });
    }

    /** 清空应用日志：二级确认页（清除=红色高对比整行；取消=主题色高对比） */
    private void showClearLogsConfirm() {
        final AlertDialog[] ref = new AlertDialog[1];
        curPanel = PANEL_OTHER;
        LinearLayout root = panelRoot("清空应用日志", "此操作不可恢复");
        LinearLayout card = panelCard(root);
        final TextView info = panelMessage("正在统计日志…");
        card.addView(info);
        new Thread(new Runnable() {
            @Override
            public void run() {
                int n = 0;
                long bytes = 0;
                try {
                    File dir = new File(logDir());
                    File[] fs = dir.listFiles();
                    if (fs != null) {
                        for (File f : fs) {
                            if (f.isFile()) {
                                n++;
                                bytes += f.length();
                            }
                        }
                    }
                } catch (Throwable ignored) {
                }
                final int fn = n;
                final long fb = bytes;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (info.isAttachedToWindow()) {
                            info.setText("将删除日志目录下 " + fn + " 个文件（" + human(fb) + "）："
                                    + "自检、崩溃、采集、运行日志与属性信息。\n\n"
                                    + "输出视频、封面缓存不受影响；清空后不可恢复。");
                        }
                    }
                });
            }
        }).start();

        // 排版稀疏、窗口加高：防止误触
        card.addView(panelGap(dp(18)));
        LinearLayout rowOk = panelRow(card);
        Button bOk = panelButton("清除", R.drawable.bg_btn_danger_hi, R.attr.cBtnPrimaryText);
        bOk.setTextColor(0xFFFFFFFF);   // 红色实心 + 白字，高对比（尺寸沿用统一按钮）
        bOk.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                int n = clearAllAppLogs();
                toast("已清空应用日志（" + n + " 个文件）");
                appendLog("[信息] 已清空应用日志：" + n + " 个文件");
                showLogMenu();
            }
        });
        rowOk.addView(bOk);

        card.addView(panelGap(dp(16)));
        // 底部「取消」：原「返回」位置，换成高对比主题色
        LinearLayout rowCancel = panelRow(root);
        Button bCancel = panelButton("取消", R.drawable.bg_btn_primary, R.attr.cBtnPrimaryText);
        bCancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showLogMenu();
            }
        });
        rowCancel.addView(bCancel);
        ref[0] = panelShow(root);
    }

    /** 清空日志目录下的所有文件与属性信息，返回删除数量 */
    private int clearAllAppLogs() {
        int n = 0;
        try {
            n += deleteTree(new File(logDir()));
            n += deleteTree(new File(infoDir()));
        } catch (Throwable ignored) {
        }
        return n;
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
        b.append("- 控制台日志级别：").append(LOG_LEVEL_NAMES[logLevel]).append('\n');
        b.append("- 调试采集：").append(captureStateText()).append('\n');
        b.append("- 输出目录：").append(OUT_DIR).append('\n');
        b.append("- 时间：").append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
                .format(new Date())).append('\n');
        if (zipName != null) {
            b.append("\n【附件】\n已附带调试包：").append(zipName).append('\n');
            b.append("（若附件未自动带上，可在系统分享面板里选「保存到文件」另存该 zip 再手动附上）\n");
        }
        b.append("\n—— 本邮件由 App「更多 → 日志与反馈 → 直接反馈」生成\n");
        return b.toString();
    }

    /**
     * 直接反馈（一步直达，不走系统分享面板）：
     * - 正文用通用模板 + 自动采集的设备信息 + 用户填写的问题描述（buildFeedbackBody）；
     * - 主题、正文通过 EXTRA_SUBJECT / EXTRA_TEXT / EXTRA_HTML_TEXT 预填；
     * - 调试包 zip 通过 EXTRA_STREAM 作为附件；
     * - 直接指定邮件应用的收信 Activity（如网易邮箱大师 SendToMailActivity），跳过选择器；
     * - 收件人邮箱复制到剪切板（该 Activity 不读 EXTRA_EMAIL，收件人靠粘贴补上）。
     * 找不到邮件应用收信 Activity 时，才退回系统选择器。
     */
    private void sendFeedbackEmail(File zip, String issue) {
        final String subject = "[FFmpeg GUI v" + appVersion() + "] 问题反馈 · "
                + android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL;
        final String body = buildFeedbackBody(issue, zip == null ? null : zip.getName());
        copyToClipboard(FEEDBACK_EMAIL);
        appendLog("[信息] 直接反馈：邮箱 " + FEEDBACK_EMAIL + " 已复制到剪切板"
                + (zip == null ? "" : "，附件 " + zip.getName()));

        if (zip == null || !zip.exists()) {
            toast("邮箱 " + FEEDBACK_EMAIL + " 已复制，请自行填写收件人");
            openEmail(subject, body);
            return;
        }

        Intent i = new Intent(Intent.ACTION_SEND);
        i.setType(ShareProvider.mimeOf(zip.getName()));
        i.putExtra(Intent.EXTRA_EMAIL, new String[]{FEEDBACK_EMAIL});
        i.putExtra(Intent.EXTRA_SUBJECT, subject);
        i.putExtra(Intent.EXTRA_TEXT, body);
        i.putExtra(Intent.EXTRA_HTML_TEXT, feedbackBodyHtml(body));
        i.putExtra(Intent.EXTRA_STREAM, shareUri(zip));
        i.setClipData(ClipData.newRawUri("", shareUri(zip)));
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);

        // 一步直达：直接投递到邮件应用的收信 Activity，不弹系统分享面板
        ComponentName target = findMailSendComponent(i);
        if (target != null) {
            Intent direct = new Intent(i);
            direct.setComponent(target);
            try {
                startActivity(direct);
                appendLog("[信息] 直接反馈：已直达 " + target.flattenToShortString());
                setStatus("已打开邮件：主题、正文、附件已填好 · 邮箱已复制");
                toast("主题、正文模板与设备信息已填好，附件已带上\n收件人邮箱已复制，粘贴到「收件人」即可");
                return;
            } catch (Exception e) {
                appendLog("[警告] 直达邮件应用失败（" + e + "），改用系统选择器");
            }
        }

        // 兜底：系统选择器
        try {
            startActivity(Intent.createChooser(i, "发送调试包给 " + FEEDBACK_EMAIL));
        } catch (Exception e) {
            copyToClipboard(zip.getAbsolutePath());
            toast("打开邮件应用失败，已复制邮箱；调试包路径已记录：" + zip.getName());
            return;
        }
        setStatus("邮箱已复制：" + FEEDBACK_EMAIL + " · 正文模板已填好");
        toast("主题、正文模板与设备信息已填好，附件已带上\n收件人邮箱已复制，粘贴到「收件人」即可");
    }

    /**
     * 找出邮件应用里接收「分享文件」的 Activity，用于一步直达（不弹选择器）。
     *
     * 不针对任何具体应用，通用规则：
     * 1) 先列所有能处理 mailto: 的包（即设备上的邮件应用）；
     * 2) 只有「恰好一个邮件应用」时才考虑直达；装了多个邮件应用时无法替用户决定用哪个，
     *    返回 null 交给系统选择器（用户自己选，且选择器对任何应用都成立）；
     * 3) 在该包里找能接收本次 SEND（带附件）的已导出 Activity 并打分：
     *    同时出现在 mailto 处理列表里的（=收信入口）最高，名字含 SendToMail/Compose 次之，
     *    名字含 Task/FileCenter/Scan/Todo 这类非写信入口的扣分；
     * 4) 最高分足够高且明显领先第二名才直达，否则也退回选择器。
     *
     * 这样网易邮箱大师（SendToMailActivity）、Gmail / QQ 邮箱 / Outlook / 厂商邮件（*ComposeActivity）
     * 等标准实现都能命中；情况不明时退化为系统选择器，不会“点了没反应”。
     */
    private ComponentName findMailSendComponent(Intent sendIntent) {
        try {
            PackageManager pm = getPackageManager();
            Intent mailto = new Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:"));
            List<android.content.pm.ResolveInfo> mailApps =
                    pm.queryIntentActivities(mailto, PackageManager.MATCH_DEFAULT_ONLY);
            List<String> pkgs = new ArrayList<>();
            Set<String> mailtoActivities = new HashSet<>();
            for (android.content.pm.ResolveInfo ri : mailApps) {
                if (ri.activityInfo == null || ri.activityInfo.packageName == null) {
                    continue;
                }
                String p = ri.activityInfo.packageName;
                if (!pkgs.contains(p)) {
                    pkgs.add(p);
                }
                if (ri.activityInfo.name != null) {
                    mailtoActivities.add(p + "/" + ri.activityInfo.name);
                }
            }
            if (pkgs.isEmpty()) {
                appendLog("[调试] 没有找到支持 mailto 的邮件应用，改用系统选择器");
                return null;
            }
            if (pkgs.size() > 1) {
                // 装了多个邮件应用：不替用户挑，交给系统选择器
                appendLog("[调试] 发现多个邮件应用 " + pkgs + "，改用系统选择器");
                return null;
            }
            String pkg = pkgs.get(0);
            List<android.content.pm.ResolveInfo> handlers = pm.queryIntentActivities(sendIntent, 0);
            ComponentName best = null;
            int bestScore = Integer.MIN_VALUE;
            int secondScore = Integer.MIN_VALUE;
            StringBuilder dump = new StringBuilder();
            for (android.content.pm.ResolveInfo ri : handlers) {
                if (ri.activityInfo == null || !pkg.equals(ri.activityInfo.packageName)
                        || !ri.activityInfo.exported) {
                    continue;
                }
                String name = ri.activityInfo.name;
                if (name == null) {
                    continue;
                }
                int score = scoreMailActivity(name);
                if (mailtoActivities.contains(pkg + "/" + name)) {
                    score += 120;
                }
                dump.append(" | ").append(pkg).append('/').append(name).append('=').append(score);
                ComponentName cn = new ComponentName(pkg, name);
                if (score > bestScore) {
                    secondScore = bestScore;
                    bestScore = score;
                    best = cn;
                } else if (score > secondScore) {
                    secondScore = score;
                }
            }
            appendLog("[调试] 邮件分享候选：" + dump);
            boolean confident = best != null && bestScore >= 90
                    && (secondScore == Integer.MIN_VALUE || bestScore - secondScore >= 30);
            appendLog("[调试] 直达判定：" + (best == null ? "无候选"
                    : best.flattenToShortString() + " 最高分=" + bestScore
                    + " 次高=" + (secondScore == Integer.MIN_VALUE ? "-" : String.valueOf(secondScore))
                    + " → " + (confident ? "直达" : "改用系统选择器")));
            return confident ? best : null;
        } catch (Exception e) {
            appendLog("[警告] 查找邮件分享组件失败：" + e);
            return null;
        }
    }

    /** 收信 Activity 打分：写邮件类最高，待办/文件中心/扫描类最低 */
    private static int scoreMailActivity(String name) {
        String n = name.toLowerCase(Locale.US);
        int score = 0;
        if (n.contains("sendtomail")) {
            score += 100;
        }
        if (n.contains("mailcompose") || n.contains("compose")) {
            score += 90;
        }
        if (n.contains("mail")) {
            score += 30;
        }
        if (n.contains("share")) {
            score += 20;
        }
        if (n.contains("sendto")) {
            score += 10;
        }
        if (n.contains("task")) {
            score -= 40;
        }
        if (n.contains("filecenter") || n.contains("scan") || n.contains("todo")
                || n.contains("calendar")) {
            score -= 60;
        }
        return score;
    }

    /** 反馈正文的 HTML 版（部分邮件应用只认 EXTRA_HTML_TEXT），换行转 <br> */
    private String feedbackBodyHtml(String body) {
        StringBuilder b = new StringBuilder();
        b.append("<p>");
        String[] lines = body.split("\n", -1);
        for (int k = 0; k < lines.length; k++) {
            if (k > 0) {
                b.append("<br>");
            }
            String line = lines[k];
            line = line.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
            b.append(line);
        }
        b.append("</p>");
        return b.toString();
    }

    /* ---------- 检查更新（对比 GitHub 最新 Release） ---------- */
    /** 是否正在检查更新（防重复请求） */
    private static boolean sUpdateChecking = false;

    private static final String API_LATEST =
            "https://api.github.com/repos/Synchron0115/ffmpeg-gui-Android/releases/latest";
    private static final String RELEASES_PAGE = GITHUB_URL + "/releases/latest";

    /** 当前版本号：优先 versionName，取不到用 versionCode */
    private String currentVersion() {
        try {
            android.content.pm.PackageInfo p = getPackageManager()
                    .getPackageInfo(getPackageName(), 0);
            if (p.versionName != null && p.versionName.length() > 0) {
                return p.versionName;
            }
            return String.valueOf(p.versionCode);
        } catch (Exception e) {
            return "";
        }
    }

    /** 版本号归一：去掉 v/V 前缀与首尾空白，便于比较 */
    private static String normVer(String v) {
        if (v == null) {
            return "";
        }
        String s = v.trim();
        if (s.startsWith("v") || s.startsWith("V")) {
            s = s.substring(1);
        }
        return s.trim();
    }

    /** 按 . 分段比较版本；a > b 返回正数。只比数字段，非数字段按字符串比 */
    private static int compareVer(String a, String b) {
        String[] x = normVer(a).split("[.\\-_+]");
        String[] y = normVer(b).split("[.\\-_+]");
        int n = Math.max(x.length, y.length);
        for (int i = 0; i < n; i++) {
            String s1 = i < x.length ? x[i] : "0";
            String s2 = i < y.length ? y[i] : "0";
            int r;
            if (s1.matches("\\d+") && s2.matches("\\d+")) {
                long l1 = Long.parseLong(s1);
                long l2 = Long.parseLong(s2);
                r = Long.compare(l1, l2);
            } else {
                r = s1.compareToIgnoreCase(s2);
            }
            if (r != 0) {
                return r;
            }
        }
        return 0;
    }

    /** 取 JSON 里第一个 "key":"value" 的 value（够用即可，不引入 JSON 库） */
    private static String jsonString(String json, String key) {
        if (json == null) {
            return null;
        }
        String needle = "\"" + key + "\":";
        int i = json.indexOf(needle);
        if (i < 0) {
            return null;
        }
        int p = i + needle.length();
        while (p < json.length() && Character.isWhitespace(json.charAt(p))) {
            p++;
        }
        if (p >= json.length() || json.charAt(p) != '"') {
            return null;
        }
        p++;
        StringBuilder b = new StringBuilder();
        while (p < json.length()) {
            char c = json.charAt(p);
            if (c == '\\' && p + 1 < json.length()) {
                char n = json.charAt(p + 1);
                if (n == 'u' && p + 5 < json.length()) {
                    try {
                        b.append((char) Integer.parseInt(json.substring(p + 2, p + 6), 16));
                    } catch (Exception ignored) {
                    }
                    p += 6;
                    continue;
                }
                b.append(n == 'n' ? '\n' : n == 't' ? '\t' : n);
                p += 2;
                continue;
            }
            if (c == '"') {
                break;
            }
            b.append(c);
            p++;
        }
        return b.toString();
    }

    private boolean hasNet() {
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
            if (cm == null) {
                return true;
            }
            NetworkInfo ni = cm.getActiveNetworkInfo();
            return ni != null && ni.isConnected();
        } catch (Exception e) {
            return true;
        }
    }

    /**
     * 检查更新：GET GitHub 最新 Release，比较版本号；
     * 不一致则弹窗，可下载 APK（系统下载器）或打开 Release 页面。
     * silent=true 时（自动检查）只在有新版本或出错时提示。
     */
    private void checkUpdate(final boolean manual, final Runnable backTo) {
        // 防重复：上一次检查还没回来时不再发起，避免日志里成对重复、弹窗叠在一起
        if (sUpdateChecking) {
            if (manual) {
                toast("正在检查更新，请稍候…");
            }
            return;
        }
        sUpdateChecking = true;
        if (manual) {
            toast("正在检查更新…");
            setStatus("正在检查更新…");
        }
        appendLog("[信息] 检查更新：当前 v" + currentVersion());
        new Thread(new Runnable() {
            @Override
            public void run() {
                String json = null;
                String err = null;
                java.net.HttpURLConnection c = null;
                try {
                    java.net.URL u = new java.net.URL(API_LATEST);
                    c = (java.net.HttpURLConnection) u.openConnection();
                    c.setConnectTimeout(8000);
                    c.setReadTimeout(12000);
                    c.setRequestProperty("Accept", "application/vnd.github+json");
                    c.setRequestProperty("User-Agent", "ffmpeg-gui-" + currentVersion());
                    int code = c.getResponseCode();
                    if (code != 200) {
                        err = "HTTP " + code;
                    } else {
                        InputStream in = c.getInputStream();
                        ByteArrayOutputStream bos = new ByteArrayOutputStream();
                        byte[] buf = new byte[8192];
                        int n;
                        while ((n = in.read(buf)) > 0 && bos.size() < 1000000) {
                            bos.write(buf, 0, n);
                        }
                        in.close();
                        json = new String(bos.toByteArray(), "UTF-8");
                    }
                } catch (Exception e) {
                    err = e.getClass().getSimpleName() + ": " + e.getMessage();
                } finally {
                    if (c != null) {
                        try {
                            c.disconnect();
                        } catch (Exception ignored) {
                        }
                    }
                }
                final String j = json;
                final String e = err;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        onUpdateChecked(j, e, manual, backTo);
                    }
                });
            }
        }).start();
    }

    private void onUpdateChecked(String json, String err, boolean manual, final Runnable backTo) {
        sUpdateChecking = false;
        if (isFinishing()) {
            return;
        }
        if (err != null || json == null) {
            appendLog("[警告] 检查更新失败：" + err);
            if (manual) {
                setStatus("检查更新失败");
                final Runnable back = backTo != null ? backTo : toMore();
                showResultPanel("检查更新失败", "网络或接口异常",
                        "无法获取最新版本信息：\n" + err + "\n\n可以手动打开发布页面查看。",
                        new String[]{"打开发布页"}, back, new PanelAction() {
                            @Override
                            public void run(int which) {
                                panelDismiss(new Runnable() {
                                    @Override
                                    public void run() {
                                        openUrl(RELEASES_PAGE);
                                    }
                                });
                            }
                        });
            }
            return;
        }
        final String tag = jsonString(json, "tag_name");
        final String name = jsonString(json, "name");
        final String notes = jsonString(json, "body");
        final String url = jsonString(json, "html_url");
        final long size = apkSizeFrom(json);
        final String dl = apkUrlFrom(json);
        String tmp = tag;
        if (tmp == null || tmp.length() == 0) {
            tmp = name;
        }
        final String latest = tmp;
        String cur = currentVersion();
        int cmp = compareVer(latest, cur);
        appendLog("[信息] 检查更新：最新 " + latest + "，当前 " + cur + "，比较 " + cmp);
        if (cmp <= 0) {
            if (manual) {
                setStatus("已是最新版本 v" + cur);
                final Runnable back = backTo != null ? backTo : toMore();
                showResultPanel("已是最新版本", null,
                        "当前版本：v" + cur + "\n最新版本："
                                + (latest == null ? "未知" : latest),
                        new String[0], back, new PanelAction() {
                            @Override
                            public void run(int which) {
                            }
                        });
            }
            return;
        }
        setStatus("发现新版本 " + latest);
        StringBuilder msg = new StringBuilder();
        msg.append("当前版本：v").append(cur).append('\n');
        msg.append("最新版本：").append(latest);
        if (size > 0) {
            msg.append("（").append(size / 1024 / 1024).append(" MB）");
        }
        msg.append("\n\n");
        String plain = mdToPlain(notes, 400);
        if (plain.length() > 0) {
            msg.append("更新内容：\n").append(plain);
        } else {
            msg.append("是否现在下载安装？");
        }
        final Runnable back = backTo != null ? backTo : toMore();
        java.util.ArrayList<String> btns = new java.util.ArrayList<>();
        if (dl != null) {
            btns.add("下载更新");
        }
        if (url != null) {
            btns.add("打开发布页");
        }
        showResultPanel("发现新版本 " + latest,
                "当前 v" + cur + " → 最新 " + (latest == null ? "?" : latest),
                msg.toString(), btns.toArray(new String[0]), back,
                new PanelAction() {
                    @Override
                    public void run(int which) {
                        boolean hasDownload = dl != null;
                        if (hasDownload && which == 0) {
                            downloadUpdate(dl, latest, back);
                        } else {
                            panelDismiss(new Runnable() {
                                @Override
                                public void run() {
                                    openUrl(url != null ? url : RELEASES_PAGE);
                                }
                            });
                        }
                    }
                });
    }

    /** 把 Release 说明里的 Markdown 标记去掉，只留纯文本，供弹窗显示 */
    private static String mdToPlain(String md, int limit) {
        if (md == null) {
            return "";
        }
        String t = md.replace("\r\n", "\n");
        // 图片 / 链接：[文字](地址) -> 文字
        t = t.replaceAll("!?\\[([^\\]]*)\\]\\([^)]*\\)", "$1");
        // 行内代码与粗斜体
        t = t.replace("`", "");
        t = t.replace("**", "");
        t = t.replace("__", "");
        // 标题、引用、列表符号、水平线
        t = t.replaceAll("(?m)^\\s{0,3}#{1,6}\\s*", "");
        t = t.replaceAll("(?m)^\\s*>\\s?", "");
        t = t.replaceAll("(?m)^\\s*[-*+]\\s+", "· ");
        t = t.replaceAll("(?m)^\\s*-{3,}\\s*$", "");
        // 压缩多余空行
        t = t.replaceAll("\\n{3,}", "\n\n").trim();
        if (t.length() > limit) {
            t = t.substring(0, limit) + "…";
        }
        return t;
    }

    /**
     * 从 Release JSON 的 assets 里取出第一个 APK 资产对象（含 .apk 且有 browser_download_url）。
     * 资产对象内部还有嵌套的 {} 与 []（uploader 等），按括号配平截取每个顶层对象。
     */
    private static String findApkAsset(String json) {
        if (json == null) {
            return null;
        }
        int ai = json.indexOf("\"assets\":");
        if (ai < 0) {
            return null;
        }
        int i = ai;
        while (true) {
            i = json.indexOf("{", i + 1);
            if (i < 0) {
                return null;
            }
            int depth = 0;
            boolean inStr = false;
            int end = -1;
            for (int k = i; k < json.length(); k++) {
                char c = json.charAt(k);
                if (inStr) {
                    if (c == '\\') {
                        k++;
                    } else if (c == '"') {
                        inStr = false;
                    }
                    continue;
                }
                if (c == '"') {
                    inStr = true;
                } else if (c == '{') {
                    depth++;
                } else if (c == '}') {
                    depth--;
                    if (depth == 0) {
                        end = k;
                        break;
                    }
                }
            }
            if (end < 0) {
                return null;
            }
            String obj = json.substring(i, end + 1);
            if (obj.contains(".apk") && obj.contains("browser_download_url")) {
                return obj;
            }
            i = end;
        }
    }

    /** Release 里第一个 APK 的下载地址，没有则 null */
    private static String apkUrlFrom(String json) {
        String obj = findApkAsset(json);
        if (obj == null) {
            return null;
        }
        String u = jsonString(obj, "browser_download_url");
        return (u != null && u.contains(".apk")) ? u : null;
    }

    /** Release 里第一个 APK 的体积（字节，粗略用于提示），取不到返回 -1 */
    private static long apkSizeFrom(String json) {
        String obj = findApkAsset(json);
        if (obj == null) {
            return -1;
        }
        int s = obj.indexOf("\"size\":");
        if (s < 0) {
            return -1;
        }
        int q = s + "\"size\":".length();
        while (q < obj.length() && Character.isWhitespace(obj.charAt(q))) {
            q++;
        }
        int e = q;
        while (e < obj.length() && "0123456789".indexOf(obj.charAt(e)) >= 0) {
            e++;
        }
        if (e == q) {
            return -1;
        }
        try {
            return Long.parseLong(obj.substring(q, e));
        } catch (Exception ignored) {
            return -1;
        }
    }

    /** 用系统下载器下载 APK 到 下载 目录，完成后用户从通知栏点开安装 */
    private void downloadUpdate(String url, String ver, final Runnable backTo) {
        try {
            File dir = new File("/sdcard/Download");
            if (!dir.exists()) {
                dir.mkdirs();
            }
            // 版本号来自 Release 标签，可能带 / 等路径字符；只允许安全字符，避免写到 Download 子目录
            String fileName = "ffmpeg-gui-" + normVer(ver).replaceAll("[^A-Za-z0-9._-]", "_") + ".apk";
            DownloadManager dm = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
            if (dm == null) {
                openUrl(url);
                return;
            }
            DownloadManager.Request r = new DownloadManager.Request(Uri.parse(url));
            r.setTitle("FFmpeg GUI " + ver);
            r.setDescription("正在下载更新…");
            r.setMimeType("application/vnd.android.package-archive");
            r.setAllowedOverMetered(true);
            r.setNotificationVisibility(
                    DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            r.setDestinationInExternalPublicDir("Download", fileName);
            long id = dm.enqueue(r);
            appendLog("[信息] 开始下载更新：" + url + " -> Download/" + fileName + "（id=" + id + "）");
            setStatus("正在下载 " + fileName);
            final Runnable back = backTo != null ? backTo : toMore();
            showResultPanel("开始下载", fileName,
                    "正在下载到 Download/" + fileName
                            + "\n下载完成后点通知栏里的条目即可安装。",
                    new String[]{"打开下载目录"}, back, new PanelAction() {
                        @Override
                        public void run(int which) {
                            panelDismiss(new Runnable() {
                                @Override
                                public void run() {
                                    openFolder(new File("/sdcard/Download"));
                                }
                            });
                        }
                    });
        } catch (Exception e) {
            appendLog("[错误] 下载更新失败：" + e);
            toast("下载失败：" + e.getMessage());
            openUrl(url);
        }
    }

    /** 开源许可与第三方声明：内置在 APK assets/licenses 中，GPL 分发要求可随时查阅 */
    private void showOssNotice() {
        curPanel = PANEL_OTHER;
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
            sReopenAboutOnResume = true;
            try {
                startActivityForResult(i, REQ_OSS);
            } catch (Exception e2) {
                // 没跳出去就别留「返回后重开关于」的标记，否则下次任何返回都会误弹
                sReopenAboutOnResume = false;
                throw e2;
            }
        } catch (Exception e) {
            toast("读取开源许可失败：" + e);
        }
    }

    private void showLevelPicker() {
        if (sCapturing) {
            toast("采集期间日志级别锁定为「调试」，结束采集后自动恢复");
            showLogMenu();
            return;
        }
        String[] labels = new String[LOG_LEVEL_NAMES.length];
        for (int i = 0; i < labels.length; i++) {
            labels[i] = (i == logLevel ? "✓ " : "") + LOG_LEVEL_NAMES[i];
        }
        showActionsPanel("日志分级", "当前：" + LOG_LEVEL_NAMES[logLevel], labels, toLog(), new PanelAction() {
            @Override
            public void run(int which) {
                setLogLevel(which);
                if (sCapturing) {
                    // 采集期间锁定：本次修改不会生效，返回上一级
                    showLogMenu();
                } else {
                    // 正常修改：沿用关闭操作，直接收起面板
                    panelDismiss(null);
                }
            }
        });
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
        appendLog("复现完成后，点「更多 → 日志与反馈 → 结束采集调试信息」");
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
            appendLog("可点「更多 → 日志与反馈 → 打包并反馈」打包反馈");
        }
        setStatus("采集已结束（日志级别：" + LOG_LEVEL_NAMES[logLevel] + "）");
        toast(f != null ? "采集已结束，已保存到 " + f.getAbsolutePath() : "采集已结束");
    }

    private File saveCapture() {
        try {
            File d = new File(logDir());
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
        final AlertDialog[] ref = new AlertDialog[1];
        curPanel = PANEL_OTHER;
        LinearLayout root = panelRoot("打包并反馈", "可写下问题描述，打包后一并发送");
        LinearLayout card = panelCard(root);
        card.addView(panelMessage("将打包：控制台日志、自检日志、执行日志、属性信息、"
                + "最近 1 小时内的采集日志、设备信息（文件名转成英文）"));
        final EditText et = new EditText(this);
        et.setHint("请简单描述遇到的问题（可选）\n例如：点属性信息没反应；打开输出文件夹弹选择器");
        et.setMinLines(3);
        et.setMaxLines(6);
        et.setTextSize(12);
        et.setTextColor(tp(R.attr.cTextMain));
        et.setHintTextColor(tp(R.attr.cHint));
        et.setBackgroundResource(R.drawable.bg_edit);
        et.setPadding(dp(10), dp(8), dp(10), dp(8));
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        elp.setMargins(dp(8), dp(4), dp(8), dp(4));
        et.setLayoutParams(elp);
        card.addView(et);

        LinearLayout row = panelRow(card);
        Button ok = panelButton("打包", R.drawable.bg_btn_primary, R.attr.cBtnPrimaryText);
        ok.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                doPackage(et.getText().toString().trim());
            }
        });
        row.addView(ok);
        Button cancel = panelButton("返回", R.drawable.bg_btn_muted, R.attr.cBtnMutedText, FLASH_TEXT);
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showLogMenu();
            }
        });
        row.addView(cancel);

        ref[0] = panelShow(root);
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
                            // v3.7：不再弹「打包完成」面板——包已经生成好了，
                            // 弹窗只是把用户挡在中间又让他多点一次；日志里记一行足够。
                            setStatus("调试信息已打包，正在分享…");
                            appendLog("[信息] 调试包已生成：" + zip.getAbsolutePath());
                            // 直接进入分享面板，用户选「邮件」就会带上 zip 作为附件
                            shareFile(zip);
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

    /** 生成调试包 zip：中文文件名/路径统一译成英文；放 App 私有缓存，只通过 content:// 授权外发 */
    private File buildDebugZip(String issue) throws Exception {
        File dir = new File(getCacheDir(), "export");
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
            readme.append("  self-test.log    - built-in ffmpeg self test\n");
            readme.append("  capture.log      - recent debug capture record (within 1 hour)\n");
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
            dev.append("capture: ").append(captureState()).append('\n');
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

            File cap = associatedCaptureFile();
            if (cap != null && cap.exists()) {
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

            File of = new File(logDir(), "打开文件夹.log");
            if (of.exists()) {
                putEntry(zos, "open-folder.log", translateLog(readText(of, 300000)));
            }

            File selfLog = new File(logDir(), "self-test.log");
            if (selfLog.exists()) {
                putEntry(zos, "self-test.log", translateLog(readText(selfLog, 100000)));
            }

            putEntry(zos, "runlogs/README.txt", "latest run logs (max 5, each <=200KB)\n");
            File[] logs = new File(logDir()).listFiles();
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
                    if (name.startsWith("采集_") || name.equals("打开文件夹.log")
                            || name.equals("self-test.log")) {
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
            File[] infos = new File(infoDir()).listFiles();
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

    /** 采集记录有效期：超过 1 小时的采集不随本次反馈关联 */
    private static final long CAPTURE_MAX_AGE_MS = 60L * 60L * 1000L;

    /**
     * 与本次反馈关联的采集日志：只认 1 小时内的记录。
     * 正在采集时返回当前采集文件；否则取最近一份，且必须是 1 小时内写的。
     */
    private File associatedCaptureFile() {
        if (sCaptureId != null) {
            File f = new File(logDir(), "采集_" + sCaptureId + ".log");
            if (f.exists()) {
                return f;
            }
        }
        File latest = latestCaptureFile();
        if (latest == null) {
            return null;
        }
        long age = System.currentTimeMillis() - latest.lastModified();
        return (age >= 0 && age <= CAPTURE_MAX_AGE_MS) ? latest : null;
    }

    /** 采集状态：running=正在采集 / ended=本次有采集记录 / stale=只有过期采集 / none=从未采集 */
    private String captureState() {
        if (sCapturing) {
            return "running";
        }
        if (associatedCaptureFile() != null) {
            return "ended";
        }
        return latestCaptureFile() != null ? "stale" : "none";
    }

    /** 采集记录距今多久（用于提示过期） */
    private String captureAgeText() {
        File latest = latestCaptureFile();
        if (latest == null) {
            return "-";
        }
        long age = System.currentTimeMillis() - latest.lastModified();
        if (age < 0) {
            age = 0;
        }
        long min = age / 60000L;
        if (min < 60) {
            return min + " 分钟前";
        }
        long hour = min / 60;
        if (hour < 24) {
            return hour + " 小时前";
        }
        return (hour / 24) + " 天前";
    }

    /** 反馈邮件里的采集状态文案（说人话，不用术语） */
    private String captureStateText() {
        String st = captureState();
        if ("running".equals(st)) {
            return "已开启（记录中，ID " + (sCaptureId == null ? "-" : sCaptureId) + "）";
        }
        if ("ended".equals(st)) {
            File cap = associatedCaptureFile();
            String id = cap == null ? (sCaptureId == null ? "(见附件 capture.log)" : sCaptureId)
                    : cap.getName().replace("采集_", "").replace(".log", "");
            return "本次有采集记录（ID " + id + "，操作步骤已写入附件的 capture.log）";
        }
        if ("stale".equals(st)) {
            return "未开启（上次采集是 " + captureAgeText()
                    + "，超过 1 小时不再关联本次反馈；如需详细日志请重新点「采集调试信息」）";
        }
        return "未开启（如需更详细的日志，请先点「日志与反馈 → 采集调试信息」再复现问题）";
    }

    /** 最近一次采集日志文件（按修改时间），没有返回 null */
    private File latestCaptureFile() {
        File[] fs = new File(logDir()).listFiles();
        File best = null;
        if (fs != null) {
            for (File f : fs) {
                if (!f.isFile() || !f.getName().startsWith("采集_") || !f.getName().endsWith(".log")) {
                    continue;
                }
                if (best == null || f.lastModified() > best.lastModified()) {
                    best = f;
                }
            }
        }
        return best;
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
        s = s.replace("\\", "_");
        // 安全：zip 条目名里出现 / 或 : 会在 Windows 解压时变成路径（zip slip）
        s = s.replace("/", "_").replace(":", "_");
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

    /**
     * 只写日志文件、不刷控制台（v3.7）。
     * 用于「明细太长、但又需要留证」的输出（如逐条残损项），控制台保持清爽。
     * 仍进入采集缓冲，反馈包里能看到。
     */
    private void appendLogDetail(String text) {
        if (text == null || text.length() == 0) {
            return;
        }
        for (String line : text.split("\n")) {
            if (line.length() == 0) {
                continue;
            }
            captureLine(line);
            if (logWriter != null) {
                try {
                    logWriter.write(line + "\n");
                } catch (Exception ignored) {
                }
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
                // v3.7：是否跟随只由「自动跟随模式」决定，不再用「上一次是否在底部」去猜。
                // 用户一旦用手指碰过控制台，logFollow 就已经是 false，这里绝不会把视图顶走。
                final boolean follow = logFollow && !logTouching;
                // v3.6：控制台是整段重绘的（每次都要重新测量排版 30KB 文本）。
                // 用「上次已渲染的内容」做前缀判断：只有内容是纯追加时才走增量，
                // 命中的情况占绝大多数（日志就是不断往下追加），低端机滑动明显更顺。
                final CharSequence cur = tvLog.getText();
                final String curStr = cur == null ? "" : cur.toString();
                if (text.startsWith(curStr) && text.length() > curStr.length()) {
                    tvLog.append(text.substring(curStr.length()));
                } else if (!text.equals(curStr)) {
                    tvLog.setText(text);   // 缓冲被截断/清空过，只能整体重设
                }
                if (follow) {
                    if (btnNewLog != null) {
                        btnNewLog.setVisibility(View.GONE);
                    }
                    scrollLogToBottom();
                } else if (btnNewLog != null) {
                    btnNewLog.setVisibility(View.VISIBLE);
                }
                // 排版完成后再记录一次真实位置，作为下一次追加的判断依据
                tvLog.post(new Runnable() {
                    @Override
                    public void run() {
                        logWasAtBottom = isConsoleAtBottom();
                    }
                });
            }
        });
    }

    /** 控制台当前是否停在底部（留一点像素容差，避免排版误差导致误判） */
    private boolean isConsoleAtBottom() {
        ScrollView sv = svLog;
        if (sv == null || sv.getChildCount() == 0) {
            return true;
        }
        View child = sv.getChildAt(0);
        if (child == null) {
            return true;
        }
        int gap = child.getBottom() - (sv.getScrollY() + sv.getHeight());
        return gap <= (int) (8 * getResources().getDisplayMetrics().density);
    }

    /**
     * 滚到底。只在「处于底部」时由调用方触发；
     * 用等下一帧再滚的方式，确保 TextView 已经按新文本重新排版，滚到的是最新底部。
     */
    private void scrollLogToBottom() {
        final ScrollView sv = svLog;
        if (sv == null) {
            return;
        }
        logAutoScrolling = true;
        sv.post(new Runnable() {
            @Override
            public void run() {
                // 若这一帧之间用户已经按下控制台，就别再抢滚动：只由用户决定
                if (!logTouching) {
                    sv.fullScroll(View.FOCUS_DOWN);
                }
                // 滚完再放开：这一帧里由 fullScroll 引起的 onScrollChange 不算用户操作
                sv.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        logAutoScrolling = false;
                    }
                }, 32);
            }
        });
    }

    /** 进入自动跟随（「过度滚底」或点「看最新」） */
    private void enterLogFollow() {
        logFollow = true;
        if (btnNewLog != null && btnNewLog.getVisibility() == View.VISIBLE) {
            btnNewLog.setVisibility(View.GONE);
        }
        scrollLogToBottom();
    }

    /**
     * 退出自动跟随。fromTouch=true 表示用户手势打断：
     * 此时要保证控制台停在用户看到的位置，不再被程序顶走。
     */
    private void exitLogFollow(boolean fromTouch) {
        logFollow = false;
        if (btnNewLog != null) {
            btnNewLog.setVisibility(View.VISIBLE);
        }
    }

    private void setStatus(String s) {
        tvStatus.setText(s);
    }

    /** 小弹窗（Toast）：左侧 App 图标 + 文本，与大弹窗区分 */
    private void toast(String s) {
        try {
            LinearLayout v = new LinearLayout(this);
            v.setOrientation(LinearLayout.HORIZONTAL);
            v.setGravity(android.view.Gravity.CENTER_VERTICAL);
            int pad = dp(12);
            v.setPadding(pad, dp(9), dp(14), dp(9));
            android.graphics.drawable.GradientDrawable bg =
                    new android.graphics.drawable.GradientDrawable();
            boolean dark = ThemeUtil.isDark(this);
            // 浅色圆角矩形（不是胶囊），深浅跟随「外观」设置；略微半透明
            bg.setColor(dark ? 0xE62C2C2E : 0xF2FFFFFF);
            bg.setCornerRadius(dp(12));
            bg.setStroke(dp(1), dark ? 0x33FFFFFF : 0x14000000);
            v.setBackground(bg);
            ImageView icon = new ImageView(this);
            icon.setImageResource(R.mipmap.ic_launcher_round);
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(22), dp(22));
            ilp.setMargins(0, 0, dp(9), 0);
            icon.setLayoutParams(ilp);
            v.addView(icon);
            TextView tv = new TextView(this);
            tv.setText(s);
            tv.setTextSize(15);
            tv.setTextColor(ThemeUtil.isDark(this) ? 0xFFFFFFFF : 0xFF202124);
            v.addView(tv);
            Toast t = new Toast(this);
            t.setDuration(Toast.LENGTH_SHORT);
            t.setView(v);
            // 位置：屏幕下 1/4 处（75% 高度），水平居中
            android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
            t.setGravity(android.view.Gravity.TOP | android.view.Gravity.CENTER_HORIZONTAL,
                    0, (int) (dm.heightPixels * 0.75f));
            t.show();
        } catch (Throwable t) {
            Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
        }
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
        stopBiliPreview();
        Process p = curProcess;
        if (p != null) {
            p.destroy();
        }
    }
}
