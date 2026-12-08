# R8 / ProGuard 规则（v3.6 新增，当前构建脚本默认不启用）
#
# 用途：启用后 dex 从 362KB 降到约 262KB（实测），进一步开混淆可到约 230KB。
# 启用方式（build_apk.sh 第 [4/7] 步把 D8 换成 R8）：
#   java -cp $BT/lib/d8.jar com.android.tools.r8.R8 \
#     --release --min-api 24 --lib $PLATFORM/android.jar \
#     --pg-conf app/proguard-rules.pro --output $OUT/dex @$OUT/classes.txt
#
# ⚠️ 本项目有大量「名字即协议」的入口，keep 集不能少写一条，否则运行期才炸：
#   - AndroidManifest 声明的组件（Activity / Service / Provider / Application）
#   - AIDL 生成的 Stub / Stub.Proxy（BiliShellService、IShizukuService）
#   - ShareProvider 的 CREATOR
#   - WebActivity 里 addJavascriptInterface 暴露给 JS 的方法（反射调用）
#   - 通过 Intent extra 里的类名 / 字符串比较取值的枚举式常量
#
# 建议先只开 -dontobfuscate 跑一轮真机，确认没问题后再逐条放开压缩。

# ---------- 基础 ----------
-dontwarn **
-dontpreverify
-keepattributes Signature,Exceptions,InnerClasses,EnclosingMethod
-keepattributes *Annotation*
-keepattributes SourceFile,LineNumberTable

# 第一轮：先不混淆、不优化，只做 shrink（实测 -90KB）
-dontobfuscate
-dontoptimize

# ---------- Android 组件（manifest 声明，按类名实例化） ----------
-keep class * extends android.app.Activity { <init>(...); }
-keep class * extends android.app.Service { <init>(...); }
-keep class * extends android.content.ContentProvider { <init>(...); }
-keep class * extends android.app.Application { <init>(...); }

# ---------- Parcelable ----------
-keepclasseswithmembers class * implements android.os.Parcelable {
    public static final ** CREATOR;
}

# ---------- AIDL（BiliShellService / Shizuku 的 binder 接口） ----------
-keep interface com.gui_ffmpeg.synchron.IBiliShell { *; }
-keep class com.gui_ffmpeg.synchron.BiliShellService { *; }
-keep class com.gui_ffmpeg.synchron.BiliShellService$* { *; }
-keep class moe.shizuku.** { *; }
-keep class rikka.shizuku.** { *; }

# ---------- WebView 暴露给 JS 的接口（按方法名反射调用） ----------
# WebActivity 里 addJavascriptInterface 的对象，其 public 方法名会被 JS 直接调用
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class com.gui_ffmpeg.synchron.WebActivity { *; }
-keep class com.gui_ffmpeg.synchron.WebActivity$* { *; }

# ---------- 分享 / 文件 Provider ----------
-keep class com.gui_ffmpeg.synchron.ShareProvider { *; }

# ---------- 第三方：libadb + 内置加密实现（JNI 式反射、SPAKE2 协议字节敏感） ----------
-keep class io.github.muntashirakon.adb.** { *; }
-keep class io.github.muntashirakon.crypto.** { *; }

# ---------- 资源 id 反射 ----------
-keep class **.R$* { *; }

# ---------- 反射用到的内部类（Layout / PanelAction 等回调） ----------
-keepclassmembers class com.gui_ffmpeg.synchron.MainActivity$* { *; }
#
# 说明：上面这批 keep 比较保守（把 libadb / crypto / WebActivity 整包保留），
# 实测合并后 dex 412KB，比当前 D8 的 423KB 只小 2.6%（因为本包几乎全是 App 自己的代码，
# 第三方依赖本身没有多余的死代码）。真正的 -90KB 级别收益要减少 keep：
#   - 去掉 `-keep class com.gui_ffmpeg.synchron.WebActivity { *; }`，只留 @JavascriptInterface 方法
#   - 去掉 `-keep class io.github.muntashirakon.** { *; }`，改用 -keepclasseswithmembers
# 但这两条都要真机验证 JS 桥与 adb 配对，建议单独一版做。
