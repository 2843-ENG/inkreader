package com.inkreader.app.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudQueue
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.inkreader.app.AppContainer
import com.inkreader.app.ui.library.LibraryScreen
import com.inkreader.app.ui.settings.SettingsScreen
import com.inkreader.app.ui.webdav.WebDavScreen

private data class TabItem(
    val label: String,
    val icon: ImageVector,
    val activeIcon: ImageVector
)

private val tabs = listOf(
    TabItem("书架", Icons.Outlined.MenuBook, Icons.Rounded.MenuBook),
    TabItem("云端", Icons.Outlined.CloudQueue, Icons.Rounded.CloudQueue),
    TabItem("设置", Icons.Outlined.Settings, Icons.Rounded.Settings)
)

@Composable
fun AppRoot(container: AppContainer) {
    var tab by remember { mutableIntStateOf(0) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            NavigationBar(
                containerColor = MaterialTheme.colorScheme.surface,
                tonalElevation = 0.dp
            ) {
                tabs.forEachIndexed { index, item ->
                    val selected = tab == index
                    NavigationBarItem(
                        selected = selected,
                        onClick = { tab = index },
                        icon = {
                            Icon(
                                imageVector = if (selected) item.activeIcon else item.icon,
                                contentDescription = item.label
                            )
                        },
                        label = {
                            Text(item.label, fontSize = 11.sp)
                        },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = MaterialTheme.colorScheme.primary,
                            selectedTextColor = MaterialTheme.colorScheme.primary,
                            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            indicatorColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)
                        )
                    )
                }
            }
        }
    ) { padding ->
        Box(
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(bottom = padding.calculateBottomPadding()),
            contentAlignment = Alignment.TopCenter
        ) {
            // 平板 / 横屏下不要把内容拉满整屏：限制一个最大宽度并居中，
            // 否则列表、卡片、进度条都会被拉成很长的横条。
            Box(
                Modifier
                    .widthIn(max = 1040.dp)
                    .fillMaxWidth()
                    .fillMaxHeight()
            ) {
                AnimatedContent(
                    targetState = tab,
                    transitionSpec = {
                        fadeIn(tween(180)) togetherWith fadeOut(tween(120))
                    },
                    label = "tab"
                ) { index ->
                    when (index) {
                        0 -> LibraryScreen(container)
                        1 -> WebDavScreen(container)
                        else -> SettingsScreen(container)
                    }
                }
            }
        }
    }
}
