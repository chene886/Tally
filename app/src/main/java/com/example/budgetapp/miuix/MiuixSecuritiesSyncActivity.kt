package com.example.budgetapp.miuix

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.example.budgetapp.database.AppDatabase
import com.example.budgetapp.database.AssetAccount
import com.example.budgetapp.securities.ThsSecuritiesSync
import com.example.budgetapp.util.PrivacyMaskManager
import com.example.budgetapp.util.ThemeConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 证券账户同步（同花顺投资账本官方 MCP，只读）设置页。
 * 同时承接 OAuth 回调 budgetapp://oauth。
 */
class MiuixSecuritiesSyncActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeConfig.applyNightMode(this)
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        MiuixViewStyler.applySystemBars(this)
        handleOAuthRedirect(intent)
        setContent {
            MiuixSecuritiesSyncScreen(onBack = { finish() })
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleOAuthRedirect(intent)
    }

    private fun handleOAuthRedirect(intent: Intent?) {
        val data: Uri = intent?.data ?: return
        if (data.scheme == "budgetapp" && data.host == "oauth") {
            ThsSecuritiesSync.handleRedirect(this, data) { ok, message ->
                runOnUiThread {
                    Toast.makeText(this, message, Toast.LENGTH_LONG).show()
                    if (ok) recreate()
                }
            }
        }
    }

    companion object {
        @JvmStatic
        fun start(context: Context) {
            context.startActivity(Intent(context, MiuixSecuritiesSyncActivity::class.java))
        }
    }
}

