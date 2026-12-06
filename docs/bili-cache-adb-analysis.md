# B站缓存「adb 方式」可行性分析报告

> 目标：在**不依赖 Shizuku** 的前提下，把 `adb` 方式从「复制一条命令手动执行」升级为
> 「App 内自动读写 B站缓存」，并同时支持**电脑拉起**与**无线调试**两种子方式。
> 结论先行：**电脑拉起可做且性价比高；无线调试全自动成本高、风险集中在一个点上。**

## 0. 结论摘要

| 路线 | 能否实现 | 主要成本 | 建议 |
|---|---|---|---|
| **A. 电脑拉起（app_process + 本机 socket）** | ✅ 可以，无 native、无配对 | 约 350～450 行 Java，1 天 | **推荐先做** |
| **B. 无线调试全自动（adb 协议 + 配对）** | ⚠️ 技术上可行，但卡在 SPAKE2 | 约 1500～2500 行 + 密码学实现，3～5 天 | 暂缓，或明确接受风险再排期 |
| **C. 复用 Shizuku** | ✅ 已实现（v3.3） | 31KB 依赖 | 保留，作为「装了 Shizuku」场景 |

## 1. 前置事实（本次实测与源码核对）

### 1.1 Android/data 的访问限制在哪一层
- 限制由 **MediaProvider 的 FUSE + SELinux** 实现，不在 Java 层：
  - 普通应用读其他应用 `Android/data` → 拒绝
  - SAF 选择器里 `Android` 目录只显示 `files`/`media`，`data` 被隐藏（本机 Android 16 实测）
  - `MANAGE_EXTERNAL_STORAGE` 官方明确不含其他应用的 `Android/data`
- **adb shell（uid 2000）与 root 可以读**，这是调试通道的既定行为，也是本报告所有方案的基础。

### 1.2 Shizuku 的 adb 实现规模（源码实测，仓库 RikkaApps/Shizuku，Apache-2.0）

| 文件 | 行数 | 作用 |
|---|---|---|
| `App/manager/.../adb/AdbClient.kt` | 178 | adb 协议客户端（CNXN/AUTH/OPEN/WRTE） |
| `.../adb/AdbKey.kt` | 331 | RSA 密钥 + 自签 X.509 证书 |
| `.../adb/AdbMessage.kt` `AdbProtocol.kt` | 153 | 协议报文 |
| `.../adb/AdbPairingClient.kt` | 316 | 配对流程（TLS + SPAKE2 交换公钥） |
| `.../adb/AdbPairingService.kt` | 330 | 配对 UI/生命周期 |
| `.../adb/AdbMdns.kt` | 131 | mDNS 发现调试端口 |
| `starter/.../ServiceStarter.java` | 196 | 以 shell 身份跑 `app_process` 拉起服务 |
| **合计** | **约 1600 行 Kotlin/Java** | 不含 UI 文案与教程页 |

### 1.3 决定性发现：配对核心是 **native**

- `AdbPairingClient.kt` 的 SPAKE2 通过 JNI 调用：
  `nativeConstructor / nativeMsg / nativeInitCipher / nativeEncrypt / nativeDecrypt`
- 实现位于 `manager/src/main/jni/adb_pairing.cpp`，依赖：
  - `io.github.vvb2060.ndk:boringssl`（BoringSSL）
  - `org.lsposed.libcxx:libcxx`
  - CMake/NDK 构建
- **本项目的构建环境没有 NDK**（手机内 proot + 手工 aapt2/javac/d8 流程），
  直接复用这条路需要先解决 NDK 交叉编译，成本不可忽略。
- 另外 `AdbKey.kt` 用了 `org.bouncycastle:bcpkix-jdk18on`（约 **9～10MB**）来生成自签证书。

### 1.4 无线调试的协议细节（决定了替代方案）
- 配对端口：`adb pair` 走 TLS，双方用「配对码 + TLS 导出密钥材料」派生密码，再用 SPAKE2 交换 RSA 公钥。
- 连接端口：`adb connect` 走普通 TCP，用 RSA 私钥对 AUTH token 签名完成认证（`adb_keys` 已存公钥）。
- 也就是说：**只要完成一次配对并得到 RSA 密钥对，后续连接不需要再配对**。

