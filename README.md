<div align="center">

# 彬tv（BinTV for Android TV）

### 面向 Android TV 原生体验的免费在线视频聚合搜索与观看平台

[![Version](https://img.shields.io/badge/version-2.4.2--tv-34d399?style=flat-square)](android/app/build.gradle)
[![Android](https://img.shields.io/badge/Android%20TV-5.0%2B-34d399?style=flat-square&logo=android&logoColor=black)](android/)
[![License](https://img.shields.io/badge/license-AGPL--3.0--or--later-blue?style=flat-square)](LICENSE)

</div>

---

## 简介

**彬tv** 是一款面向大屏电视盒子与遥控器体验打造的 **Android TV 原生客户端**，采用暗夜影院视觉风格，聚合多源在线影视搜索、分类筛选与电视直播播放。

全部源配置、收藏、观看记录与续播进度均保存在设备本地，无账号、无广告、无遥测。

## 界面预览

| 首页（最近观看与我的收藏） | 剧集 · 日剧海报墙 |
| :---: | :---: |
| ![首页](docs/screenshots/home.jpg) | ![日剧海报墙](docs/screenshots/jp-tv.jpg) |
| **影片多维筛选（排序 × 类型 × 地区 × 评分）** | **影院级沉浸播放界面** |
| ![影片筛选](docs/screenshots/filter.jpg) | ![播放界面](docs/screenshots/player.jpg) |

## 核心特性

- **暗夜影院大屏 UI**
  - 极窄深色左侧图标导航栏（首页 / 电影 / 剧集 / 直播 / 搜索 / 我的）+ 右上角悬浮实时时钟。
  - 无刺眼白框、无溢出裁切的柔和翠绿聚焦态与平滑微缩放反馈；弹窗采用单焦点高亮按钮，杜绝误判遥控器选中项。
  - 全比例极简单色草帽应用图标、圆形/自适应图标、Android 12+ 启动屏与 TV Launcher 16:9 宽屏横幅。
- **独立常驻「搜索」栏目**
  - 独立于浏览页的常驻搜索工作台，切换详情页或返回时输入内容与结果不丢失。
  - 内置 **26 键 / T9 九宫格** 遥控器虚拟键盘 + 拼音首字母影视联想（如 `KB → 狂飙`），无需频繁唤起系统输入法。
  - 多源并发检索结果按片名精确度与命中源数量自动聚合排序。
- **电影 / 剧集独立多维筛选**
  - 顶栏快捷标签 + 极简小漏斗筛选按钮。
  - 接入豆瓣多维推荐接口，支持 **排序方式 × 影片/剧集类型 × 国家地区 × 最低评分** 自由组合（筛选面板自带维度图标与重置/取消/应用功能按钮），异常时自动回退备用接口。
- **首页与「我的」大屏重塑**
  - 首页去除冗余头图，直接以「最近观看 → 我的收藏 → 高分佳片 → 热门电影 → 热播剧集」暗夜海报流呈现。
  - 无封面卡片采用 8 组低饱和莫兰迪双色渐变 + 居中大号首字 / 短台标（如 `CCTV5`、`CGTN`）。
  - 「我的」页面采用无边框标题行 + **3×3 对称大屏磁贴宫格**（我的收藏、观看记录、源管理、批量测活、配置导入/导出、清理缓存/离线缓存、设置、检查更新、关于与许可），支持应用内检查 GitHub 固定清单 [`update.json`](update.json) 并一键下载校验安装新版本，从子页按返回键精准回到原磁贴并还原焦点。
  - **独立「设置」页与可选离线缓存模式**：集中管理界面模式（自动 / 强制 TV 大屏 / 强制手机）、首页片单来源、默认播放倍速、播完自动连播下一集及**离线缓存模式（默认关闭，默认容量上限 2.5 GB）**；开启缓存模式后可在影片详情页测算每集容量并离线下载（支持 HLS `.m3u8` 与直链 MP4），无网络/飞行模式也能流畅播放，并在主菜单与「我的」中提供离线缓存管理栏目。
  - **手机端折叠汉堡抽屉菜单**：手机端自动切换为顶部汉堡折叠菜单（完整展示首页 / 电影 / 剧集 / 直播 / 搜索 / 离线缓存 / 我的 / 设置），彻底避免底栏拥挤截断，且与 TV 端极窄侧栏完全隔离、互不影响。
- **影院级沉浸播放器**
  - 全宽顶部/底部暗色渐变遮罩、实时时钟、无边框图文胶囊控制条、直播态隐藏进度条、菜单键呼出选集。
  - **5 档渐进长按快进/快退**（前慢后快预览拖拽：10s → 25s → 60s → 150s → 300s），轻松精准定位长片进度。
- **开箱即用的精选源配置**
  - 预置 15 个点播源与 5 个 M3U 直播源（`android/app/src/main/assets/default-sources.json`），支持在「源管理」内自由增删、停用、批量测活与导入导出。

## 预置 / 备选源清单与导入指南

> Release 中提供的安装包已预置以下全部 **20 个片源（15 个点播源 + 5 个直播源）**，首次安装开箱即用。如遇个别站点波动或失效，可在「我的 → 源管理」或「批量测活」中停用、替换。

### 点播源（15 个 · Apple CMS V10 JSON）

| # | 源名称 | 接口地址 |
| :-: | :--- | :--- |
| 1 | 360资源 | `https://360zy.com/api.php/provide/vod` |
| 2 | 暴风资源 | `https://bfzyapi.com/api.php/provide/vod` |
| 3 | 非凡资源 | `http://cj.ffzyapi.com/api.php/provide/vod` |
| 4 | 光速资源 | `https://api.guangsuapi.com/api.php/provide/vod` |
| 5 | 红牛资源 | `https://hongniuzy2.com/api.php/provide/vod` |
| 6 | 金鹰资源 | `https://jinyingzy.com/api.php/provide/vod` |
| 7 | 乱世资源 | `https://cj.lzcaiji.com/api.php/provide/vod` |
| 8 | 天涯资源 | `https://tyyszy.com/api.php/provide/vod` |
| 9 | 闪电资源 | `https://suoniapi.com/api.php/provide/vod` |
| 10 | 极速资源 | `https://jszyapi.com/api.php/provide/vod/at/json` |
| 11 | 量子资源 | `https://cj.lziapi.com/api.php/provide/vod` |
| 12 | 无尽资源 | `https://api.wujinapi.me/api.php/provide/vod` |
| 13 | 优酷资源 | `https://api.ukuapi88.com/api.php/provide/vod` |
| 14 | 魔都动漫 | `https://caiji.moduapi.cc/api.php/provide/vod` |
| 15 | 樱花资源 | `https://m3u8.apiyhzy.com/api.php/provide/vod` |

### 直播源（5 个 · M3U 订阅）

| # | 源名称 | M3U 订阅地址 |
| :-: | :--- | :--- |
| 1 | vbskycn IPv4 | `https://live.zbds.top/tv/iptv4.m3u` |
| 2 | 中文频道 | `https://iptv-org.github.io/iptv/languages/zho.m3u` |
| 3 | IPTV 中国 | `https://iptv-org.github.io/iptv/countries/cn.m3u` |
| 4 | aptv 综合 | `https://raw.githubusercontent.com/Kimentanm/aptv/master/m3u/iptv.m3u` |
| 5 | 公共领域电影 | `https://raw.githubusercontent.com/onlinem3u/publicdomainm3u/main/movies.m3u` |

### 如何导入源（含让 AI 帮你一键导入）

1. **直接使用预置包**：下载 GitHub Releases 中的 `BinTV-v2.4.2-tv-universal.apk`（独立包名 `com.winterren.bintv`）安装到电视或手机，首次打开已自带上述 20 个源，无需手动录入。
2. **让 AI 帮你整理、测活并生成可导入的配置文件**：
   - 将上面的源清单（或你自己收集的新源）直接发给任意 AI 助手（如 Claude / ChatGPT / Antigravity / Cursor），复制下面这段提示词：
     > 请帮我按彬tv（BinTV）的配置格式，把以下点播源和直播源生成为一个 `BinTV-sources.json` 文件（如果可以顺便帮我测活剔除不可用地址）。格式要求：顶层对象包含 `sources`（点播数组，每项含 `name`、`url`、`type:"vod"`、`enabled:true`）和 `liveSources`（直播数组，每项含 `name`、`url`、`type:"live"`、`enabled:true`）。
   - 标准可导入 JSON 格式示例：
     ```json
     {
       "sources": [
         { "name": "360资源", "url": "https://360zy.com/api.php/provide/vod", "type": "vod", "enabled": true }
       ],
       "liveSources": [
         { "name": "vbskycn IPv4", "url": "https://live.zbds.top/tv/iptv4.m3u", "type": "live", "enabled": true }
       ]
     }
     ```
   - **导入到电视的方法**：
     - **U 盘 / 局域网传输**：把生成的 `BinTV-sources.json` 放到电视盒子存储目录（如 `/sdcard/Download/`），在 彬tv 内进入 **「我的 → 配置导入 / 导出 → 导入配置」** 选择该文件即可完成导入（同时兼容原版 LibreTV 导出的配置 JSON）。
     - **让 AI 通过 ADB 自动推送**（电视已开启网络调试时）：直接告诉 AI 你的电视盒子局域网 IP（例如 `192.168.x.x:5555`），让它执行 `adb push BinTV-sources.json /sdcard/Download/` 推到电视，再在 App 内选文件导入；或者直接修改源码中的 `android/app/src/main/assets/default-sources.json` 后重新编译安装。

## 本地构建与安装（Android TV）

### 环境要求
- JDK 17
- Android SDK（`platforms;android-35`、`build-tools;35.0.0`）
- Gradle 8.9+

### 编译与测试

1. 在 `android/local.properties` 配置本地 SDK 路径（已由 `.gitignore` 忽略，不会入库）：
   ```properties
   sdk.dir=你的Android_SDK路径
   ```
2. 编译 Debug APK 并运行单元测试：
   ```bash
   cd android
   gradle assembleDebug testDebugUnitTest --no-daemon
   ```
   产物路径：`android/app/build/outputs/apk/debug/app-debug.apk`

### 通过 ADB 安装到电视盒子

```bash
adb connect <电视盒子IP>:5555
adb install -r android/app/build/outputs/apk/debug/app-debug.apk
```

## 开源协议与致谢

本项目基于 [LibreSpark/LibreTV](https://github.com/LibreSpark/LibreTV) 与 [wangshaojie/LibreTV-App](https://github.com/wangshaojie/LibreTV-App) 衍生开发，遵循 **GNU Affero General Public License v3.0 or later（AGPL-3.0-or-later）** 协议，详见 [LICENSE](LICENSE)。原版说明保留于 [README.upstream.md](README.upstream.md)。
