# 拖放设计手稿

> 历史草稿保留：原 2026-09-02 评估的 Compose 拖放接口与冲突点备忘。
> 当前对外的拖入实现采用的标准接口见 `MainActivity.kt` 与 `ImageImporter.kt`。

## 厂商拖放适配现状（2026-09-04 真机验证）

| 系统 | 现状 | 决策 |
|---|---|---|
| OneUI | 应用内 `dragAndDropTarget` 可用，跨应用分享面板不列入 ClipVault；属厂商白名单机制 | 不动，应用侧无法绕过 |
| 小米 HyperOS 2 | 跨应用拖拽主要走小米互传 / 小米分享；第三方 app 能否在分享面板出现依赖系统分享面板策略 | 不动，无可验证设备 |
| OPPO ColorOS 14+ | 「内容拖拽」可拉起系统分享框架；ColorOS 是当前唯一确认可作为拖放目标的厂商 | 不动，应用层已是 ColorOS 能识别的最小可用实现 |

> 结论：**不增加复杂度**。拖出暂缓，拖入已在 `MainActivity` 根层全窗口生效。

---

## 历史草稿（Compose 跨应用拖放要点）

### 拖出（smart-clip 图片拖给别的应用）：

```kotlin
Modifier.dragAndDropSource {
    detectDragGesturesAfterLongPress { change, _ ->
        val uri = FileProvider.getUriForFile(context, authority, file)
        val clip = ClipData.newUri(context.contentResolver, "image", uri)
        startDragAndDrop(
            transferData = DragAndDropTransferData(
                clipData = clip,
                flags = View.DRAG_FLAG_GLOBAL or View.DRAG_FLAG_GLOBAL_URI_READ
            ),
            dragShadow = DragShadow(change.position, size)
        )
    }
}
```

两个 flag 缺一不可：`DRAG_FLAG_GLOBAL` 允许跨应用拖，`DRAG_FLAG_GLOBAL_URI_READ` 授予接收方读 URI 的权限。URI 必须走 FileProvider，裸文件路径跨应用读不到。

### 拖入（接收别的应用拖来的内容）：

```kotlin
val target = remember {
    object : DragAndDropTarget {
        override fun onDrop(event: DragEvent): Boolean {
            val item = event.clipData.getItemAt(0)
            val uri = item.uri ?: return false
            // contentResolver.openInputStream(uri) 取流存入 filesDir
            return true
        }
    }
}
Modifier.dragAndDropTarget(
    shouldStartDragAndDrop = { true },
    target = target
)
```

### 冲突点备忘

ZoomableImage 已占用 tap / double-tap / pinch / pan。**长按并未被占用**，但与详情页 gestureModifier 共用同一图片节点，若加 `detectDragGesturesAfterLongPress`：

- 当前手势循环中的 `pressed.size >= 2` 判断会先于拖出生效（缩放优先）
- pinch 结束后单指拖动分支会把拖出的长按位移计入 pan，导致开始拖出后图片同时被平移
- 拖出 shadow 一旦出现，应该立即 `settleJob?.cancel()` 与重置 pan 状态

主界面 Gallery 长按用于进入多选，**不能复用为拖出触发**。
