# ClipVault

轻量级本地图片收藏工具：通过系统分享或拖入将图片收入 app 私有目录，支持 WebDAV 双机双向同步（含云端删除台账）、云端 AI 自动打标签与 OCR 检索，以及独立的「隐私」分类。

> 当前版本：0.4（versionCode 5）

---

## 主要功能

### 收集与去重
- 通过系统分享（`ACTION_SEND` / `ACTION_SEND_MULTIPLE`）从任意 app 直接收入图片
- 支持跨应用拖入（`Modifier.dragAndDropTarget`）与系统分享共用同一套导入流程
- 文件存放在 app 私有目录 `filesDir/images/yyyy-MM/`，不污染系统相册
- 按 SHA-256 自动去重，重复图片自动跳过

### 主页 / 隐私 / 搜索
- **主页与隐私双视图**：默认主页仅展示公开图（`isPrivate = 0`），「隐私」分类存放手动迁入的敏感图片；两页顶部标题栏均采用半透明样式
- **多选批量操作**：长按进入多选，支持批量分享、移到隐私 / 移回主页、删除
- **全文搜索**：匹配标签与 OCR 文本，支持检索全库图片；点击搜索结果按图片真实归属打开对应的公开或隐私详情作用域

### 详情页查看与手势（系统相册风格）
- **沉浸显隐**：默认显示系统状态栏与半透明悬浮顶栏（返回 / 分享 / 删除），**单击图片**同步隐藏或显示系统状态栏与顶栏按钮
- **上滑出详情 / 下滑隐藏**：底部详情卡片默认隐藏；在图片区**上滑**实时跟手拉出卡片（展示时间、路径、大小/分辨率、可编辑标签与 AI 状态），在图片区或卡片自身**下滑**实时跟手隐藏
- **左右跟手切图**：放宽方向锁定至 ±45° 适配单手拇指弧线，1:1 实时跟手切图并支持轻甩翻页；详情卡片展开时仍可直接左右切图
- **缩放与长图阅读**：双指捏合缩放 1x ~ 8x（支持锚点保持与回弹），双击缩放（普通图 1x ↔ 3x；长图识别阈值 22:9，切换 FillWidth ↔ Fit 垂直阅读）

### 云端 AI 自动打标签 + OCR
- 设置页配置 OpenAI 兼容 API（地址 / Key / 模型名），支持「保存并测试」
- 收藏后由前台服务或后台 WorkManager 统一执行队列处理，通知栏与主页顶部半透明 AI chip 实时展示进度
- 兼容思考模型：支持 `reasoning_content` / `reasoning` 兜底解析与末尾 JSON 精准提取，输出上限 `4096`
- **失败原因与点击重试**：记录每次失败原因；主页顶部失败 chip 支持一键「重试全部」或直达设置，详情页底部支持单张「点击重试」

### WebDAV 双机双向同步
- 基于 dav4jvm 2.2.1（OkHttp + Basic Auth 双重鉴权）
- 同步策略：
  - **云端删除台账（`smartclip/deleted.json`）**：本机删图后写入本地墓碑，同步时先删云端原图与元数据并记入云端台账；另一台设备同步时按台账自动清理旧副本，防止已删图片在双机间复活；若删除后重新收藏同一张图，按时间戳自动撤销旧台账
  - **先合并再上传**：同名 JSON sidecar（schema v2）同步 `tags`、`ocrText`、`isPrivate` 与 `metadataUpdatedAt`；双方共有图片按“已完成 AI 优先 + 更新时间较新者胜出”合并，避免互相覆盖
  - **增量跳过**：单次扫描远端目录并缓存已建月份目录，结合远端 sidecar ETag 与本地变更状态跳过未改动条目，大幅减少无效请求

---

## 技术栈

| 模块 | 选型 |
|---|---|
| UI | Jetpack Compose（BOM 2024.12.01）+ Material 3 |
| 架构 | MVVM + Hilt（@HiltViewModel / @Singleton） |
| 数据库 | Room 2.6.1（KSP，schema v5） |
| 异步 | Coroutines + StateFlow + WorkManager |
| 图像加载 | Coil 2.7.0（详情页使用 `Size.ORIGINAL` 原像素解码） |
| 同步 | dav4jvm 2.2.1 |
| 设置存储 | DataStore Preferences（已排除出系统自动备份与换机传输） |
| 最低 SDK | 33（Android 13） |
| 目标 / 编译 SDK | 36 |

---

## 构建与测试

```powershell
# 单元测试（19 个用例）
.\gradlew.bat :app:testDebugUnitTest

# Debug 安装
.\gradlew.bat :app:installDebug

# Release 打包（需根目录配置 key.properties，已加入 .gitignore）
.\gradlew.bat :app:assembleRelease
# 产物：app\build\outputs\apk\release\app-release.apk
```

---

## 数据保留与迁移

- 数据库 Room `version = 5`，每次 schema 改动遵循三步：升 version → 写 `Migration(N-1, N)` → 在 `DatabaseModule` 注册
- `MIGRATION_4_5` 已生效：新增 `aiError`、`metadataUpdatedAt`、`remoteJsonEtag` 列，清洗历史端侧 `LOCAL` 来源标记，并将 tag 存储分隔符迁移为 `\u001F` 避免英文逗号拆词
- 升级后冷启动会自动清理旧版遗留在私有目录中的端侧模型文件，释放存储空间且不影响任何图库数据

---

## 图标来源

设置页底部明示：

> 图标来自 icons8.com

所有 UI 图标由 icons8 提供，按其使用条款保留来源标识。