@Composable
private fun MiuixSecuritiesSyncScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val activity = context as? ComponentActivity
    val colors = MiuixTheme.colorScheme
    var refreshTick by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var assets by remember { mutableStateOf<List<AssetAccount>>(emptyList()) }

    val connected = remember(refreshTick) { ThsSecuritiesSync.isConnected(context) }
    val lastSync = remember(refreshTick) { ThsSecuritiesSync.lastSyncTime(context) }
    val lastError = remember(refreshTick) { ThsSecuritiesSync.lastError(context) }
    val diagnostic = remember(refreshTick) { ThsSecuritiesSync.lastDiagnostic(context) }
    var showDiagnostic by remember { mutableStateOf(false) }
    val boundId = remember(refreshTick) { ThsSecuritiesSync.boundAssetId(context) }
    val todayProfit = remember(refreshTick) { ThsSecuritiesSync.todayProfit(context) }
    val todayPct = remember(refreshTick) { ThsSecuritiesSync.todayProfitPct(context) }

    LaunchedEffect(refreshTick) {
        assets = withContext(Dispatchers.IO) {
            AppDatabase.getDatabase(context).assetAccountDao().getAllAssetsSync()
                .filter { it.type == 0 }
        }
    }

    fun toast(msg: String) = Toast.makeText(context, msg, Toast.LENGTH_LONG).show()

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp)
    ) {
        item {
            Spacer(modifier = Modifier.height(12.dp))
            Row(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "‹ 返回",
                    fontSize = 16.sp,
                    color = colors.primary,
                    modifier = Modifier.clickable { onBack() }.padding(vertical = 8.dp)
                )
            }
            Text(
                text = "证券账户同步",
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                color = colors.onSurface
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "通过同花顺投资账本官方 MCP（只读授权）同步证券账户总资产。" +
                    "使用前请先在同花顺投资账本中同步你的券商账户。授权 Token 经系统 Keystore 加密保存在本机。",
                fontSize = 13.sp,
                color = colors.onSurfaceVariantSummary
            )
            Spacer(modifier = Modifier.height(16.dp))
        }

        item {
            MiuixSubPageCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = if (connected) "已连接同花顺投资账本" else "未连接",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurface
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    val syncText = if (lastSync > 0) {
                        "上次同步：" + SimpleDateFormat("MM-dd HH:mm", Locale.CHINA)
                            .format(Date(lastSync))
                    } else {
                        "尚未同步"
                    }
                    Text(text = syncText, fontSize = 13.sp, color = colors.onSurfaceVariantSummary)
                    if (todayProfit != null) {
                        val pctText = if (todayPct != null) {
                            String.format(Locale.CHINA, "（%+.2f%%）", todayPct)
                        } else ""
                        Text(
                            text = String.format(Locale.CHINA, "今日涨跌：%+.2f%s", todayProfit, pctText),
                            fontSize = 13.sp,
                            color = if (todayProfit >= 0) {
                                androidx.compose.ui.graphics.Color(0xFFE53935)
                            } else {
                                androidx.compose.ui.graphics.Color(0xFF43A047)
                            }
                        )
                    }
                    if (lastError.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "最近错误：$lastError",
                            fontSize = 12.sp,
                            color = androidx.compose.ui.graphics.Color(0xFFE53935)
                        )
                    }
                    if (diagnostic.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Row {
                            TextButton(
                                text = if (showDiagnostic) "收起诊断信息" else "查看诊断信息",
                                onClick = { showDiagnostic = !showDiagnostic }
                            )
                            Spacer(modifier = Modifier.padding(horizontal = 6.dp))
                            TextButton(
                                text = "复制诊断信息",
                                onClick = {
                                    val clipboard = context.getSystemService(
                                        android.content.Context.CLIPBOARD_SERVICE
                                    ) as android.content.ClipboardManager
                                    clipboard.setPrimaryClip(
                                        android.content.ClipData.newPlainText(
                                            "ths-mcp-diagnostic", diagnostic
                                        )
                                    )
                                    toast("诊断信息已复制，可粘贴发回定位（数值已打码）")
                                }
                            )
                        }
                        if (showDiagnostic) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = diagnostic,
                                fontSize = 11.sp,
                                color = colors.onSurfaceVariantSummary
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    Row {
                        if (!connected) {
                            TextButton(
                                text = if (busy) "处理中…" else "连接同花顺投资账本",
                                enabled = !busy && activity != null,
                                onClick = {
                                    busy = true
                                    ThsSecuritiesSync.startConnect(activity!!) { ok, message ->
                                        activity.runOnUiThread {
                                            busy = false
                                            if (!ok) toast(message)
                                            refreshTick++
                                        }
                                    }
                                }
                            )
                        } else {
                            TextButton(
                                text = if (busy) "同步中…" else "立即同步",
                                enabled = !busy,
                                onClick = {
                                    busy = true
                                    ThsSecuritiesSync.syncNow(context) { _, message ->
                                        activity?.runOnUiThread {
                                            busy = false
                                            toast(message)
                                            refreshTick++
                                        }
                                    }
                                }
                            )
                            Spacer(modifier = Modifier.padding(horizontal = 6.dp))
                            TextButton(
                                text = "断开连接",
                                enabled = !busy,
                                onClick = {
                                    busy = true
                                    ThsSecuritiesSync.disconnect(context) { _, message ->
                                        activity?.runOnUiThread {
                                            busy = false
                                            toast(message)
                                            refreshTick++
                                        }
                                    }
                                }
                            )
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = "持仓明细在资产页查看：展开绑定同步的证券资产项下方的「持仓明细」即可看到每只股票的市值、涨跌与占比，以及闲置资金。",
                fontSize = 13.sp,
                color = colors.onSurfaceVariantSummary
            )
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = "同步写入的资产项（点选切换，分类随该资产项）",
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.onSurface
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "未绑定时首次同步会自动新建「证券账户」资产项；之后可在此改绑到已有资产。",
                fontSize = 12.sp,
                color = colors.onSurfaceVariantSummary
            )
            Spacer(modifier = Modifier.height(8.dp))
        }

        items(assets, key = { it.id }) { asset ->
            MiuixSubPageCard(modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            ThsSecuritiesSync.setBoundAssetId(context, asset.id)
                            toast("已绑定到「${asset.name}」")
                            refreshTick++
                        }
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = asset.name.orEmpty(),
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onSurface
                        )
                        val cat = asset.assetCategory.orEmpty()
                        Text(
                            text = if (cat.isEmpty()) "未分类" else cat,
                            fontSize = 12.sp,
                            color = colors.onSurfaceVariantSummary
                        )
                    }
                    Text(
                        text = if (asset.id == boundId) "已绑定" else "绑定",
                        fontSize = 14.sp,
                        color = colors.primary
                    )
                }
            }
        }
    }
}
