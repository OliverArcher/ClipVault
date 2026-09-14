package com.oliverarcher.clipvault.ui.navigation

import androidx.annotation.DrawableRes
import com.oliverarcher.clipvault.ui.icon.AppIcons

sealed class Screen(val route: String, val label: String, @DrawableRes val iconRes: Int) {
    data object Gallery : Screen("gallery", "主页", AppIcons.galleryRes)
    data object Privacy : Screen("privacy", "隐私", AppIcons.privacyRes)
    data object Settings : Screen("settings", "设置", AppIcons.settingRes)
}

const val ROUTE_SEARCH = "search"
const val ROUTE_DETAIL = "detail/{imageId}/{scope}"

fun detailRoute(imageId: String, scope: String = "public") = "detail/$imageId/$scope"
