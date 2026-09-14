package com.oliverarcher.clipvault.ui.navigation

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.NavType
import androidx.navigation.navArgument
import com.oliverarcher.clipvault.ui.detail.DetailScope
import com.oliverarcher.clipvault.ui.detail.ImageDetailScreen
import com.oliverarcher.clipvault.ui.gallery.GalleryScreen
import com.oliverarcher.clipvault.ui.privacy.PrivacyScreen
import com.oliverarcher.clipvault.ui.search.SearchScreen
import com.oliverarcher.clipvault.ui.settings.SettingsScreen
import kotlinx.coroutines.launch

@Composable
fun AppNavigation(navController: NavHostController = rememberNavController()) {
    val drawerState = rememberDrawerState(androidx.compose.material3.DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    // 详情页的全屏看图 / 缩放手势不与全局侧栏共享边缘滑动。
    val drawerGesturesEnabled = currentRoute != ROUTE_DETAIL

    val menuItems = listOf(Screen.Gallery, Screen.Privacy, Screen.Settings)
    val popFromEntry: (NavBackStackEntry) -> Unit = { sourceEntry ->
        // AnimatedContent 在退出期间仍保留旧页面。只允许当前栈顶页面执行自己的返回，
        // 防止过期的按钮回调把 Gallery 根路由继续弹掉。
        if (
            navController.currentBackStackEntry == sourceEntry &&
            navController.previousBackStackEntry != null
        ) {
            navController.popBackStack()
        }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        gesturesEnabled = drawerGesturesEnabled,
        // 显式指定 scrim 颜色，避免 Material3 默认 scrim 在深色主题下被黑色背景盖住下面内容。
        scrimColor = androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.55f),
        drawerContent = {
            // Material 默认 360dp，缩窄 25% 到 270dp；内容布局先保持不动。
            ModalDrawerSheet(
                drawerState = drawerState,
                modifier = Modifier.width(270.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        "ClipVault",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    menuItems.forEach { screen ->
                        NavigationDrawerItem(
                            label = { Text(screen.label) },
                            selected = currentRoute == screen.route,
                            onClick = {
                                // 必须先把抽屉完全关闭再跳转。
                                // 使用 snapTo(Closed) 同步强制拉下 scrim，让它跳发重绘后再 navigate。
                                scope.launch {
                                    drawerState.snapTo(androidx.compose.material3.DrawerValue.Closed)
                                    navController.navigate(screen.route) {
                                        launchSingleTop = true
                                        popUpTo(Screen.Gallery.route)
                                    }
                                }
                            },
                            icon = {
                                Icon(
                                    painter = androidx.compose.ui.res.painterResource(screen.iconRes),
                                    contentDescription = screen.label,
                                    modifier = Modifier.size(20.dp)
                                )
                            },
                            modifier = Modifier.padding(vertical = 4.dp)
                        )
                    }
                }
            }
        }
    ) {
        NavHost(
            navController = navController,
            startDestination = Screen.Gallery.route,
            // Navigation Compose 2.8.5 默认让退出页面继续存在并可点击 700ms。
            // 返回后左上角菜单与 Settings 返回键位置重合，会误触旧页面并把根路由弹空。
            popEnterTransition = { EnterTransition.None },
            popExitTransition = { ExitTransition.None }
        ) {
            composable(Screen.Gallery.route) {
                GalleryScreen(
                    onImageClick = { imageId ->
                        navController.navigate(detailRoute(imageId, scope = "public"))
                    },
                    onSearchClick = { navController.navigate(ROUTE_SEARCH) },
                    onMenuClick = { scope.launch { drawerState.open() } }
                )
            }
            composable(Screen.Privacy.route) {
                PrivacyScreen(
                    onImageClick = { imageId ->
                        navController.navigate(detailRoute(imageId, scope = "private"))
                    },
                    onMenuClick = { scope.launch { drawerState.open() } }
                )
            }
            composable(ROUTE_SEARCH) { sourceEntry ->
                SearchScreen(
                    onImageClick = { imageId ->
                        // 从搜索进入的图按当前来源默认走公开作用域（搜索结果两条都按公开处理）
                        navController.navigate(detailRoute(imageId, scope = "public"))
                    },
                    onBack = { popFromEntry(sourceEntry) }
                )
            }
            composable(
                route = ROUTE_DETAIL,
                arguments = listOf(
                    navArgument("imageId") { type = NavType.StringType },
                    navArgument("scope") { type = NavType.StringType; defaultValue = "public" }
                )
            ) { backStackEntry ->
                val imageId = backStackEntry.arguments?.getString("imageId") ?: return@composable
                val detailScope = when (backStackEntry.arguments?.getString("scope")) {
                    "private" -> DetailScope.Private
                    else -> DetailScope.Public
                }
                ImageDetailScreen(
                    imageId = imageId,
                    scope = detailScope,
                    onBack = { popFromEntry(backStackEntry) },
                    onSwipeTo = { newId ->
                        val targetScope = if (detailScope == DetailScope.Private) "private" else "public"
                        navController.navigate(detailRoute(newId, scope = targetScope)) {
                            popUpTo(Screen.Gallery.route) { saveState = true }
                            launchSingleTop = true
                        }
                    }
                )
            }
            composable(Screen.Settings.route) { sourceEntry ->
                SettingsScreen(
                    onBack = { popFromEntry(sourceEntry) }
                )
            }
        }
    }
}
