package com.oliverarcher.clipvault.ui.detail

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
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
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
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
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * 详情页（三星相册风格交互）：
 * - 默认显示系统状态栏与顶部操作按钮，单击图片同步隐藏/显示两者（纯看图沉浸）
 * - 默认隐藏底部详情卡片，上滑实时拉出、下滑（图片区或卡片区均可）实时隐藏
 * - 左右滑动实时跟手切图（详情卡片展开时同样支持左右切图）
 * - 双指捏合缩放 1x~8x，双击缩放（普通图 1x↔3x，长图 FillWidth↔Fit）
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ImageDetailScreen(
    imageId: String,
    scope: DetailScope = DetailScope.Public,
    onBack: () -> Unit,
    viewModel: ImageDetailViewModel = hiltViewModel()
) {
    val allImages by (
        if (scope == DetailScope.Private) viewModel.privateImages
        else viewModel.publicImages
    ).collectAsStateWithLifecycle()
    val context = LocalContext.current
    val view = LocalView.current
    val density = LocalDensity.current
    val darkTheme = isSystemInDarkTheme()
    val imageBg = if (darkTheme) Color.Black else Color(0xFFF7F7F5)
    val coroutineScope = rememberCoroutineScope()

    var showDeleteConfirm by remember { mutableStateOf(false) }
    var deleteInProgress by remember { mutableStateOf(false) }
    var currentPage by remember { mutableIntStateOf(0) }
    var screenHeightPx by remember { mutableIntStateOf(0) }
    var currentImgSync by remember { mutableStateOf<CollectedImage?>(null) }

    // 默认显示状态栏与顶部按钮，单击图片同步切换
    var chromeVisible by remember { mutableStateOf(true) }

    // 锁定状态栏高度，避免单击隐藏状态栏时顶栏在淡出动画期间上下跳动
    val currentStatusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    var lockedStatusBarTop by remember { mutableStateOf(currentStatusBarTop) }
    if (currentStatusBarTop > 0.dp && lockedStatusBarTop != currentStatusBarTop) {
        lockedStatusBarTop = currentStatusBarTop
    }
    val topBarTopDp = lockedStatusBarTop + 6.dp

    // 底部详情卡片进度：0f 完全隐藏，1f 完全展开
    var panelProgress by remember { mutableFloatStateOf(0f) }
    var panelSettleJob by remember { mutableStateOf<Job?>(null) }

    fun animatePanelTo(open: Boolean) {
        panelSettleJob?.cancel()
        if (open) chromeVisible = true
        val from = panelProgress
        val target = if (open) 1f else 0f
        if (abs(from - target) < 0.002f) {
            panelProgress = target
            panelSettleJob = null
            return
        }
        panelSettleJob = coroutineScope.launch {
            animate(
                initialValue = from,
                targetValue = target,
                animationSpec = spring(
                    stiffness = Spring.StiffnessMediumLow,
                    dampingRatio = Spring.DampingRatioNoBouncy
                )
            ) { value, _ ->
                panelProgress = value
            }
            panelSettleJob = null
        }
    }

    // 系统状态栏控制：进入与退出恢复显示，运行期间与 chromeVisible 保持一致
    DisposableEffect(view) {
        val window = (context as? android.app.Activity)?.window ?: return@DisposableEffect onDispose {}
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, view)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        onDispose {
            controller.show(WindowInsetsCompat.Type.statusBars())
        }
    }

    LaunchedEffect(chromeVisible, view) {
        val window = (context as? android.app.Activity)?.window ?: return@LaunchedEffect
        val controller = WindowInsetsControllerCompat(window, view)
        if (chromeVisible) {
            controller.show(WindowInsetsCompat.Type.statusBars())
        } else {
            controller.hide(WindowInsetsCompat.Type.statusBars())
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(imageBg)
            .onSizeChanged { screenHeightPx = it.height }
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

        val minExpandedPx = with(density) { 260.dp.toPx() }
        val expandedPx = max(screenHeightPx * 0.45f, minExpandedPx)
        val panelHeightPx = expandedPx * panelProgress
        val imageAreaHeightPx = max(0f, screenHeightPx - panelHeightPx)

        var currentImageZoomed by remember { mutableStateOf(false) }
        LaunchedEffect(currentPage) { currentImageZoomed = false }

        // 图片区：默认铺满全屏，详情卡片上滑时平滑上移让出空间
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (screenHeightPx > 0) Modifier.height((imageAreaHeightPx / density.density).dp)
                    else Modifier.fillMaxSize()
                )
                .align(Alignment.TopStart)
        ) {
            HorizontalPager(
                state = pagerState,
                userScrollEnabled = false,
                modifier = Modifier
                    .fillMaxSize()
                    .unifiedDetailGestures(
                        pagerState = pagerState,
                        pageCount = allImages.size,
                        zoomed = currentImageZoomed,
                        panelProgress = panelProgress,
                        expandedPx = expandedPx,
                        onPanelDragStart = { panelSettleJob?.cancel() },
                        onPanelProgressChange = { panelProgress = it },
                        onPanelSettle = { open -> animatePanelTo(open) },
                        onScrollToPage = { target ->
                            coroutineScope.launch {
                                pagerState.animateScrollToPage(
                                    page = target,
                                    animationSpec = spring(
                                        stiffness = Spring.StiffnessMediumLow,
                                        dampingRatio = Spring.DampingRatioNoBouncy
                                    )
                                )
                            }
                        }
                    )
            ) { page ->
                ZoomableImage(
                    img = allImages[page],
                    imageBg = imageBg,
                    onSingleTap = { chromeVisible = !chromeVisible },
                    onZoomStateChanged = { zoomed ->
                        if (page == currentPage) currentImageZoomed = zoomed
                    }
                )
            }
        }

        // 悬浮顶栏：与系统状态栏同步淡入淡出，不影响图片布局
        AnimatedVisibility(
            visible = chromeVisible,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(180)),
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

        // 底部详情卡片：隐藏时不占空间；展开时卡片自身也支持下滑跟手关闭
        if (panelProgress > 0.005f) {
            val latestPanelProgress by rememberUpdatedState(panelProgress)
            val latestExpandedPx by rememberUpdatedState(expandedPx)
            val flingThresholdPx = with(density) { 450.dp.toPx() }

            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .height((panelHeightPx / density.density).dp)
                    .shadow(6.dp, RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp), clip = false)
                    .clip(RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .pointerInput(Unit) {
                        val velocityTracker = VelocityTracker()
                        awaitEachGesture {
                            val down = awaitFirstDown(
                                requireUnconsumed = false,
                                pass = PointerEventPass.Initial
                            )
                            velocityTracker.resetTracking()
                            velocityTracker.addPosition(down.uptimeMillis, down.position)
                            val startProgress = latestPanelProgress
                            var workingProgress = startProgress
                            var lastPos = down.position
                            var dragging = false

                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                val pressed = event.changes.filter { it.pressed }
                                if (pressed.isEmpty()) break
                                if (pressed.size >= 2) break

                                val change = pressed.first()
                                velocityTracker.addPosition(change.uptimeMillis, change.position)
                                if (!dragging) {
                                    val dx = change.position.x - down.position.x
                                    val dy = change.position.y - down.position.y
                                    if (abs(dy) >= viewConfiguration.touchSlop && abs(dy) > abs(dx)) {
                                        dragging = true
                                        panelSettleJob?.cancel()
                                        workingProgress = latestPanelProgress
                                        lastPos = change.position
                                    }
                                }
                                if (dragging) {
                                    val deltaY = change.position.y - lastPos.y
                                    lastPos = change.position
                                    val range = latestExpandedPx.coerceAtLeast(1f)
                                    workingProgress = (workingProgress - deltaY / range).coerceIn(0f, 1f)
                                    panelProgress = workingProgress
                                    change.consume()
                                }
                            }

                            if (dragging) {
                                val vy = velocityTracker.calculateVelocity().y
                                val open = DetailGestureMath.resolvePanelOpenTarget(
                                    startProgress = startProgress,
                                    currentProgress = workingProgress,
                                    velocityY = vy,
                                    flingVelocityThreshold = flingThresholdPx
                                )
                                animatePanelTo(open)
                            }
                        }
                    }
            ) {
                DetailBottomPanel(
                    img = currentImg,
                    context = context,
                    progress = panelProgress,
                    editable = panelProgress > 0.85f,
                    onTagsChange = { newTags -> currentImg?.let { viewModel.updateTags(it.id, newTags) } },
                    onRetryAi = {
                        currentImg?.let { target ->
                            if (!viewModel.retryAi(target.id)) {
                                Toast.makeText(context, "请先在设置中配置云端 AI API", Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }

    BackHandler(enabled = true) {
        when {
            panelProgress > 0.05f -> animatePanelTo(false)
            !deleteInProgress -> onBack()
        }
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
                        coroutineScope.launch {
                            val deleted = runCatching { viewModel.deleteImage(img.id) }
                                .getOrDefault(false)
                            deleteInProgress = false
                            if (deleted) onBack()
                            else Toast.makeText(
                                context,
                                "删除失败，请重试",
                                Toast.LENGTH_SHORT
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
 * 详情页统一跟手手势调度器：
 * - 单指越过 touchSlop 时按 ±45° 锁死方向（左右跟手切图 vs 上下跟手拉卡片）
 * - 第二指落下时立即让位给图片双指捏合缩放，并把半途翻页/卡片平滑复原
 * - 放大态与长图阅读态下放行全部事件给图片自身处理
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Modifier.unifiedDetailGestures(
    pagerState: PagerState,
    pageCount: Int,
    zoomed: Boolean,
    panelProgress: Float,
    expandedPx: Float,
    onPanelDragStart: () -> Unit,
    onPanelProgressChange: (Float) -> Unit,
    onPanelSettle: (Boolean) -> Unit,
    onScrollToPage: (Int) -> Unit
): Modifier {
    val latestPageCount by rememberUpdatedState(pageCount)
    val latestZoomed by rememberUpdatedState(zoomed)
    val latestPanelProgress by rememberUpdatedState(panelProgress)
    val latestExpandedPx by rememberUpdatedState(expandedPx)
    val latestOnPanelDragStart by rememberUpdatedState(onPanelDragStart)
    val latestOnPanelProgressChange by rememberUpdatedState(onPanelProgressChange)
    val latestOnPanelSettle by rememberUpdatedState(onPanelSettle)
    val latestOnScrollToPage by rememberUpdatedState(onScrollToPage)

    val density = LocalDensity.current
    val flingThresholdPx = with(density) { 450.dp.toPx() }

    return pointerInput(pagerState) {
        val velocityTracker = VelocityTracker()
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            velocityTracker.resetTracking()
            velocityTracker.addPosition(down.uptimeMillis, down.position)

            var lastPos = down.position
            var axis = DragAxis.NONE
            var multiTouch = false
            val startPage = pagerState.currentPage
            val startPanelProgress = latestPanelProgress
            var workingPanelProgress = startPanelProgress

            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val pressed = event.changes.filter { it.pressed }
                if (pressed.isEmpty()) break

                if (pressed.size >= 2) {
                    if (!multiTouch) {
                        multiTouch = true
                        when (axis) {
                            DragAxis.HORIZONTAL_PAGE -> latestOnScrollToPage(startPage)
                            DragAxis.VERTICAL_PANEL -> latestOnPanelSettle(startPanelProgress >= 0.5f)
                            DragAxis.NONE -> Unit
                        }
                        axis = DragAxis.NONE
                    }
                    continue
                }
                if (multiTouch || latestZoomed) continue

                val change = pressed.first()
                velocityTracker.addPosition(change.uptimeMillis, change.position)

                if (axis == DragAxis.NONE) {
                    val dx = change.position.x - down.position.x
                    val dy = change.position.y - down.position.y
                    axis = DetailGestureMath.decideDragAxis(
                        dx = dx,
                        dy = dy,
                        touchSlop = viewConfiguration.touchSlop,
                        panelProgress = latestPanelProgress
                    )
                    if (axis != DragAxis.NONE) {
                        if (axis == DragAxis.VERTICAL_PANEL) {
                            latestOnPanelDragStart()
                            workingPanelProgress = latestPanelProgress
                        }
                        lastPos = change.position
                    }
                }

                when (axis) {
                    DragAxis.HORIZONTAL_PAGE -> {
                        val deltaX = change.position.x - lastPos.x
                        lastPos = change.position
                        if (deltaX != 0f) {
                            pagerState.dispatchRawDelta(-deltaX)
                        }
                        change.consume()
                    }
                    DragAxis.VERTICAL_PANEL -> {
                        val deltaY = change.position.y - lastPos.y
                        lastPos = change.position
                        val range = latestExpandedPx.coerceAtLeast(1f)
                        workingPanelProgress = (workingPanelProgress - deltaY / range).coerceIn(0f, 1f)
                        latestOnPanelProgressChange(workingPanelProgress)
                        change.consume()
                    }
                    DragAxis.NONE -> Unit
                }
            }

            if (!multiTouch) {
                when (axis) {
                    DragAxis.HORIZONTAL_PAGE -> {
                        val vx = velocityTracker.calculateVelocity().x
                        val target = DetailGestureMath.resolveTargetPage(
                            startPage = startPage,
                            currentPage = pagerState.currentPage,
                            currentPageOffsetFraction = pagerState.currentPageOffsetFraction,
                            pageCount = latestPageCount,
                            velocityX = vx,
                            flingVelocityThreshold = flingThresholdPx
                        )
                        latestOnScrollToPage(target)
                    }
                    DragAxis.VERTICAL_PANEL -> {
                        val vy = velocityTracker.calculateVelocity().y
                        val open = DetailGestureMath.resolvePanelOpenTarget(
                            startProgress = startPanelProgress,
                            currentProgress = workingPanelProgress,
                            velocityY = vy,
                            flingVelocityThreshold = flingThresholdPx
                        )
                        latestOnPanelSettle(open)
                    }
                    DragAxis.NONE -> Unit
                }
            }
        }
    }
}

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
    val dimensions by produceState<Pair<Int, Int>?>(initialValue = null, key1 = absolutePath) {
        value = withContext(Dispatchers.IO) { FileUtils.getImageDimensions(absolutePath) }
    }
    val isLongImage = dimensions?.let { (w, h) -> h.toFloat() / w.toFloat() > 22f / 9f } ?: false

    var rawScale by remember(img.id) { mutableFloatStateOf(1f) }
    var scaleTarget by remember(img.id) { mutableFloatStateOf(1f) }
    var offset by remember(img.id) { mutableStateOf(Offset.Zero) }
    var fillWidthMode by remember(img.id) { mutableStateOf(false) }
    var viewportSize by remember(img.id) { mutableStateOf(IntSize.Zero) }
    var scaleAnimating by remember(img.id) { mutableStateOf(false) }

    val scaleAnim = remember(img.id) { Animatable(1f) }
    LaunchedEffect(scaleTarget) {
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

    val displayScale = rawScale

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
        val (fittedW, fittedH) = if (isLongImage && fillWidthMode) {
            viewW to (viewW / sourceAspect)
        } else {
            min(viewW, viewH * sourceAspect) to min(viewH, viewW / sourceAspect)
        }
        val extra = (overscroll - 1f).coerceAtLeast(0f) * min(viewW, viewH) * 0.06f
        val maxX = max(0f, (fittedW * forScale - viewW) / 2f) * overscroll + extra
        val maxY = max(0f, (fittedH * forScale - viewH) / 2f) * overscroll + extra
        return Offset(
            x = candidate.x.coerceIn(-maxX, maxX),
            y = candidate.y.coerceIn(-maxY, maxY)
        )
    }

    val zoomedNow = rawScale > 1.01f || fillWidthMode
    LaunchedEffect(zoomedNow, img.id) {
        onZoomStateChanged(zoomedNow)
    }

    val coroutineScope = rememberCoroutineScope()
    var settleJob by remember(img.id) { mutableStateOf<Job?>(null) }
    var shrinkSettleToken by remember(img.id) { mutableIntStateOf(0) }

    LaunchedEffect(shrinkSettleToken, img.id) {
        if (shrinkSettleToken == 0) return@LaunchedEffect
        val from = offset
        settleJob?.cancel()
        settleJob = coroutineScope.launch {
            animate(0f, 1f, animationSpec = tween(durationMillis = 220)) { t, _ ->
                offset = Offset(lerp(from.x, 0f, t), lerp(from.y, 0f, t))
            }
            settleJob = null
        }
    }

    fun settleOffset() {
        settleJob?.cancel()
        val from = offset
        val to = clampOffset(from)
        if ((from - to).getDistance() < 0.5f) {
            offset = to
            settleJob = null
            return
        }
        settleJob = coroutineScope.launch {
            animate(0f, 1f, animationSpec = tween(durationMillis = 180)) { t, _ ->
                offset = Offset(lerp(from.x, to.x, t), lerp(from.y, to.y, t))
            }
            settleJob = null
        }
    }

    val gestureModifier = Modifier.pointerInput(img.id, viewportSize, dimensions, fillWidthMode) {
        val center = Offset(viewportSize.width / 2f, viewportSize.height / 2f)

        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            settleJob?.cancel()
            var firstPointerId = down.id
            var lastSinglePosition = down.position
            var pinchActive = false
            var panActive = false
            var spanBase = 0f
            var scaleBase = 1f
            var offsetBase = Offset.Zero
            var focusBase = Offset.Zero
            var pinchIds: Set<PointerId> = emptySet()
            var gestureTransformed = false

            while (true) {
                val event = awaitPointerEvent()
                val pressed = event.changes.filter { it.pressed }
                if (pressed.isEmpty()) break

                if (pressed.size >= 2) {
                    val p1 = pressed[0].position
                    val p2 = pressed[1].position
                    val distance = kotlin.math.hypot(p1.x - p2.x, p1.y - p2.y).toFloat()
                    val focus = Offset((p1.x + p2.x) / 2f, (p1.y + p2.y) / 2f)
                    if (!pinchActive) {
                        pinchActive = true
                        panActive = false
                        scaleAnimating = false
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
                        val nextOffset = focus - center - (focusBase - center - offsetBase) * k
                        rawScale = newScale
                        scaleTarget = newScale
                        offset = clampOffset(nextOffset, newScale, overscroll = 1.5f)
                    }
                    event.changes.forEach { it.consume() }
                    continue
                }

                val change = pressed.first()
                if (pinchActive && change.id in pinchIds) {
                    pinchActive = false
                    spanBase = 0f
                    lastSinglePosition = change.position
                    continue
                }

                if (change.id != firstPointerId) {
                    firstPointerId = change.id
                    lastSinglePosition = change.position
                    panActive = false
                }

                val moved = change.position - lastSinglePosition
                val movedAbs = kotlin.math.hypot(moved.x, moved.y)

                if (rawScale > 1.01f && !panActive && movedAbs >= viewConfiguration.touchSlop) {
                    panActive = true
                    gestureTransformed = true
                    scaleAnimating = false
                }
                if (panActive && rawScale > 1.01f) {
                    lastSinglePosition = change.position
                    change.consume()
                    offset = clampOffset(offset + moved)
                }
            }

            if (gestureTransformed) {
                if (rawScale <= 1.01f) {
                    rawScale = 1f
                    scaleTarget = 1f
                    offset = Offset.Zero
                } else {
                    settleOffset()
                }
            }
        }
    }

    var lastTapTime by remember(img.id) { mutableLongStateOf(0L) }
    var lastTapPos by remember(img.id) { mutableStateOf(Offset.Zero) }
    val doubleTapWindowMs = 280L
    val doubleTapSlopPx = 48f * density.density

    var singleTapFiring by remember(img.id) { mutableStateOf(false) }
    var singleTapToken by remember(img.id) { mutableIntStateOf(0) }

    fun commitTap(pos: Offset, uptime: Long) {
        val isDouble = singleTapFiring &&
            uptime - lastTapTime < doubleTapWindowMs &&
            (pos - lastTapPos).getDistance() < doubleTapSlopPx
        if (isDouble) {
            singleTapFiring = false
            lastTapTime = 0L
            lastTapPos = Offset.Zero
            if (isLongImage) {
                fillWidthMode = !fillWidthMode
            } else {
                val target = if (rawScale > 1.5f) 1f else 3f
                scaleTarget = target
                scaleAnimating = true
                if (target == 1f) {
                    shrinkSettleToken++
                }
            }
        } else {
            lastTapTime = uptime
            lastTapPos = pos
            singleTapFiring = true
            singleTapToken++
        }
    }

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

    val tapModifier = Modifier.pointerInput(img.id, isLongImage) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val downPos = down.position
            while (true) {
                val event = awaitPointerEvent()
                if (event.changes.count { it.pressed } >= 2) break
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (change.isConsumed) break
                if (!change.pressed) {
                    commitTap(change.position, change.uptimeMillis)
                    break
                }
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
