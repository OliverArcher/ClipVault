# ClipVault

轻量级本地图片收藏工具：把图片通过系统分享收入 app 私有目录，WebDAV 双向同步、AI 自动打 tag + OCR 便于搜索，独立的「隐私」分类让敏感图片从主页隐藏。

当前版本：**0.2.1** (`versionCode 3`)

最新 APK：[Releases · v0.2.1](https://github.com/OliverArcher/ClipVault/releases/tag/v0.2.1)

## 主要功能

### 收集

- 通过系统分享（`ACTION_SEND` / `ACTION_SEND_MULTIPLE`）从任意 app 直接收入图片
- 系统跨应用拖入支持：应用根层以 `Modifier.dragAndDropTarget` 接收 `image/*` / URI list
- 文件存放在 app 私有目录 `filesDir/images/yyyy-MM/`，不污染系统相册
- 分享与拖入均按 SHA-256 去重

### 主页 / 隐私 双视图

- 默认主页只看公开图（`isPrivate = 0`）
- 「隐私」分类里是用户手动迁移过去的图片，仅在那里可见
- 切换通过侧边栏导航，不影响 `HorizontalPager` 的左右切换作用域

### 多选批量操作

- 长按图片进入选择态，可多选后：分享、移到隐私、删除（本地 + 云端同步删）
- 隐私页同样支持多选，可反向迁回主页

### WebDAV 双向同步

- 库：dav4jvm 2.2.1（OkHttp + Basic Auth，interceptor + Authenticator 401 challenge 双保险）
- 触发：主页右上角同步按钮（手动）
- 同步单位：每张图片 + 同名 JSON sidecar 一组
  - 本地新增（`syncStatus=LOCAL_ONLY`）→ 上传到 `smartclip/yyyy-MM/`
  - 远端有本地无 → 下载并入库
  - JSON 内容相同则跳过上传
- 同步结果分项报告（上传 X / 下载 Y / 刷新 N 条元数据 / 失败 F）
- 本地删除已同步图片会同步删除远端 `smartclip/yyyy-MM/` 中对应文件与 sidecar

### AI 自动打 tag + OCR

- **云端**（主用）：设置页填 OpenAI 兼容 API（URL + Key + 模型名），收藏后前台服务自动处理
- **端侧**（兜底）：MiniCPM-V-4.6 GGUF + mmproj，CPU 推理，模型文件通过「设置 → 端侧 AI 模型」导入
- 输出字段：`tags`（关键词列表）+ `ocrText`（截图内文字），与图片一起随 WebDAV sidecar 同步

### 搜索

- 主页面右下角搜索按钮进入，全文匹配 `tags` 与 `ocrText`，支持搜索结果点击进入详情

### 详情页

- 单击图片切换底部属性面板（Material 3 surfaceContainer 取色）
- 双击图片缩放（普通图 1x ↔ 3x；长图切换 FillWidth ↔ Fit 适应）
- 双指捏合 1x ~ 8x，缩放后可单指拖动（边界钳制防止图片飞出屏幕）
- 长图识别阈值 22:9，自动进入垂直滚动阅读模式
- 面板展开后可编辑标签：单个删除 / 添加新标签

### 设置

- WebDAV 服务器地址 / 用户名 / 密码 + 保存并测试 + 立即同步
- 云端 AI API（地址 / Key / 模型名）+ 保存并测试
- 端侧模型导入（语言模型 + 视觉投影器，文件选择器 + 状态显示）

## 技术栈

| 模块 | 选型 |
|---|---|
| UI | Jetpack Compose（BOM 2024.12.01）+ Material 3 |
| 架构 | MVVM + Hilt（@HiltViewModel / @Singleton）|
| 数据库 | Room（KSP）|
| 异步 | Coroutines + StateFlow |
| 图像加载 | Coil 2.7.0 |
| 端侧推理 | llama.cpp 4.6（MiniCPM-V）+ JNI |
| 同步 | dav4jvm 2.2.1 |
| 设置存储 | DataStore Preferences |
| NDK | 仅 arm64-v8a，CMake 3.22.1，NDK 27.0.12077973 |
| 最低 SDK | 33（Android 13）|
| 目标 SDK | 36 |

## 项目结构

```
app/src/main/java/com/oliverarcher/clipvault/
├── ui/
│   ├── gallery/                 # GalleryScreen + GalleryViewModel
│   ├── privacy/                 # PrivacyScreen
│   ├── search/                  # SearchScreen + SearchViewModel
│   ├── settings/                # SettingsScreen + SettingsViewModel
│   ├── detail/                  # ImageDetailScreen + ZoomableImage + DetailChrome
│   ├── theme/                   # ClipVaultTextField 统一文本框样式，FixedDark 色板
│   ├── icon/                    # AppIcons 统一图标入口
│   └── navigation/              # AppNavigation（ModalDrawer + NavHost）
├── data/
│   ├── db/                      # AppDatabase、ImageDao、Converters
│   ├── model/                   # CollectedImage 实体
│   ├── repository/              # ImageRepository
│   └── settings/                # SettingsRepository（DataStore）
├── ai/                          # AiProcessingService、LocalAiProcessingService、CloudVlmClient、ModelManager
├── sync/                        # WebDavClient、WebDavSyncManager、ImageSidecar
├── di/                          # AiModule、SyncModule、DatabaseModule
└── util/                        # FileUtils

logo/                            # icons8 原始 PNG（96×96），已镜像到 res/drawable
```

## 构建

### 前置：本地 keystore 配置

项目使用单一 release 签名，但**签名信息不在仓库里**。在项目根目录新建 `key.properties`（已 gitignore），按下面格式填写：

```properties
storeFile=C\:\\Code\\keystore\\your-release.jks
storePassword=your_store_password
keyAlias=your_key_alias
keyPassword=your_key_password
```

### 构建命令

```powershell
# Debug（未配置 key.properties 时用默认 debug 签名）
.\gradlew.bat :app:installDebug

# Release（需要 key.properties）
.\gradlew.bat :app:assembleRelease
# 产物：app\build\outputs\apk\release\app-release.apk
```

## 图标来源

设置页底部明示：图标来自 icons8.com。所有 UI 图标由 icons8 提供，按其使用条款保留来源标识。
