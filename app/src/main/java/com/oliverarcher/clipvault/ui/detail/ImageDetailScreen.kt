package com.oliverarcher.clipvault.ui.detail

import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.util.lerp
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Size
import com.oliverarcher.clipvault.data.model.CollectedImage
import com.oliverarcher.clipvault.util.FileUtils
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * 详情页：
 * - 进入页面：状态栏自动隐藏（沉浸），让图片顶到屏幕最上沿
 * - 顶部下滑手势：从屏幕顶部 60dp 区域内下滑，临时显示状态栏，3 秒后自动隐藏
 * - HorizontalPager 切图
 * - 双指捏合 / 双击缩放，放大后可拖动
 * - 单指竖滑：手指离开时按累计 delta 决定面板开/关双态，动画到目标
 *   progress 仅作为动画驱动，松开后立刻 commit 到 panelOpen=true/false
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ImageDetailScreen(
    imageId: String,
    /** 详情页对应的范围：主页走 Public，隐私页走 Private。左右滑只在该范围内切换。 */
    scope: DetailScope = DetailScope.Public,
    onBack: () -> Unit,
    onSwipeTo: (String) -> Unit = {},
    viewModel: ImageDetailViewModel = hiltViewModel()
) {
    val allImages by (
        if (scope == DetailScope.Private) viewModel.privateImages
        else viewModel.publicImages
    ).collectAsStateWithLifecycle()
    val context = LocalContext.current
    val view = LocalView.current
    val darkTheme = isSystemInDarkTheme()
    val imageBg = if (darkTheme) Color.Black else Color(0xFFF7F7F5)

    var showDeleteConfirm by remember { mutableStateOf(false) }
    var deleteInProgress by remember { mutableStateOf(false) }
    var currentPage by remember { mutableIntStateOf(0) }
    var screenHeightPx by remember { mutableIntStateOf(0) }

    // 同步当前页以供外层取用（避免在 Box lambda 之外访问 currentImg）
    var currentImgSync by remember { mutableStateOf<CollectedImage?>(null) }

    // 锁定状态栏顶部高度：进入页面取一次，不随隐藏/显示变化（顶栏始终位于状态栏显示时的位置）。
    // 注意：WindowInsets.statusBars.asPaddingValues() 是 State<PaddingValues>，不能直接用于 modifier；
    // 但首次组合时状态栏尚未隐藏（DisposableEffect 还没跑），用它取一次值再 remember 锁死即可。
    val density = LocalDensity.current
    val statusBarsInitialTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val statusBarsTopDp = remember { statusBarsInitialTop }
    val topBarTopDp = statusBarsTopDp + 6.dp

    // 面板双态：默认收起，点一下图片展开
    var panelOpen by remember { mutableStateOf(false) }

    // ===== 状态栏隐藏控制 =====
    DisposableEffect(view) {
        val window = (context as? android.app.Activity)?.window ?: return@DisposableEffect onDispose {}
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, view)
        controller.hide(WindowInsetsCompat.Type.statusBars())
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        onDispose {
            controller.show(WindowInsetsCompat.Type.statusBars())
        }
    }

    val scope = rememberCoroutineScope()
    var lastStatusBarShowAt by remember { mutableStateOf(0L) }

    fun showStatusBarTransient() {
        val window = (context as? android.app.Activity)?.window ?: return
        val controller = WindowInsetsControllerCompat(window, view)
        controller.show(WindowInsetsCompat.Type.statusBars())
        lastStatusBarShowAt = System.currentTimeMillis()
        scope.launch {
            delay(3000)
            if (System.currentTimeMillis() - lastStatusBarShowAt >= 2900) {
                controller.hide(WindowInsetsCompat.Type.statusBars())
            }
        }
    }

    // 顶部下滑手势监听：起手点在屏幕顶部 60dp 内且向下拖动超过 24dp → 显示状态栏
    val topSwipeZonePx = with(density) { 60.dp.toPx() }
    val swipeThresholdPx = with(density) { 24.dp.toPx() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(imageBg)
            .onSizeChanged { screenHeightPx = it.height }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var lastPos: Offset = down.position
                    var dy = 0f
                    var consumed = false
                    while (true) {
                        val ev = awaitPointerEvent()
                        val change = ev.changes.firstOrNull { it.pressed } ?: break
                        val delta = change.position - lastPos
                        lastPos = change.position
                        if (!consumed) {
                            dy += delta.y
                            if (down.position.y < topSwipeZonePx && dy > swipeThresholdPx) {
                                showStatusBarTransient()
                                consumed = true
                                change.consume()
                            }
                        }
                        if (ev.changes.none { it.pressed }) break
                    }
                }
            }
    ) {
        if (allImages.isEmpty()) return@Box

        val initialPage = allImages.indexOfFirst { it.id == imageId }.coerceAtLeast(0)
        val pagerState = rememberPagerState(
            initialPage = initialPage,
            initialPageOffsetFraction = 0f
        ) { allImages.size }

        LaunchedEffect(pagerState) {
            snapshotFlow { pagerState.currentPage }.collect { currentPage = it }
        }

        val currentImg = allImages.getOrNull(currentPage)
        currentImgSync = currentImg

        val collapsedPx = with(density) { COLLAPSED_PANEL_HEIGHT.toPx() }
        val expandedPx = (screenHeightPx * 0.45f).coerceAtLeast(collapsedPx + 1f)
        val panelRange = (expandedPx - collapsedPx).coerceAtLeast(1f)

        val animatedProgress by animateFloatAsState(
            targetValue = if (panelOpen) 1f else 0f,
            animationSpec = tween(durationMillis = 240),
            label = "panel-progress"
        )
        val panelHeightPx = collapsedPx + panelRange * animatedProgress

        // 图片可视区：高度 = 屏幕 - 当前面板高度
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(((screenHeightPx - panelHeightPx) / density.density).dp)
                .align(Alignment.TopStart)
        ) {
            var currentImageZoomed by remember { mutableStateOf(false) }
            LaunchedEffect(currentPage) { currentImageZoomed = false }

            HorizontalPager(
                state = pagerState,
                // 禁用原生拖拽。原生 Pager 只要先起 drag，晚落的第二指就无法可靠抢回 pinch。
                // 翻页改由 strictHorizontalPageSwipe 在明确识别单指水平意图后自行提交。
                userScrollEnabled = false,
                modifier = Modifier
                    .fillMaxSize()
                    .strictHorizontalPageSwipe(
                        enabled = !currentImageZoomed,
                        pageCount = allImages.size,
                        currentPage = currentPage,
                        onPageRequested = { target ->
                            scope.launch { pagerState.animateScrollToPage(target) }
                        }
                    )
            ) { page ->
                ZoomableImage(
                    img = allImages[page],
                    imageBg = imageBg,
                    onSingleTap = { panelOpen = !panelOpen },
                    onZoomStateChanged = { zoomed ->
                        if (page == currentPage) currentImageZoomed = zoomed
                    }
                )
            }
        }

        // 顶栏：使用锁定的状态栏顶部 padding（状态栏隐藏也不上移）+ 14dp 间距
        Box(
            modifier = Modifier
                .align(Alignment.TopStart)
                .fillMaxWidth()
                .padding(top = topBarTopDp)
        ) {
            DetailTopBar(
                onBack = onBack,
                onShare = { currentImg?.let { shareImage(context, it) } },
                onDelete = { showDeleteConfirm = true },
                hasImage = currentImg != null
            )
        }

        // 底部属性栏
        Box(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .height(((panelHeightPx) / density.density).dp)
                .shadow(6.dp, RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp), clip = false)
                .clip(RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp))
                .background(MaterialTheme.colorScheme.surfaceContainer)
        ) {
            DetailBottomPanel(
                img = currentImg,
                context = context,
                progress = animatedProgress,
                editable = animatedProgress > 0.85f,
                onTagsChange = { newTags -> currentImg?.let { viewModel.updateTags(it.id, newTags) } },
                modifier = Modifier.fillMaxSize()
            )
        }
    }

    BackHandler(enabled = true) {
        if (!deleteInProgress) onBack()
    }

    val deleteTarget = currentImgSync
    if (showDeleteConfirm && deleteTarget != null) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            confirmButton = {
                TextButton(
                    enabled = !deleteInProgress,
                    onClick = {
                        showDeleteConfirm = false
                        deleteInProgress = true
                        val img = deleteTarget
                        scope.launch {
                            val deleted = runCatching { viewModel.deleteImage(img.id) }
                                .getOrDefault(false)
                            deleteInProgress = false
                            if (deleted) onBack()
                            else android.widget.Toast.makeText(
                                context,
                                "删除失败，请重试",
                                android.widget.Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                ) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { showDeleteConfirm = false }) { Text("取消") } },
            title = { Text("删除这张图片？") },
            text = { Text("将立即从本地删除；下次手动同步时从云端删除，不可恢复。") }
        )
    }
}

