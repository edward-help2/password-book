# 我的密码本 · Android

原生安卓壳（WebView），加载 `assets/index.html`（网页版副本，仅注入了保存/分享桥接脚本）。
数据存在手机本地 localStorage，应用没有联网权限。

- 包名：`com.passwordbook.app`，版本 1.0（versionCode 1），最低 Android 8.0（API 26），目标 API 34
- 保存档案：写入系统「下载」文件夹；导出/分享：系统分享菜单
- 导入 .pbk / 图标包 ZIP / 图片：系统文件选择器（图片可多选）
- 返回键/返回手势：先在网页内返回，回到主页后再按退出

## 构建

不用 Gradle，`build.sh` 走 javac → d8 → aapt2 → zipalign → apksigner 流水线，
工具链（JDK 17 + Android 平台 34 + build-tools 34）放在 `toolchain/`（不进 Git）。

```bash
./build.sh   # 成品输出到 ../我的密码本.apk
```

签名是自签名证书（`keystore.jks`，不进 Git）。以后发新版必须用同一把钥匙签名，
否则用户手机无法覆盖安装，请妥善备份 keystore.jks。