## 2. 三条路线拆解

### 路线 A：电脑拉起（推荐）

**原理**：App 生成一条带 token 的命令，用户在电脑执行一次：

```sh
adb shell "CLASSPATH=<本应用 base.apk> app_process /system/bin \
  com.gui_ffmpeg.synchron.BiliBridge $TOKEN $PORT"
```

该进程以 **shell uid** 运行（能读 B站 `Android/data`），监听 `127.0.0.1:$PORT`，
App 用 token 连接后即可收发命令。之后 App 内浏览、预览、合成全部自动。

**复用**：`ServiceStarter.java` 的 `app_process` 启动思路（196 行里我们只需要启动 + 参数解析部分）。

**不需要**：adb 协议、配对、BoringSSL、NDK、bouncycastle。

**代价**：
- 需要电脑执行一次命令（之后可常驻）
- 手机重启 / 进程被回收后需要重新执行

**实现要点（约 400 行）**：
1. `BiliBridge`：`main()` 里 `ServerSocket(127.0.0.1:port)`，校验 token，执行 `sh -c`，回传输出
2. App 端 `BiliBridgeClient`：连接、握手、执行、超时与重连
3. UI：adb 页提供「电脑拉起」子方式 → 显示命令 + 复制 + 连接状态
4. 安全：token 随机 16 字节；只监听 localhost；仅接受带 token 的首包

### 路线 B：无线调试全自动

**实现的四个组成**：协议客户端（178 行）、密钥与证书（331 行）、配对（316 行 + native）、mDNS（131 行）。

**唯一硬障碍 = SPAKE2**。可选解法：

| 解法 | 代价 | 风险 |
|---|---|---|
| 手机内装 NDK 交叉编译 `adb_pairing.cpp` | +2～3MB .so，构建链改造 | 中：NDK 下载/编译耗时长，且要维护 ABI |
| 纯 Java 自写 SPAKE2（用 BouncyCastle 的 Ed25519） | +9～10MB 依赖，约 400 行数学代码 | 高：密码学实现需严格验证，出错表现为「配对静默失败」，真机调试轮次多 |
| 紧凑实现（自写 Ed25519 + 自写 DER 证书，去掉 BC） | 约 700 行自写代码，体积 +几十 KB | 高：Ed25519/DER 自写正确性风险更大 |

**其他不确定点**：
- 各 ROM 的「无线调试」入口/端口分配不同，mDNS 发现不一定可靠，需要手动 IP:端口兜底
- 配对成功后仍需 App 自己的 RSA 密钥被 `adb_keys` 接受（配对即写入，通常 OK）
- Android 13+ 对 pairing 服务有限制，需按版本适配

### 路线 C：复用 Shizuku（已实现，保留）
- 成本 31KB，装了就自动用，不装则安全跳过。
- 与 A 的互补关系：**A 解决「不想装 Shizuku 但有电脑」；C 解决「装了 Shizuku」；传统解决「什么都没有」。**

## 3. 建议

1. **先做路线 A（电脑拉起）**：一天量级，能立刻给你一个「App 内全自动读写缓存」的可测版本，
   且不含任何密码学与 native 风险。
2. **无线调试暂缓**，如要推进，建议顺序：
   - 先做协议客户端 + RSA 认证 + mDNS（这部分无密码学风险，可先支持「用电脑已配对」场景验证连通性）
   - 单独评估 SPAKE2：优先尝试「手机内 NDK 交叉编译 Shizuku 的 `adb_pairing.cpp`」，
     而不是纯 Java 重写密码学（可复现、可对照测试）
3. **兜底不变**：传统方式永远是基线，任何路线失败都自动回落，不影响纯净环境使用。

## 4. 许可
- Shizuku（Apache-2.0）与 AOSP adb（Apache-2.0）都可引用与精简，需保留版权与许可声明。
- 若复用 `adb_pairing.cpp`，它是 AOSP adb pairing 代码的移植版，需同时保留 AOSP 的 Apache-2.0 声明。