/**
 * 可缩放图片页（简化手势）：
 * - 单击图片：切换属性面板展开/收起
 * - 双击图片：切换缩放（普通图 1x ↔ 2.5x；长图 FillWidth ↔ Fit 适应）
 * - 双指捏合：缩放 1x~4x
 * - 不再处理上下滑动（之前的手势识别在 Compose + HorizontalPager 环境下不可靠，已废弃）
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ZoomableImage(
    img: CollectedImage,
    imageBg: Color,
    onSingleTap: () -> Unit,
    onZoomStateChanged: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val absolutePath = remember(img.relativePath) {
        File(context.filesDir, img.relativePath).absolutePath
    }
    val dimensions = remember(absolutePath) { FileUtils.getImageDimensions(absolutePath) }
    val isLongImage = dimensions?.let { (w, h) -> h.toFloat() / w.toFloat() > 22f / 9f } ?: false

    var rawScale by remember(img.id) { mutableFloatStateOf(1f) }
    var scaleTarget by remember(img.id) { mutableFloatStateOf(1f) }
    var offset by remember(img.id) { mutableStateOf(Offset.Zero) }
    var fillWidthMode by remember(img.id) { mutableStateOf(false) }
    var viewportSize by remember(img.id) { mutableStateOf(IntSize.Zero) }

    /** 双击补间是否在进行。手势一介入就置 false，由手势完全接管 rawScale。 */
    var scaleAnimating by remember(img.id) { mutableStateOf(false) }

    // 放弃 animateFloatAsState：1.7 中 finishedListener 已 deprecated；改用 Animatable 手动驱动。
    // 行为：scaleTarget 变化 → animateTo 到该值 → 每帧更新 rawScale。完成时 scaleAnimating = false。
    val scaleAnim = remember(img.id) { Animatable(1f) }
    LaunchedEffect(scaleTarget) {
        // 手势接管时（缩放/拖动）掐断补间，避免抽搐
        if (!scaleAnimating) return@LaunchedEffect
        scaleAnim.animateTo(
            targetValue = scaleTarget,
            animationSpec = tween(durationMillis = 220)
        )
        scaleAnimating = false
    }
    LaunchedEffect(scaleAnim.value) {
        if (scaleAnimating) rawScale = scaleAnim.value
    }

    // graphicsLayer 紧绑 rawScale / offset，不让动画拦截造成抽搐。
    val displayScale = rawScale

    // ContentScale.Fit 下原图实际铺在屏幕内的尺寸。缩放后最多只能露出多余部分的一半，
    // 这样无论怎样拖，图片边缘都不会越过屏幕边界而露出背景。
    // overscroll > 1 表示捏合过程中暂时放宽边界：捏合时若强行钳制，锚点下的内容会被拽走，
    // 表现为贴边抽搐。松手时再用 overscroll = 1 收回来。
    fun clampOffset(
        candidate: Offset,
        forScale: Float = rawScale,
        overscroll: Float = 1f
    ): Offset {
        val (sourceW, sourceH) = dimensions ?: return Offset.Zero
        if (viewportSize.width == 0 || viewportSize.height == 0) return Offset.Zero
        val viewW = viewportSize.width.toFloat()
        val viewH = viewportSize.height.toFloat()
        val sourceAspect = sourceW.toFloat() / sourceH.toFloat()
        // 长图 FillWidth 模式下，水平充满后垂直可滚动；边界计算以充填宽度为基准。
        val (fittedW, fittedH) = if (isLongImage && fillWidthMode) {
            viewW to (viewW / sourceAspect)
        } else {
            min(viewW, viewH * sourceAspect) to min(viewH, viewW / sourceAspect)
        }
        // 「内容尚未溢出该轴」时该项为 0，乘 overscroll 仍是 0，缩放时表现就是这一边完全锁死。
        // 所以额外给一个按视口比例的绝对额度，让贴边/未溢出的轴在捏合过程中也能跟一点手；
        // 松手时 overscroll = 1f，额度归零，由 settleOffset() 补间收回。
        val extra = (overscroll - 1f).coerceAtLeast(0f) * min(viewW, viewH) * 0.06f
        val maxX = max(0f, (fittedW * forScale - viewW) / 2f) * overscroll + extra
        val maxY = max(0f, (fittedH * forScale - viewH) / 2f) * overscroll + extra
        return Offset(
            x = candidate.x.coerceIn(-maxX, maxX),
            y = candidate.y.coerceIn(-maxY, maxY)
        )
    }

    // 只在 zoomed 状态真正翻转时回填外层 Pager，避免每帧重建协程
    val zoomedNow = rawScale > 1.01f || fillWidthMode
    LaunchedEffect(zoomedNow, img.id) {
        onZoomStateChanged(zoomedNow)
    }

    val scope = rememberCoroutineScope()
    var settleJob by remember(img.id) { mutableStateOf<Job?>(null) }
    /** 双击缩回 1x 时递增；下面 LaunchedEffect 观察这个 token 启动 offset 补间。 */
    var shrinkSettleToken by remember(img.id) { mutableIntStateOf(0) }

    // 双击缩回 1x 时 offset 同步补间到 Zero，与 scaleAnimating 同长 (220ms)，看起来平滑回中。
    LaunchedEffect(shrinkSettleToken, img.id) {
        if (shrinkSettleToken == 0) return@LaunchedEffect
        val from = offset
        settleJob?.cancel()
        settleJob = scope.launch {
            animate(0f, 1f, animationSpec = tween(durationMillis = 220)) { t, _ ->
                offset = Offset(lerp(from.x, 0f, t), lerp(from.y, 0f, t))
            }
            settleJob = null
        }
    }

    // 松手后把捏合期间放宽的边界收回来。
    // 用补间而不是直接赋值，否则贴边捏合松手时图片会硬跳一下（最多半屏）。
    fun settleOffset() {
        settleJob?.cancel()
        val from = offset
        val to = clampOffset(from)
        if ((from - to).getDistance() < 0.5f) {
            offset = to
            settleJob = null
            return
        }
        settleJob = scope.launch {
            animate(0f, 1f, animationSpec = tween(durationMillis = 180)) { t, _ ->
                offset = Offset(lerp(from.x, to.x, t), lerp(from.y, to.y, t))
            }
            settleJob = null
        }
    }

    val gestureModifier = Modifier.pointerInput(img.id, viewportSize) {
        // graphicsLayer 的 pivot 是 composable 中心，实际变换为
        //     screen(p) = C + offset + (p - C) * scale
        // 因此锚点公式必须显式带上 C。漏掉 C 时，偏移量会多出 C * (k - 1)：
        // k = 1 时恰好为 0（刚捏下去看着正常），k 一大就整体偏半屏，且每帧重算 —— 就是抽搐。
        val center = Offset(viewportSize.width / 2f, viewportSize.height / 2f)

        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            // 新手势开始时取消仍在跑的 settle 补间，避免与新手势冲突
            settleJob?.cancel()
            var firstPointerId = down.id
            // 单指平移基准。保持为 down 点；越过 slop 后插值从 down 推进，跳跃在抬指之前不会发生。
            var lastSinglePosition = down.position
            var pinchActive = false
            var panActive = false
            // 进入缩放那一刻冻结的四个基准值，必须【同源】——都取第二根手指落下那一帧。
            // 若拿「进入时的 scale」去乘「上一帧的 span 之比」，缩放就只剩最后一帧的增量，
            // 历史全部丢弃，表现为双指捏不动。
            var spanBase = 0f
            var scaleBase = 1f
            var offsetBase = Offset.Zero
            var focusBase = Offset.Zero
            // pinch 期间两根手指的 id，用于正确识别 pinch->单指的尾巴
            var pinchIds: Set<PointerId> = emptySet()
            // 本次手势是否发生过 pinch（或平移）。settle 吸附段只在该情况下执行：
            // 纯 tap 手势若也执行吸附，会把 commitTap 刚写的 scaleTarget 踩回 1f，
            // 表现为双击放大无反应（同一事件批次内两次写，最终值 1f，动画不启动）。
            var gestureTransformed = false

            while (true) {
                val event = awaitPointerEvent()
                val pressed = event.changes.filter { it.pressed }
                if (pressed.isEmpty()) break

                // 多指永远进入缩放；re-baseline 吸收第一指此前的移动
                if (pressed.size >= 2) {
                    val p1 = pressed[0].position
                    val p2 = pressed[1].position
                    val distance = kotlin.math.hypot(p1.x - p2.x, p1.y - p2.y).toFloat()
                    val focus = Offset((p1.x + p2.x) / 2f, (p1.y + p2.y) / 2f)
                    if (!pinchActive) {
                        pinchActive = true
                        panActive = false
                        scaleAnimating = false      // 手势接管，掐断双击补间
                        gestureTransformed = true
                        spanBase = distance
                        scaleBase = rawScale
                        offsetBase = offset
                        focusBase = focus
                        pinchIds = pressed.take(2).map { it.id }.toSet()
                    }
                    if (spanBase > 1f && distance > 1f) {
                        val newScale = (scaleBase * (distance / spanBase)).coerceIn(1f, 8f)
                        val k = newScale / scaleBase
                        // 锚点保持：让「进入缩放那一刻 focusBase 下方的内容」始终贴在当前 focus 下方。
                        val nextOffset = focus - center - (focusBase - center - offsetBase) * k
                        rawScale = newScale
                        scaleTarget = newScale
                        // 捏合期间放宽边界，避免钳制把锚点内容拽走导致贴边抽搐；松手时收回。
                        offset = clampOffset(nextOffset, newScale, overscroll = 1.5f)
                    }
                    event.changes.forEach { it.consume() }
                    continue
                }

                // pinch->单指过渡：剩余手指是 pinch 期间的任意一根则继续静默，不启动平移。
                val change = pressed.first()
                if (pinchActive && change.id in pinchIds) {
                    pinchActive = false
                    spanBase = 0f
                    lastSinglePosition = change.position
                    continue
                }

                // 新手指（不是 pinch 尾巴）也不消费，让 tap 判断发生。
                if (change.id != firstPointerId) {
                    firstPointerId = change.id
                    lastSinglePosition = change.position
                    panActive = false
                }

                val moved = change.position - lastSinglePosition
                val movedAbs = kotlin.math.hypot(moved.x, moved.y)

                // 放大图里：单指过 touchSlop 后才插值跟随。
                if (rawScale > 1.01f && !panActive && movedAbs >= viewConfiguration.touchSlop) {
                    panActive = true
                    gestureTransformed = true
                    scaleAnimating = false          // 手势接管，掐断双击补间
                }
                if (panActive && rawScale > 1.01f) {
                    lastSinglePosition = change.position
                    change.consume()
                    offset = clampOffset(offset + moved)
                }
                // 未激活平移时【不能】推进基准。moved 必须是相对 down 点的累积位移，
                // 否则它永远只是单帧增量（120Hz 下手指 1000px/s 也才 ~8px），
                // 永远够不到 8dp 的 touchSlop，结果是正常速度拖不动、只有甩才行。
                // 不推进则越过 slop 那一帧会把累积位移一次性补回，与原生 scroll 行为一致。
            }

            // 轻微回缩时吸附回原始适配状态，同时归零偏移。
            // 【只在发生过 pinch/pan 的手势结束时执行】：纯 tap 若也执行，
            // scaleTarget = 1f 会把 commitTap 刚写的双击目标踩掉（同一事件批次，最终值 1f），
            // LaunchedEffect(scaleTarget) 的 key 无变化，动画不启动 —— 双击无反应。
            if (gestureTransformed) {
                if (rawScale <= 1.01f) {
                    rawScale = 1f
                    scaleTarget = 1f
                    offset = Offset.Zero
                } else {
                    settleOffset()       // 收回捏合期放宽的边界，180ms 补间
                }
            }
        }
    }

    // 单击/双击自己实现，换取「抬起即响应」。
    // detectTapGestures 的 onTap 要等满 viewConfiguration.doubleTapTimeoutMillis（系统默认 300ms）
    // 确认不是双击后才回调；放在「切换属性面板」这种大块 UI 变化上，延迟非常明显。
    var lastTapTime by remember(img.id) { mutableLongStateOf(0L) }
    var lastTapPos by remember(img.id) { mutableStateOf(Offset.Zero) }
    val doubleTapWindowMs = 280L
    val doubleTapSlopPx = 48f * density.density

    // 单击延迟执行：抬起时不立即 toggle 面板，等过双击窗口期才确认是单击。
    // 窗口期内若检测到第二次抬手，singleTapFiring 置 false，下方 LaunchedEffect 跑完 delay
    // 会看到这个标志而不调 onSingleTap，实现"双击不 toggle 面板"。
    //
    // 之所以不在 commitTap 内直接 launch delay：tapModifier 的 awaitEachGesture 是受限
    // suspending scope，不允许 launch 普通协程。改用 token 触发 Composable 层 LaunchedEffect。
    var singleTapFiring by remember(img.id) { mutableStateOf(false) }
    var singleTapToken by remember(img.id) { mutableIntStateOf(0) }

    fun commitTap(pos: Offset, uptime: Long) {
        val isDouble = singleTapFiring &&
            uptime - lastTapTime < doubleTapWindowMs &&
            (pos - lastTapPos).getDistance() < doubleTapSlopPx
        if (isDouble) {
            // 取消正在排队的单击任务（不 ++ token，让 LaunchedEffect 跑完 delay 后看到
            // singleTapFiring = false 而不调用 onSingleTap）
            singleTapFiring = false
            lastTapTime = 0L
            lastTapPos = Offset.Zero      // 避免 stale pos 影响下一轮判定
            if (isLongImage) {
                fillWidthMode = !fillWidthMode
            } else {
                val target = if (rawScale > 1.5f) 1f else 3f
                scaleTarget = target
                scaleAnimating = true      // LaunchedEffect 看到后 animateTo + 灌回 rawScale
                if (target == 1f) {
                    // 缩回 1x 时 offset 同步补间到 Zero，避免图片瞬间"跳回中央"。
                    // 不能在 commitTap 内直接 launch：tapModifier 的 awaitEachGesture 是受限
                    // suspending scope，不允许任意 launch。改为递增 token，由下面 Composable
                    // 层的 LaunchedEffect 在合法 scope 里启动动画。
                    shrinkSettleToken++
                }
            }
        } else {
            lastTapTime = uptime
            lastTapPos = pos
            singleTapFiring = true
            singleTapToken++              // 触发 LaunchedEffect 启动单击排队
        }
    }

    // 单击排队：等过双击窗口期才真正调用 onSingleTap，期间被双击分支取消则不调用。
    // 用 lastTapTime + lastTapPos 而非捕获局部变量：双击分支会改这两个值，本协程看到时
    // 即可识别"期间已有新 tap"，但因为 singleTapFiring 也被置 false，所以这层判断只是双保险。
    LaunchedEffect(singleTapToken, img.id) {
        if (singleTapToken == 0) return@LaunchedEffect
        val capturedTime = lastTapTime
        val capturedPos = lastTapPos
        delay(doubleTapWindowMs)
        if (singleTapFiring && lastTapTime == capturedTime && lastTapPos == capturedPos) {
            onSingleTap()
            singleTapFiring = false
        }
    }

    // key 里不要放 rawScale：捏合时它逐帧变化，会让 pointerInput 每帧取消重启。
    // isLongImage 决定双击走哪个分支，属于行为差异，保留为 key。
    val tapModifier = Modifier.pointerInput(img.id, isLongImage) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val downPos = down.position
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed) {
                    commitTap(change.position, change.uptimeMillis)
                    break
                }
                // 移动过就不算 tap，直接丢弃这次按下
                if ((change.position - downPos).getDistance() >= viewConfiguration.touchSlop) break
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(imageBg)
            .onSizeChanged { viewportSize = it }
    ) {
        if (isLongImage && fillWidthMode) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
            ) {
                AsyncImage(
                    model = remember(absolutePath) {
                        ImageRequest.Builder(context).data(absolutePath).size(Size.ORIGINAL).build()
                    },
                    contentDescription = null,
                    contentScale = ContentScale.FillWidth,
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(gestureModifier)
                        .then(tapModifier)
                        .graphicsLayer {
                            scaleX = displayScale
                            scaleY = displayScale
                            translationX = offset.x
                            translationY = offset.y
                        }
                )
            }
        } else {
            AsyncImage(
                model = remember(absolutePath) {
                    ImageRequest.Builder(context).data(absolutePath).size(Size.ORIGINAL).build()
                },
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .then(gestureModifier)
                    .then(tapModifier)
                    .graphicsLayer {
                        scaleX = displayScale
                        scaleY = displayScale
                        translationX = offset.x
                        translationY = offset.y
                    }
            )
        }
    }
}

