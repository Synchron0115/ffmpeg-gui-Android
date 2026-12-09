package com.gui_ffmpeg.synchron;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;

public class WebActivity extends Activity {

    private static final int REQ_PICK = 300;
    /** 与 MainActivity 一致：content:// 复制上限，防恶意 provider 写爆缓存 */
    private static final long MAX_COPY_BYTES = 8L * 1024 * 1024 * 1024;
    private WebView web;
    private String pendingTag = null;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeUtil.apply(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_web);
        web = (WebView) findViewById(R.id.webView);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setAllowFileAccess(true);
        s.setDomStorageEnabled(true);
        web.addJavascriptInterface(new JsBridge(), "Android");
        web.loadUrl("file:///android_asset/commands.html?theme=" + (ThemeUtil.isDark(this) ? "dark" : "light"));
        // 首页已选好文件时，页面里的卡片也把 {输入} 换成真实路径（与首页保持一致）
        web.setWebViewClient(new android.webkit.WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                String p = MainActivity.currentSelectedPath();
                if (p != null && p.length() > 0) {
                    // 用 JSONArray 转义路径里的引号/反斜杠，避免拼进 JS 时断句
                    String js = "window.applyPickedPath && window.applyPickedPath("
                            + org.json.JSONObject.quote(p) + ");";
                    view.evaluateJavascript(js, null);
                }
            }
        });
    }

    private class JsBridge {
        @JavascriptInterface
        public void pickFile(String tag) {
            pendingTag = tag;
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                    i.addCategory(Intent.CATEGORY_OPENABLE);
                    i.setType("*/*");
                    startActivityForResult(i, REQ_PICK);
                }
            });
        }

        @JavascriptInterface
        public void copyText(String t) {
            final String text = t;
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                    if (cm != null) {
                        cm.setPrimaryClip(ClipData.newPlainText("ffmpeg", text));
                    }
                }
            });
        }

        @JavascriptInterface
        public void exec(final String cmd) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    // 安全：命令走进程内静态字段传递，不放进 Intent（防止其他应用伪造 Intent 注入命令）
                    MainActivity.queueRunCommand(cmd);
                    Intent i = new Intent(WebActivity.this, MainActivity.class);
                    i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                    startActivity(i);
                }
            });
        }

        /**
         * 「填入」：未选文件时点执行按钮，走这里。
         * 不执行命令，只把命令文本送进首页「完整命令」输入框，用户回首页后可先选文件再执行。
         * 与 exec 一样走进程内静态字段，防止外部 Intent 注入。
         */
        @JavascriptInterface
        public void fillToHome(final String cmd) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    MainActivity.queueFillCommand(cmd);
                    Intent i = new Intent(WebActivity.this, MainActivity.class);
                    i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                    startActivity(i);
                }
            });
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_PICK && resultCode == RESULT_OK && data != null && data.getData() != null) {
            final String tag = pendingTag;
            final String path = resolve(data.getData());
            pendingTag = null;
            if (tag != null && path != null) {
                uiPost(new Runnable() {
                    @Override
                    public void run() {
                        // 安全：路径进入 shell 模板，必须先按 shell 单引号规则转义，
                        // 否则文件名含 ; $( ) ` 等字符会在 App 身份下执行任意命令（红队审计项）
                        String safe = "'" + path.replace("'", "'\\''") + "'";
                        String js = "window.onFilePicked(" + JSONObject.quote(tag) + ","
                                + JSONObject.quote(safe) + ")";
                        web.evaluateJavascript(js, null);
                    }
                });
            }
        }
    }

    private void uiPost(Runnable r) {
        runOnUiThread(r);
    }

    private String resolve(Uri uri) {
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
            name = name.replace('/', '_').replace('\\', '_');
            if (name.length() > 120) {
                name = name.substring(name.length() - 120);
            }
            File dst = new File(getCacheDir(), System.currentTimeMillis() + "_" + name);
            InputStream in = getContentResolver().openInputStream(uri);
            if (in == null) {
                return null;
            }
            OutputStream out = new FileOutputStream(dst);
            byte[] buf = new byte[65536];
            int n;
            long total = 0;
            while ((n = in.read(buf)) > 0) {
                total += n;
                // 上限：恶意 ContentProvider 可能无限输出，复制前挡住 DoS
                if (total > MAX_COPY_BYTES) {
                    out.close();
                    in.close();
                    dst.delete();
                    return null;
                }
                out.write(buf, 0, n);
            }
            out.close();
            in.close();
            return dst.getAbsolutePath();
        } catch (Exception e) {
            return null;
        }
    }

    @Override
    public void onBackPressed() {
        if (web != null && web.canGoBack()) {
            web.goBack();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onDestroy() {
        if (web != null) {
            web.destroy();
        }
        super.onDestroy();
    }
}
