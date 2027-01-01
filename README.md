# CoolapkSpoof

一个用于旧版酷安（`com.coolapk.market` 13.3.6）的 LSPosed / Xposed 模块：只对评论列表接口 `/feed/replyList` 伪装成新版请求头并重新生成匹配的 V3 `X-App-Token`，其余接口保持原样。

## 背景

- 酷安服务端对评论列表 `/v6/feed/replyList` 做了版本校验：13.3.6 原版头会返回 `评论接口异常，请尝试升级到新版酷安`（403）。
- 只把 `X-App-Version / X-App-Code / X-Api-Version` 改成 16.x 而不改 `X-App-Token`，会返回 `请求方式错误(1)`（1030），因为服务端要求 token 内的 appCode 与请求头 `X-App-Code` 一致，且 16.x 使用 V3 签名。
- 如果把**所有**接口都伪装成 16.x，服务端会按新版本返回 16.x 格式的数据，旧客户端解析失败，话题页等页面会出现「获取信息失败，请重试」。

本模块的做法：

1. hook `okhttp3.Request$Builder.header / addHeader`；
2. 仅当 URL 包含 `api.coolapk.com` 且包含 `/feed/replyList` 时，改写：
   - `X-App-Version` → `16.7.5`
   - `X-App-Code` → `2612081`
   - `X-Api-Version` → `16`
   - `X-App-Supported` → `2612081`
   - `User-Agent` → `+CoolMarket/16.7.5-2612081-...`
   - `X-App-Token` → 用设备真实的 `X-App-Device` + 当前时间戳按 V3 算法现算的新 token（`v3...`）
3. 其他所有请求原样放行。

## 安装

1. 安装 [Releases](../../releases) 中的 APK，并在 LSPosed 中启用本模块，作用域勾选「酷安」（`com.coolapk.market`）；
2. 强制停止酷安后重新打开；
3. 帖子详情页的评论区应恢复正常加载。

> 如果设备上装过旧版 `com.coolapk.spoof`，本模块使用相同包名，直接覆盖安装即可（签名不同，如提示签名不一致请先卸载旧的）。

## 日志

在 LSPosed 日志中筛选 `CoolapkSpoof`：

- `hooked okhttp3.Request$Builder ...`：hook 安装成功；
- `token replaced for https://api.coolapk.com/v6/feed/replyList?...`：评论接口 token 已替换（应只在 replyList 出现）。

## 构建

需要 JDK 17 与 Android SDK（build-tools 36.0.0、platform android-34）。在仓库根目录：

```powershell
./build.ps1
```

产物为 `coolapk_spoof.apk`（已用仓库内的测试 keystore 签名，仅供自用）。

## 版本更新说明

服务端最新版本号可从 vivo 应用商店接口获取：

```
https://h5-api.appstore.vivo.com.cn/detailInfo?appId=234834
```

若未来最新版本号变化导致评论接口再次被拒，修改 `src/com/coolapk/spoof/MainHook.java` 中的 `APP_VERSION` / `APP_CODE` 后重新构建即可。注意：若酷安本体升级到了 16.x，本模块就不应再使用。

## 目录结构

```
src/com/coolapk/spoof/MainHook.java   入口，hook okhttp3
src/com/coolapk/spoof/V3Token.java    V3 签名（bcrypt cost 4）实现
src/com/coolapk/spoof/AuthBlob.java   V3 认证数据块（由 tools/gen_blob.py 生成）
stubs/                                仅编译期使用的 Xposed / android.util.Log stub
assets/xposed_init                    Xposed 入口声明
```

## 免责声明

仅供学习交流使用，请勿用于商业用途。使用本模块产生的任何后果由使用者自行承担。