/**
 * 受控翻页：完全绕开 Pager 自己的 drag 状态机。
 *
 * 只有确认“单指 + 等待第二指窗口结束 + 位移过 slop + 水平夹角约 ±22°”才在松手时翻页。
 * 第二指任意时刻加入都会取消本次翻页候选，交还给图片 pinch。
 */
private fun Modifier.strictHorizontalPageSwipe(
    enabled: Boolean,
    pageCount: Int,
    currentPage: Int,
    onPageRequested: (Int) -> Unit
): Modifier = pointerInput(enabled, pageCount, currentPage) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        var multiTouch = false
        var directionLocked = false
        var horizontalIntent = false
        var lastDx = 0f
        var lastDy = 0f

        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val pressed = event.changes.filter { it.pressed }
            if (pressed.isEmpty()) break
            if (!enabled) continue

            // 多指永远不是翻页；不消费，由图片自身的 pinch 分支完整处理。
            if (pressed.size >= 2) {
                multiTouch = true
                continue
            }
            if (multiTouch) continue

            val change = pressed.first()
            val dx = change.position.x - down.position.x
            val dy = change.position.y - down.position.y
            lastDx = dx
            lastDy = dy
            val adx = abs(dx)
            val ady = abs(dy)

            // 原生 Pager 已永久禁用，翻页只在抬手时提交；所以无需赌第二指的落点时差。
            // 第二指只要在这次手势结束前出现，multiTouch 就会取消翻页候选。
            if (!directionLocked && max(adx, ady) >= viewConfiguration.touchSlop) {
                directionLocked = true
                horizontalIntent = adx >= ady * 2.5f
            }

            // 一旦确认这是候选横划，消费移动以免它同时触发图片单击。
            if (directionLocked && horizontalIntent) {
                change.consume()
            }
        }

        if (enabled && !multiTouch && directionLocked && horizontalIntent) {
            val target = when {
                lastDx <= -viewConfiguration.touchSlop && abs(lastDx) >= abs(lastDy) * 2.5f -> currentPage + 1
                lastDx >= viewConfiguration.touchSlop && abs(lastDx) >= abs(lastDy) * 2.5f -> currentPage - 1
                else -> currentPage
            }.coerceIn(0, pageCount - 1)
            if (target != currentPage) onPageRequested(target)
        }
    }
}

private fun shareImage(context: Context, img: CollectedImage) {
    val file = File(context.filesDir, img.relativePath)
    if (!file.exists()) return
    try {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = img.mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "分享图片"))
    } catch (_: Exception) {
    }
}