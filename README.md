# aplm-dl

主流短视频 **无水印 / 实况(Live Photo)** 保存 —— LSPosed / Xposed 模块。

在目标 App 进程内 Hook 已解密的 API 响应，直接拿到无水印播放地址与实况配对，
本地合成 Motion Photo 存入相册。**免 Cookie、免签名逆向、支持实况。**

## 支持平台（开发中）
- [ ] 旧宿主 / 旧宿主极速版（视频·图集·实况）
- [ ] 快手（视频·图集·实况）
- [ ] 小红书（图文·视频·Live Photo）
- [ ] TikTok / trill
- [ ] B站 / 微博

## 环境
- Android 8.0+
- LSPosed（或 LSPatch 免 Root）
- 模块作用域勾选目标 App

## 构建
```bash
# 依赖：Android SDK build-tools 34、JDK 17、libs/xposed-api-82.jar
./build.sh   # 产物 out/aplm-dl-vX.apk
```

## 声明
仅学习研究用途，尊重创作者版权，勿商用或未经授权传播。
