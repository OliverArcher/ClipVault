package com.oliverarcher.clipvault.ui.icon

import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.painterResource
import com.oliverarcher.clipvault.R

/**
 * 集中映射 icons8 资源，保证全 App 图标一致。来源见设置页底部声明。
 *
 * 文件存放在 `app/src/main/res/drawable/ic_*.png`，命名按 icons8 原始功能命名：
 * - ic_gallery / ic_privacy / ic_setting：侧栏与顶栏
 * - ic_back / ic_delete / ic_share / ic_sync：详情页与操作
 */
object AppIcons {
    @DrawableRes val galleryRes: Int = R.drawable.ic_gallery
    @DrawableRes val privacyRes: Int = R.drawable.ic_privacy
    @DrawableRes val settingRes: Int = R.drawable.ic_setting
    @DrawableRes val backRes: Int = R.drawable.ic_back
    @DrawableRes val deleteRes: Int = R.drawable.ic_delete
    @DrawableRes val shareRes: Int = R.drawable.ic_share
    @DrawableRes val syncRes: Int = R.drawable.ic_sync

    @Composable
    fun gallery(): Painter = painterResource(galleryRes)
    @Composable
    fun privacy(): Painter = painterResource(privacyRes)
    @Composable
    fun setting(): Painter = painterResource(settingRes)
    @Composable
    fun back(): Painter = painterResource(backRes)
    @Composable
    fun delete(): Painter = painterResource(deleteRes)
    @Composable
    fun share(): Painter = painterResource(shareRes)
    @Composable
    fun sync(): Painter = painterResource(syncRes)
}