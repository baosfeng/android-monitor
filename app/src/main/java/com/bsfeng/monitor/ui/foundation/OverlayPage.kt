package com.bsfeng.monitor.ui.foundation

// 整屏覆盖页的唯一骨架：背景铺到系统栏之下、页头避让状态栏、内容避让手势条。
// 页面只关心「页头画什么、内容画什么」，不再各拼一遍 Box/Column/inset。

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag

/**
 * 整屏覆盖页骨架（push 屏 / 二级页）。
 *
 * 为什么要有它：状态栏避让、导航栏避让、渐变底铺满这三件事，以前是每个覆盖页自己拼
 * （`Box(pageBackdrop) + 页头 + Column(weight(1f))`）。漏一层的后果是实打实的：
 * 验证器页返回键压进状态栏；验证器与额度设置页头铺了不透明底色，页面被切成
 * 「白导航条 + 下面渐变」两段。页面不该为这三件事负责。
 *
 * 约定：
 * - 页头放在 [head]，骨架负责 `statusBarsPadding()`；页头保持透明（渐变透出）就是沉浸式，
 *   想铺色的页头自己铺，骨架不加底色；
 * - 内容放在 [content]，骨架负责 `navigationBarsPadding()`，滚到底的按钮不会被手势条压住；
 * - [contentModifier] 接页面自己的 padding / verticalScroll / testTag（锚点仍挂在内容上）；
 * - [overlay] 放浮在整屏之上的东西（toast / 确认框），拿到 BoxScope 才对齐得了
 *   （toast 默认贴底居中，页内内容列里没有这个对齐能力）。
 */
@Composable
fun OverlayPage(
    modifier: Modifier = Modifier,
    screenTag: String? = null,
    contentModifier: Modifier = Modifier,
    contentArrangement: Arrangement.Vertical = Arrangement.Top,
    head: @Composable () -> Unit,
    // overlay 放在 content 之前：content 是尾随 lambda，必须是最后一个参数。
    overlay: (@Composable BoxScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Box(
        modifier
            .fillMaxSize()
            .pageBackdrop()
            .then(if (screenTag != null) Modifier.testTag(screenTag) else Modifier),
    ) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxWidth().statusBarsPadding()) { head() }
            Column(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .navigationBarsPadding()
                    .then(contentModifier),
                verticalArrangement = contentArrangement,
                content = content,
            )
        }
        if (overlay != null) overlay()
    }
}
