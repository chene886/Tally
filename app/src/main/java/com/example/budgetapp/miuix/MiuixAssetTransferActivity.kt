package com.example.budgetapp.miuix

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.lifecycle.ViewModelProvider
import com.example.budgetapp.database.AppDatabase
import com.example.budgetapp.database.AssetAccount
import com.example.budgetapp.database.AssetSubItem
import com.example.budgetapp.util.CurrencyUtils
import com.example.budgetapp.util.ExchangeRateManager
import com.example.budgetapp.util.HapticUtils
import com.example.budgetapp.util.ThemeConfig
import com.example.budgetapp.viewmodel.FinanceViewModel
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.extra.SuperDropdown
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.util.Locale

/**
 * Full-screen Miuix page for transferring balance between two asset accounts ("资产转移").
 */
class MiuixAssetTransferActivity : ComponentActivity() {

    private lateinit var viewModel: FinanceViewModel

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeConfig.applyNightMode(this)
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        MiuixViewStyler.applySystemBars(this)

        viewModel = ViewModelProvider(this)[FinanceViewModel::class.java]
        val prefillToAssetId = intent.getIntExtra(EXTRA_TO_ASSET_ID, -1)
        val prefillAmount = intent.getDoubleExtra(EXTRA_PREFILL_AMOUNT, 0.0)
        val prefillNote = intent.getStringExtra(EXTRA_PREFILL_NOTE) ?: ""
        val sourceBounds = CardSourceBounds.readFromIntent(intent)
        CardSourceBounds.disableActivityTransition(this, isOpen = true)

        setContent {
            MiuixCardExpandContainer(
                sourceBounds = sourceBounds,
                onDismissed = {
                    finish()
                    CardSourceBounds.disableActivityTransition(this@MiuixAssetTransferActivity, isOpen = false)
                }
            ) { controller ->
                MiuixAssetTransferScreen(
                    viewModel = viewModel,
                    prefillToAssetId = prefillToAssetId,
                    prefillAmount = prefillAmount,
                    prefillNote = prefillNote,
                    onFinish = { controller.dismiss() }
                )
            }
        }
    }

    companion object {
        private const val EXTRA_TO_ASSET_ID = "extra_to_asset_id"
        private const val EXTRA_PREFILL_AMOUNT = "extra_prefill_amount"
        private const val EXTRA_PREFILL_NOTE = "extra_prefill_note"

        @JvmStatic
        fun start(context: Context) {
            context.startActivity(Intent(context, MiuixAssetTransferActivity::class.java))
        }

        @JvmStatic
        fun startFromBounds(context: Context, bounds: CardSourceBounds?) {
            val intent = Intent(context, MiuixAssetTransferActivity::class.java).apply {
                bounds?.writeToIntent(this)
            }
            context.startActivity(intent)
            if (bounds != null && context is Activity) {
                CardSourceBounds.disableActivityTransition(context, isOpen = true)
            }
        }

        @JvmStatic
        @JvmOverloads
        fun startForRepayment(
            context: Context,
            targetAssetId: Int,
            prefillAmount: Double,
            note: String = ""
        ) {
            val intent = Intent(context, MiuixAssetTransferActivity::class.java).apply {
                putExtra(EXTRA_TO_ASSET_ID, targetAssetId)
                putExtra(EXTRA_PREFILL_AMOUNT, prefillAmount)
                putExtra(EXTRA_PREFILL_NOTE, note)
            }
            context.startActivity(intent)
        }
    }
}

private fun sanitizeTransferDecimal(input: String): String {
    val sb = StringBuilder()
    var hasDot = false
    for (ch in input) {
        if (ch in '0'..'9') {
            sb.append(ch)
        } else if (ch == '.' && !hasDot) {
            hasDot = true
            if (sb.isEmpty()) sb.append('0')
            sb.append(ch)
        }
    }
    return sb.toString()
}

