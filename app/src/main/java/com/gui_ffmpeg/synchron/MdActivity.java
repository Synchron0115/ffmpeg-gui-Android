package com.gui_ffmpeg.synchron;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;

/** 内置 Markdown 阅读器：把生成的 md / 声明文件渲染成 HTML 显示
 *  v3.1：补上表格、链接、行内代码、水平线、引用与有序列表的渲染，外部链接交给浏览器/邮件应用打开。 */
public class MdActivity extends Activity {

    private WebView web;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeUtil.apply(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_md);
        web = (WebView) findViewById(R.id.mdWeb);

        Intent it = getIntent();
        String path = it.getStringExtra("md_file");
        String title = it.getStringExtra("title");
        boolean dark = it.getBooleanExtra("dark", ThemeUtil.isDark(this));

        String md = "";
        if (path != null) {
            md = readFile(new File(path));
        }
        if (title == null || title.length() == 0) {
            title = path != null ? new File(path).getName() : "Markdown";
        }
        setTitle(title);

        web.setBackgroundColor(dark ? 0xFF0A0E14 : 0xFFF4F7FA);
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return openExternal(request.getUrl());
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                return openExternal(Uri.parse(url));
            }
        });
        String html = mdToHtml(md, dark);
        web.loadDataWithBaseURL(null, html, "text/html", "utf-8", null);
    }

    private boolean openExternal(Uri uri) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, uri));
        } catch (Exception ignored) {
        }
        return true;
    }

    private String readFile(File f) {
        StringBuilder sb = new StringBuilder();
        try {
            BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(f), "UTF-8"));
            String line;
            while ((line = r.readLine()) != null) {
                sb.append(line).append('\n');
            }
            r.close();
        } catch (Exception e) {
            sb.append("读取失败: ").append(e);
        }
        return sb.toString();
    }

    private static String escapeHtml(String s) {
        return s.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                // 安全：链接会拼进 href="..."，引号必须转义，否则可跳出属性注入标签
                .replace("\"", "&quot;")
                .replace("'", "&#39;");
    }

    /** 行内元素：行内代码 → 链接 → 粗体 → 裸链接 */
    private static String inline(String s) {
        String t = escapeHtml(s);
        t = t.replaceAll("`([^`]+)`", "<code>$1</code>");
        t = t.replaceAll("\\[([^\\]]+)\\]\\((https?://[^)\\s]+|mailto:[^)\\s]+)\\)",
                "<a href=\"$2\">$1</a>");
        // 相对路径链接（如 [LICENSE](LICENSE)）降级为纯文本，避免露出括号语法
        t = t.replaceAll("\\[([^\\]]+)\\]\\([^)]*\\)", "$1");
        t = t.replaceAll("\\*\\*(.+?)\\*\\*", "<b>$1</b>");
        t = t.replaceAll("(?<![\\w\"=>])(https?://[^\\s<>\"，。；）)]+)",
                "<a href=\"$1\">$1</a>");
        return t;
    }

    private static boolean isTableSeparator(String t) {
        if (!t.startsWith("|")) {
            return false;
        }
        String core = t.replace("|", "").replace(":", "").replace("-", "").replace(" ", "");
        return core.isEmpty();
    }

    private static List<String> splitCells(String line) {
        String t = line.trim();
        if (t.startsWith("|")) {
            t = t.substring(1);
        }
        if (t.endsWith("|")) {
            t = t.substring(0, t.length() - 1);
        }
        List<String> cells = new ArrayList<String>();
        for (String c : t.split("\\|", -1)) {
            cells.add(c.trim());
        }
        return cells;
    }

    private static String mdToHtml(String md, boolean dark) {
        String bg = dark ? "#0A0E14" : "#F4F7FA";
        String fg = dark ? "#E6EEF6" : "#0F172A";
        String card = dark ? "#121A24" : "#FFFFFF";
        String codeBg = dark ? "#080B10" : "#EEF2F6";
        String codeFg = dark ? "#7DD3FC" : "#0E7490";
        String head = dark ? "#22D3EE" : "#0891B2";
        String h2c = dark ? "#2DD4BF" : "#0D9488";
        String border = dark ? "#223141" : "#DFE7EF";
        String sub = dark ? "#8FA3B8" : "#64748B";
        String linkc = dark ? "#22D3EE" : "#0891B2";

        StringBuilder h = new StringBuilder();
        h.append("<!DOCTYPE html><html><head><meta charset=\"utf-8\">")
                .append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">")
                .append("<style>")
                .append("body{background:").append(bg).append(";color:").append(fg)
                .append(";font-family:-apple-system,sans-serif;padding:14px;line-height:1.7;font-size:15px;word-break:break-word;}")
                .append("h1{color:").append(head).append(";font-size:21px;margin:6px 0 12px;}")
                .append("h2{color:").append(h2c).append(";font-size:17px;margin:20px 0 8px;padding-bottom:4px;border-bottom:1px solid ").append(border).append(";}")
                .append("h3{font-size:15px;margin:14px 0 6px;}")
                .append("h4{font-size:14px;margin:12px 0 4px;color:").append(sub).append(";}")
                .append("p{margin:6px 0;}")
                .append("a{color:").append(linkc).append(";text-decoration:none;}")
                .append("pre{background:").append(codeBg).append(";color:").append(codeFg)
                .append(";padding:10px;border-radius:8px;overflow-x:auto;font-size:12px;line-height:1.5;white-space:pre-wrap;word-break:break-all;}")
                .append("code{background:").append(codeBg).append(";color:").append(codeFg)
                .append(";padding:1px 5px;border-radius:4px;font-size:13px;font-family:monospace;}")
                .append("pre code{background:transparent;padding:0;font-size:12px;}")
                .append("table{border-collapse:collapse;width:100%;margin:10px 0;font-size:13px;display:block;overflow-x:auto;}")
                .append("th,td{border:1px solid ").append(border).append(";padding:6px 8px;text-align:left;vertical-align:top;}")
                .append("th{background:").append(card).append(";color:").append(head).append(";white-space:nowrap;}")
                .append("tr:nth-child(even) td{background:").append(dark ? "#0E1620" : "#F8FAFC").append(";}")
                .append("blockquote{margin:8px 0;padding:6px 12px;border-left:3px solid ").append(head)
                .append(";color:").append(sub).append(";background:").append(card).append(";border-radius:0 8px 8px 0;}")
                .append("ul,ol{margin:6px 0 6px 20px;padding:0;}")
                .append("li{margin:3px 0;}")
                .append("hr{border:none;border-top:1px solid ").append(border).append(";margin:16px 0;}")
                .append("</style></head><body>");

        String[] lines = md.split("\n", -1);
        boolean inCode = false;
        List<String> para = new ArrayList<String>();
        List<String> list = new ArrayList<String>();
        boolean ordered = false;

        for (int i = 0; i < lines.length; i++) {
            String raw = lines[i];
            String t = raw.trim();

            // 代码块
            if (t.startsWith("```")) {
                flushPara(h, para);
                flushList(h, list, ordered);
                if (inCode) {
                    h.append("</code></pre>");
                    inCode = false;
                } else {
                    h.append("<pre><code>");
                    inCode = true;
                }
                continue;
            }
            if (inCode) {
                h.append(escapeHtml(raw)).append("\n");
                continue;
            }
            if (t.isEmpty()) {
                flushPara(h, para);
                flushList(h, list, ordered);
                continue;
            }
            // 表格：| a | b |  +  |---|---|
            if (t.startsWith("|") && i + 1 < lines.length
                    && isTableSeparator(lines[i + 1].trim())) {
                flushPara(h, para);
                flushList(h, list, ordered);
                List<String> headCells = splitCells(t);
                h.append("<table><thead><tr>");
                for (String c : headCells) {
                    h.append("<th>").append(inline(c)).append("</th>");
                }
                h.append("</tr></thead><tbody>");
                i += 1; // 跳过分隔行
                while (i + 1 < lines.length && lines[i + 1].trim().startsWith("|")) {
                    i += 1;
                    List<String> cells = splitCells(lines[i].trim());
                    h.append("<tr>");
                    for (String c : cells) {
                        h.append("<td>").append(inline(c)).append("</td>");
                    }
                    h.append("</tr>");
                }
                h.append("</tbody></table>");
                continue;
            }
            // 标题
            if (t.startsWith("#")) {
                flushPara(h, para);
                flushList(h, list, ordered);
                int level = 0;
                while (level < t.length() && t.charAt(level) == '#') {
                    level++;
                }
                String text = inline(t.substring(Math.min(level + 1, t.length())).trim());
                int lv = Math.min(Math.max(level, 1), 4);
                h.append("<h").append(lv).append(">").append(text)
                        .append("</h").append(lv).append(">");
                continue;
            }
            // 水平线
            if (t.equals("---") || t.equals("***") || t.equals("___")) {
                flushPara(h, para);
                flushList(h, list, ordered);
                h.append("<hr>");
                continue;
            }
            // 引用
            if (t.startsWith(">")) {
                flushPara(h, para);
                flushList(h, list, ordered);
                h.append("<blockquote>").append(inline(t.substring(1).trim()))
                        .append("</blockquote>");
                continue;
            }
            // 列表
            boolean isUl = t.startsWith("- ") || t.startsWith("* ") || t.startsWith("+ ");
            boolean isOl = t.matches("^\\d+\\.\\s+.*");
            if (isUl || isOl) {
                flushPara(h, para);
                if (!list.isEmpty() && ordered != isOl) {
                    flushList(h, list, ordered);
                }
                ordered = isOl;
                list.add(inline(t.substring(t.indexOf(' ') + 1)));
                continue;
            }
            // 普通段落：连续行合并（先做行内渲染，flushPara 直接拼接）
            para.add(inline(t));
        }
        flushPara(h, para);
        flushList(h, list, ordered);
        if (inCode) {
            h.append("</code></pre>");
        }
        h.append("</body></html>");
        return h.toString();
    }

    private static void flushPara(StringBuilder h, List<String> para) {
        if (para.isEmpty()) {
            return;
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < para.size(); i++) {
            if (i > 0) {
                sb.append(' ');
            }
            sb.append(para.get(i));
        }
        h.append("<p>").append(sb).append("</p>");
        para.clear();
    }

    private static void flushList(StringBuilder h, List<String> list, boolean ordered) {
        if (list.isEmpty()) {
            return;
        }
        h.append(ordered ? "<ol>" : "<ul>");
        for (String item : list) {
            h.append("<li>").append(item).append("</li>");
        }
        h.append(ordered ? "</ol>" : "</ul>");
        list.clear();
    }
}
