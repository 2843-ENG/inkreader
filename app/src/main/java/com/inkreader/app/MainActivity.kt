package com.inkreader.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.inkreader.app.data.repo.ImportResult
import com.inkreader.app.reader.ReaderActivity
import com.inkreader.app.ui.AppRoot
import com.inkreader.app.ui.theme.InkTheme
import com.inkreader.app.ui.theme.WindowBgDark
import com.inkreader.app.ui.theme.WindowBgLight
import com.inkreader.app.ui.theme.resolveDarkTheme
import com.inkreader.app.util.FileUtils

class MainActivity : ComponentActivity() {

    private val container get() = (application as InkApp).container

    /** 「用墨阅打开」传进来的文件，导入完成后置空。 */
    private var incomingUri by mutableStateOf<Uri?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        requestNotificationPermissionIfNeeded()
        incomingUri = incomingUriOf(intent)
        setContent {
            val settings by container.settings.settings.collectAsStateWithLifecycle()
            val dark = resolveDarkTheme(settings.appTheme)
            LaunchedEffect(dark) { applyAppearance(dark) }
            InkTheme(darkTheme = dark) {
                Box(Modifier.fillMaxSize()) {
                    AppRoot(container = container)
                    IncomingBookHost(
                        uri = incomingUri,
                        onConsumed = {
                            incomingUri = null
                            // 消费掉 VIEW intent，避免进程重建时重复导入
                            setIntent(Intent(this@MainActivity, MainActivity::class.java))
                        }
                    )
                }
            }
        }
    }

    /** Android 13+ 朗读通知权限。 */
    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1001)
        }
    }

    /**
     * 应用外观变化时同步「启动窗口底色」与状态栏图标明暗。
     * 窗口底色要和 Compose 主题的 background 一致，否则切到深色后会先闪一下浅色。
     */
    private fun applyAppearance(dark: Boolean) {
        window.setBackgroundDrawable(
            ColorDrawable((if (dark) WindowBgDark else WindowBgLight).toArgb())
        )
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.isAppearanceLightStatusBars = !dark
        controller.isAppearanceLightNavigationBars = !dark
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        incomingUriOf(intent)?.let { incomingUri = it }
    }

    private fun incomingUriOf(intent: Intent?): Uri? {
        if (intent == null) return null
        if (intent.action != Intent.ACTION_VIEW) return null
        return intent.data
    }
}

/**
 * 处理「打开方式」进来的书籍：复制进书架 → 直接进阅读器。
 * 导入期间盖一层轻量遮罩，避免用户以为没反应。
 */
@Composable
private fun IncomingBookHost(uri: Uri?, onConsumed: () -> Unit) {
    val context = LocalContext.current
    val container = (context.applicationContext as InkApp).container

    var busy by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }

    LaunchedEffect(uri) {
        val target = uri ?: return@LaunchedEffect
        busy = true
        name = FileUtils.resolveName(context, target)
        // 能持久授权的先拿到，后面万一还要读原文件也不至于失效
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                target,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
        val result = container.library.importFromUri(target)
        busy = false
        onConsumed()
        when (result) {
            is ImportResult.Success ->
                context.startActivity(ReaderActivity.intent(context, result.book.id))

            is ImportResult.Failure ->
                Toast.makeText(context, "打开失败：${result.message}", Toast.LENGTH_LONG).show()
        }
    }

    if (!busy) return

    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0x66000000)),
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier
                .padding(horizontal = 36.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(MaterialTheme.colorScheme.surface)
                .padding(horizontal = 26.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(22.dp),
                strokeWidth = 2.dp,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.height(14.dp))
            Text(
                text = "正在打开",
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 14.sp
            )
            if (name.isNotBlank()) {
                Spacer(Modifier.height(5.dp))
                Text(
                    text = name,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 11.5.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
