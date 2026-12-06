package com.gui_ffmpeg.synchron;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;

/** v3.1 外观设置：深色 / 浅色 / 跟随系统 */
public final class ThemeUtil {

    public static final String PREFS = "ffmpeg-gui";
    public static final String KEY_THEME = "theme_mode";

    public static final int MODE_DARK = 0;
    public static final int MODE_LIGHT = 1;
    public static final int MODE_SYSTEM = 2;

    public static final String[] MODE_NAMES = {"深色", "浅色", "跟随系统"};

    private ThemeUtil() {
    }

    public static int getMode(Context c) {
        SharedPreferences p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        int m = p.getInt(KEY_THEME, MODE_LIGHT);
        return (m < 0 || m > 2) ? MODE_LIGHT : m;
    }

    public static void setMode(Context c, int mode) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY_THEME, mode).apply();
    }

    /** 在 setContentView 之前调用 */
    public static void apply(Activity a) {
        int m = getMode(a);
        if (m == MODE_LIGHT) {
            a.setTheme(R.style.AppTheme_Light);
        } else if (m == MODE_SYSTEM) {
            a.setTheme(R.style.AppTheme);
        } else {
            a.setTheme(R.style.AppTheme_Dark);
        }
    }

    /** 当前界面是否应显示深色（供 WebView/Markdown 渲染使用） */
    public static boolean isDark(Context c) {
        int m = getMode(c);
        if (m == MODE_DARK) {
            return true;
        }
        if (m == MODE_LIGHT) {
            return false;
        }
        int ui = c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return ui == Configuration.UI_MODE_NIGHT_YES;
    }
}
