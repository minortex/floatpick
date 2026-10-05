package io.github.minortex.floatpick

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

private data class AboutLink(val title: String, val subtitle: String, val url: String)

private val LICENSE_LINKS = listOf(
    AboutLink(
        title = "GNU GPL v3",
        subtitle = "本应用自身代码的许可",
        url = "https://www.gnu.org/licenses/gpl-3.0.txt",
    ),
    AboutLink(
        title = "GPL 链接例外 / Linking Exception",
        subtitle = "允许与 QNN 等独立模块链接",
        url = "https://github.com/minortex/floatpick/blob/main/LICENSE-EXCEPTION",
    ),
    AboutLink(
        title = "Apache License 2.0",
        subtitle = "PaddlePaddle PP-OCRv6 / AndroidX",
        url = "https://www.apache.org/licenses/LICENSE-2.0",
    ),
    AboutLink(
        title = "Qualcomm AI Stack License",
        subtitle = "Qualcomm QNN / QAIRT 专有许可",
        url = "https://softwarecenter.qualcomm.com/api/download/software/licenses/ai_model_hub/v1/LICENSE.pdf",
    ),
)

private val NOTICE_LINKS = listOf(
    AboutLink(
        title = "第三方声明 / Third-Party Notices",
        subtitle = "Qualcomm QNN Notice File、PP-OCRv6 等",
        url = "https://github.com/minortex/floatpick/blob/main/THIRD_PARTY_NOTICES.md",
    ),
    AboutLink(
        title = "源码仓库 / Source Code",
        subtitle = "github.com/minortex/floatpick",
        url = "https://github.com/minortex/floatpick",
    ),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            TopAppBar(
                title = { Text("关于") },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
                    }
                },
            )
        },
    ) { inner ->
        Column(
            modifier = Modifier
                .padding(top = inner.calculateTopPadding())
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 16.dp)
                .padding(bottom = inner.calculateBottomPadding() + 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AppInfoCard()

            SectionLabel("开源许可")
            LinkCard(LICENSE_LINKS) { openUrl(ctx, it.url) }

            SectionLabel("声明与源码")
            LinkCard(NOTICE_LINKS) { openUrl(ctx, it.url) }

            Text(
                "本应用内嵌 Qualcomm QNN 运行库（专有，object code 形式），并使用 " +
                    "PaddlePaddle PP-OCRv6 模型。本项目自身代码以 GPL-3.0 开源，并附 " +
                    "GPLv3 §7 链接例外。以上内容不构成法律意见。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

@Composable
private fun AppInfoCard() {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text("悬浮取词 Lite", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Text(
                "版本 ${BuildConfig.VERSION_NAME}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "只保留悬浮球取词与复制弹窗，全部在本机处理。",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 4.dp),
    )
}

@Composable
private fun LinkCard(links: List<AboutLink>, onOpen: (AboutLink) -> Unit) {
    Card {
        Column {
            links.forEach { link ->
                ListItem(
                    modifier = Modifier.clickable { onOpen(link) },
                    headlineContent = { Text(link.title) },
                    supportingContent = { Text(link.subtitle) },
                    leadingContent = { Icon(LocalIcons.Layers, null) },
                    trailingContent = { Icon(LocalIcons.ChevronRight, null) },
                )
            }
        }
    }
}

private fun openUrl(ctx: Context, url: String) {
    runCatching {
        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    }.onFailure {
        android.widget.Toast.makeText(
            ctx,
            "无法打开链接：$url",
            android.widget.Toast.LENGTH_LONG,
        ).show()
    }
}

/**
 * "关于"页作为独立 Activity，交由系统管理返回栈与页面切换动画，
 * 不再在 MainActivity 里自己维护状态 / BackHandler / 过渡动画。
 */
class AboutActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }
        setContent {
            FloatPickTheme {
                AboutScreen(onBack = { finish() })
            }
        }
    }
}