@Composable
private fun MiuixAssetTransferScreen(
    viewModel: FinanceViewModel,
    prefillToAssetId: Int = -1,
    prefillAmount: Double = 0.0,
    prefillNote: String = "",
    onFinish: () -> Unit
) {
    val context = LocalContext.current
    val hostView = LocalView.current
    val allAssets by viewModel.allAssets.observeAsState(emptyList())

    val prefs = remember { context.getSharedPreferences("app_prefs", Context.MODE_PRIVATE) }
    val isCurrencyEnabled = remember { prefs.getBoolean("enable_currency", false) }

    // 转移端点：无子项的资产项整体 + 手动子项（证券持仓子项由同步维护，不参与）
    val subItemsLive by remember {
        AppDatabase.getDatabase(context).assetSubItemDao().getAllLive()
    }.observeAsState(emptyList())
    class Endpoint(val asset: AssetAccount, val sub: AssetSubItem?, val label: String)
    val endpoints = remember(allAssets, subItemsLive) {
        val subsByAsset = subItemsLive.orEmpty().groupBy { it.assetId }
        buildList {
            allAssets.forEach { acc ->
                val sym = if (!acc.currencySymbol.isNullOrEmpty()) acc.currencySymbol else "¥"
                val subs = subsByAsset[acc.id].orEmpty()
                if (subs.isEmpty()) {
                    add(Endpoint(acc, null, "${acc.name} ($sym${String.format(Locale.US, "%.2f", acc.amount)})"))
                } else {
                    subs.filter { it.source == AssetSubItem.SOURCE_MANUAL }.forEach { sub ->
                        add(
                            Endpoint(
                                acc, sub,
                                "${acc.name} / ${sub.name} (${com.example.budgetapp.database.AssetSubItemManager.effectiveCurrency(sub, acc)}${String.format(Locale.US, "%.2f", sub.amount)})"
                            )
                        )
                    }
                }
            }
        }
    }
    val fromItems = remember(endpoints) {
        buildList {
            add("请选择转出账户/子项")
            endpoints.forEach { add(it.label) }
        }
    }
    val toItems = remember(endpoints) {
        buildList {
            add("请选择转入账户/子项")
            endpoints.forEach { add(it.label) }
        }
    }

    var fromIndex by remember { mutableIntStateOf(0) }
    var toIndex by remember { mutableIntStateOf(0) }
    var amountText by remember {
        mutableStateOf(if (prefillAmount > 0.005) String.format(Locale.US, "%.2f", prefillAmount) else "")
    }
    var discountText by remember { mutableStateOf("") }
    var noteText by remember { mutableStateOf(prefillNote) }
    var conversionHint by remember { mutableStateOf<String?>(null) }
    var prefillApplied by remember { mutableStateOf(false) }

    LaunchedEffect(endpoints, prefillToAssetId) {
        if (!prefillApplied && prefillToAssetId > 0 && endpoints.isNotEmpty()) {
            prefillApplied = true
            val targetIdx = endpoints.indexOfFirst { it.asset.id == prefillToAssetId && it.sub == null }
            if (targetIdx >= 0) {
                toIndex = targetIdx + 1
            }
            val defaultAssetId = com.example.budgetapp.util.AssistantConfig(context).defaultAssetId
            val defIdx = endpoints.indexOfFirst {
                it.asset.id == defaultAssetId && it.sub == null && it.asset.id != prefillToAssetId
            }
            if (defIdx >= 0) {
                fromIndex = defIdx + 1
            } else {
                val firstNormal = endpoints.indexOfFirst {
                    it.asset.type == 0 && it.sub == null && it.asset.id != prefillToAssetId
                }
                if (firstNormal >= 0) fromIndex = firstNormal + 1
            }
        }
    }

    // 实时货币转换提示（只要转出与转入账户币种不同即显示，不再受 singleCurrencyMode 限制）
    LaunchedEffect(fromIndex, toIndex, amountText, endpoints) {
        if (fromIndex <= 0 || toIndex <= 0) {
            conversionHint = null
            return@LaunchedEffect
        }
        val fromEp = endpoints.getOrNull(fromIndex - 1)
        val toEp = endpoints.getOrNull(toIndex - 1)
        val fromAcc = fromEp?.asset
        val toAcc = toEp?.asset
        val amount = amountText.trim().toDoubleOrNull()
        if (fromAcc == null || toAcc == null || amount == null || amount <= 0.0) {
            conversionHint = null
            return@LaunchedEffect
        }
        val fromSym = if (fromEp?.sub != null)
            com.example.budgetapp.database.AssetSubItemManager.effectiveCurrency(fromEp.sub, fromAcc)
        else if (!fromAcc.currencySymbol.isNullOrEmpty()) fromAcc.currencySymbol else "¥"
        val toSym = if (toEp?.sub != null)
            com.example.budgetapp.database.AssetSubItemManager.effectiveCurrency(toEp.sub, toAcc)
        else if (!toAcc.currencySymbol.isNullOrEmpty()) toAcc.currencySymbol else "¥"
        val fromCode = ExchangeRateManager.symbolToCurrencyCode(fromSym)
        val toCode = ExchangeRateManager.symbolToCurrencyCode(toSym)
        if (fromCode == toCode) {
            conversionHint = null
            return@LaunchedEffect
        }
        val syncRate = ExchangeRateManager.getEffectiveRateSync(context, fromCode, toCode)
        conversionHint = String.format(
            Locale.CHINA,
            "约等于 %s%.2f（汇率 1 %s ≈ %s %s）",
            toSym, amount * syncRate, fromCode, ExchangeRateManager.formatRate(syncRate), toCode
        )
        val rateManager = ExchangeRateManager(context)
        rateManager.getExchangeRate(fromCode, toCode, object : ExchangeRateManager.ExchangeRateCallback {
            override fun onSuccess(rate: Double) {
                val converted = amount * rate
                conversionHint = String.format(
                    Locale.CHINA,
                    "约等于 %s%.2f（汇率 1 %s = %s %s）",
                    toSym, converted, fromCode, ExchangeRateManager.formatRate(rate), toCode
                )
            }

            override fun onError(errorMessage: String) {
                // 保留本地缓存/参考汇率预览，不清空
            }
        })
    }

    MiuixAdaptiveScaffold(
        title = "资产转移",
        onBack = onFinish
    ) { innerPadding, listState ->
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = innerPadding.calculateTopPadding() + 8.dp,
                bottom = innerPadding.calculateBottomPadding() + 32.dp
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                SmallTitle(text = "转移账户")
                MiuixSubPageCard(modifier = Modifier.fillMaxWidth()) {
                    SuperDropdown(
                        title = "转出账户",
                        items = fromItems,
                        selectedIndex = fromIndex.coerceIn(0, fromItems.lastIndex),
                        onSelectedIndexChange = {
                            HapticUtils.tick(hostView)
                            fromIndex = it
                        }
                    )
                    SuperDropdown(
                        title = "转入账户",
                        items = toItems,
                        selectedIndex = toIndex.coerceIn(0, toItems.lastIndex),
                        onSelectedIndexChange = {
                            HapticUtils.tick(hostView)
                            toIndex = it
                        }
                    )
                }
            }

            item {
                SmallTitle(text = "转账信息")
                MiuixSubPageCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        TextField(
                            value = amountText,
                            onValueChange = { amountText = sanitizeTransferDecimal(it) },
                            label = "转账金额",
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.fillMaxWidth()
                        )
                        val hint = conversionHint
                        if (!hint.isNullOrEmpty()) {
                            Text(
                                text = hint,
                                fontSize = 12.sp,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                modifier = Modifier.padding(horizontal = 4.dp)
                            )
                        }
                        TextField(
                            value = discountText,
                            onValueChange = { discountText = sanitizeTransferDecimal(it) },
                            label = "优惠金额（选填）",
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.fillMaxWidth()
                        )
                        TextField(
                            value = noteText,
                            onValueChange = { noteText = it },
                            label = "备注（选填）",
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            item {
                Spacer(modifier = Modifier.height(4.dp))
                TextButton(
                    text = "确认转移",
                    onClick = {
                        if (fromIndex <= 0 || toIndex <= 0) {
                            HapticUtils.reject(hostView)
                            Toast.makeText(context, "请选择转出和转入账户/子项", Toast.LENGTH_SHORT).show()
                            return@TextButton
                        }
                        if (fromIndex == toIndex) {
                            HapticUtils.reject(hostView)
                            Toast.makeText(context, "转出和转入不能相同", Toast.LENGTH_SHORT).show()
                            return@TextButton
                        }
                        val amount = amountText.trim().toDoubleOrNull()
                        if (amount == null || amount <= 0.0) {
                            HapticUtils.reject(hostView)
                            Toast.makeText(context, "请输入有效的转账金额", Toast.LENGTH_SHORT).show()
                            return@TextButton
                        }
                        var discount = 0.0
                        if (discountText.trim().isNotEmpty()) {
                            val parsedDiscount = discountText.trim().toDoubleOrNull()
                            if (parsedDiscount == null || parsedDiscount < 0.0) {
                                HapticUtils.reject(hostView)
                                Toast.makeText(context, "优惠金额格式不正确", Toast.LENGTH_SHORT).show()
                                return@TextButton
                            }
                            if (parsedDiscount >= amount) {
                                HapticUtils.reject(hostView)
                                Toast.makeText(context, "优惠金额不能大于或等于转账金额", Toast.LENGTH_SHORT).show()
                                return@TextButton
                            }
                            discount = parsedDiscount
                        }
                        val fromEndpoint = endpoints.getOrNull(fromIndex - 1)
                        val toEndpoint = endpoints.getOrNull(toIndex - 1)
                        if (fromEndpoint == null || toEndpoint == null) {
                            HapticUtils.reject(hostView)
                            Toast.makeText(context, "账户信息加载中，请重试", Toast.LENGTH_SHORT).show()
                            return@TextButton
                        }
                        viewModel.transferEndpoints(
                            fromEndpoint.asset, fromEndpoint.sub?.id ?: 0,
                            toEndpoint.asset, toEndpoint.sub?.id ?: 0,
                            amount, discount, noteText.trim()
                        )
                        HapticUtils.confirm(hostView)
                        Toast.makeText(context, "资产转移成功", Toast.LENGTH_SHORT).show()
                        onFinish()
                    },
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}
