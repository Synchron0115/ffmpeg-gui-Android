package com.dsh.ffmpegui;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.webkit.WebView;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;

/** 内置 Markdown 阅读器：把生成的 md 文件渲染成 HTML 显示 */
public class MdActivity extends Activity {

    private WebView web;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_md);
        web = (WebView) findViewById(R.id.mdWeb);

        Intent it = getIntent();
        String path = it.getStringExtra("md_file");
        String title = it.getStringExtra("title");
        boolean dark = it.getBooleanExtra("dark", true);

        String md = "";
        if (path != null) {
            md = readFile(new File(path));
        }
        if (title == null || title.length() == 0) {
            title = path != null ? new File(path).getName() : "Markdown";
        }
        setTitle(title);

        String html = mdToHtml(md, dark);
        web.loadDataWithBaseURL(null, html, "text/html", "utf-8", null);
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
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static String inline(String s) {
        String t = escapeHtml(s);
        t = t.replaceAll("\\*\\*(.+?)\\*\\*", "<b>$1</b>");
        t = t.replaceAll("`([^`]+)`", "<code>$1</code>");
        return t;
    }

    private static String mdToHtml(String md, boolean dark) {
        String bg = dark ? "#101010" : "#FAFAFA";
        String fg = dark ? "#EEEEEE" : "#212121";
        String codeBg = dark ? "#000000" : "#EEEEEE";
        String codeFg = dark ? "#B2FF59" : "#1B5E20";
        String head = dark ? "#FFD54F" : "#B8860B";
        String h2c = dark ? "#64B5F6" : "#1565C0";
        String border = dark ? "#444444" : "#DDDDDD";

        StringBuilder h = new StringBuilder();
        h.append("<!DOCTYPE html><html><head><meta charset=\"utf-8\">")
                .append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">")
                .append("<style>")
                .append("body{background:").append(bg).append(";color:").append(fg)
                .append(";font-family:-apple-system,sans-serif;padding:14px;line-height:1.65;font-size:15px;}")
                .append("h1{color:").append(head).append(";font-size:21px;margin:6px 0 12px;}")
                .append("h2{color:").append(h2c).append(";font-size:17px;margin:20px 0 8px;padding-bottom:4px;border-bottom:1px solid ").append(border).append(";}")
                .append("h3{font-size:15px;margin:14px 0 6px;}")
                .append("pre{background:").append(codeBg).append(";color:").append(codeFg)
                .append(";padding:10px;border-radius:8px;overflow-x:auto;font-size:12px;line-height:1.5;white-space:pre-wrap;word-break:break-all;}")
                .append("code{background:").append(codeBg).append(";color:").append(codeFg)
                .append(";padding:1px 5px;border-radius:4px;font-size:13px;}")
                .append("li{margin:3px 0;}")
                .append("p{margin:6px 0;}")
                .append("</style></head><body>");

        boolean inCode = false;
        for (String line : md.split("\n", -1)) {
            if (line.startsWith("```")) {
                if (inCode) {
                    h.append("</pre>");
                    inCode = false;
                } else {
                    h.append("<pre>");
                    inCode = true;
                }
                continue;
            }
            if (inCode) {
                h.append(escapeHtml(line)).append("\n");
                continue;
            }
            String t = line.trim();
            if (t.isEmpty()) {
                continue;
            }
            if (t.startsWith("### ")) {
                h.append("<h3>").append(inline(t.substring(4))).append("</h3>");
            } else if (t.startsWith("## ")) {
                h.append("<h2>").append(inline(t.substring(3))).append("</h2>");
            } else if (t.startsWith("# ")) {
                h.append("<h1>").append(inline(t.substring(2))).append("</h1>");
            } else if (t.startsWith("- ")) {
                h.append("<li>").append(inline(t.substring(2))).append("</li>");
            } else {
                h.append("<p>").append(inline(t)).append("</p>");
            }
        }
        if (inCode) {
            h.append("</pre>");
        }
        h.append("</body></html>");
        return h.toString();
    }
}
