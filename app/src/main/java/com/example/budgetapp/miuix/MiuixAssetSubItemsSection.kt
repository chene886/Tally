package com.example.budgetapp.miuix

import android.graphics.Color as AndroidColor
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.example.budgetapp.database.AppDatabase
import com.example.budgetapp.database.AssetSubItem
import com.example.budgetapp.database.AssetSubItemManager
import com.example.budgetapp.util.AssetIconHelper
import com.example.budgetapp.util.HapticUtils
import java.util.Locale
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.ColorPalette
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.extra.SuperDropdown
import top.yukonga.miuix.kmp.theme.MiuixTheme

private fun sanitizeSubDecimal(input: String): String {
    val sb = StringBuilder()
    var hasDot = false
    for ((i, ch) in input.withIndex()) {
        if (ch == '-' && i == 0) sb.append(ch)
        else if (ch in '0'..'9') sb.append(ch)
        else if (ch == '.' && !hasDot) {
            hasDot = true
            if (sb.isEmpty() || sb.toString() == "-") sb.append('0')
            sb.append(ch)
        }
    }
    return sb.toString()
}

/**
 * 资产项编辑页「子项」区：添加/编辑/删除子项，编辑模式拖动手柄排序+固顶+移到最前，
 * 无规则排序入口。独立文件降低大文件编译内存。
 */
@Composable
fun AssetSubItemsSection(
    assetId: Int,
    isEdit: Boolean,
    colorOptions: List<String>,
    onSubItemsChanged: (Int, Double) -> Unit,
    onDraggingChanged: (Boolean) -> Unit = {}
) {
    val context = LocalContext.current
    val hostView = LocalView.current
    var subItems by remember(assetId) { mutableStateOf<List<AssetSubItem>>(emptyList()) }
    var subEditMode by remember(assetId) { mutableStateOf(false) }
    var draggingSubId by remember { mutableIntStateOf(0) }
    var dragOffsetY by remember { mutableStateOf(0f) }
    var dragStartIndex by remember { mutableIntStateOf(-1) }
    // 编辑模式子项列表限高容器：内部滚动，拖到上下边缘自动滚动
    val subListScroll = rememberScrollState()
    var subListHeightPx by remember { mutableStateOf(0f) }
    val density = LocalDensity.current
    val subRowHeightPx = with(density) { 60.dp.toPx() }
    LaunchedEffect(draggingSubId) {
        if (draggingSubId == 0) return@LaunchedEffect
        val edgePx = with(density) { 96.dp.toPx() }
        while (true) {
            delay(16)
            val idx = subItems.indexOfFirst { it.id == draggingSubId }
            if (idx < 0) break
            // 被拖项中心在列表窗口内的位置；贴近上下边缘时自动滚动带出未展示子项，
            // 越贴边滚得越快。subListHeightPx 必须是窗口高（见下方 onSizeChanged 位置）。
            val viewportCenter = idx * subRowHeightPx + dragOffsetY + subRowHeightPx / 2 - subListScroll.value
            val delta = when {
                subListHeightPx > 0 && viewportCenter > subListHeightPx - edgePx ->
                    8f + 22f * ((viewportCenter - (subListHeightPx - edgePx)) / edgePx).coerceIn(0f, 1f)
                viewportCenter < edgePx ->
                    -(8f + 22f * ((edgePx - viewportCenter) / edgePx).coerceIn(0f, 1f))
                else -> 0f
            }
            if (delta != 0f) {
                val consumed = subListScroll.scrollBy(delta)
                if (consumed != 0f) {
                    // 容器滚动时被拖项跟随手指；只做让位预览，不改顺序，松手才落位
                    dragOffsetY += consumed
                }
            }
        }
    }
    var showSubForm by remember { mutableStateOf(false) }
    var editingSubId by remember { mutableIntStateOf(0) }
    var subName by remember { mutableStateOf("") }
    var subAmount by remember { mutableStateOf("") }
    var subNote by remember { mutableStateOf("") }
    var subColorIndex by remember { mutableIntStateOf(0) }
    var subCustomHex by remember { mutableStateOf("#3482FF") }
    var subCustomColor by remember { mutableStateOf(Color(0xFF3482FF)) }
    var subSvg by remember { mutableStateOf("") }
    var subCurrencyIndex by remember { mutableIntStateOf(0) }
    // 行情绑定表单：0不绑定 1场内股票ETF 2场外基金 3银行理财 4年化计提
    var quoteTypeIndex by remember { mutableIntStateOf(0) }
    var quoteMarketIndex by remember { mutableIntStateOf(0) } // 0自动 1沪 2深 3港 4美
    var quoteCode by remember { mutableStateOf("") }
    var quoteShares by remember { mutableStateOf("") }
    var quoteCost by remember { mutableStateOf("") }
    var quotePrincipal by remember { mutableStateOf("") }
    var quoteRate by remember { mutableStateOf("") }
    var quoteStart by remember { mutableStateOf("") }
    val quoteTypeOptions = listOf("不绑定（手动金额）", "场内股票/ETF", "场外基金", "银行理财", "年化计提（估算）")
    val quoteMarketOptions = listOf("自动识别", "沪市", "深市", "港股", "美股")
    val currencyDisplays = remember { com.example.budgetapp.util.CurrencyUtils.CURRENCY_DISPLAY.toList() }
    val currencySymbols = remember { com.example.budgetapp.util.CurrencyUtils.CURRENCY_SYMBOLS.toList() }
    val mainHandler = remember { android.os.Handler(android.os.Looper.getMainLooper()) }
    fun reloadSubItems() {
        val id = assetId
        if (id == 0) return
        Thread {
            val list = AppDatabase.getDatabase(context).assetSubItemDao().getByAssetSync(id)
                .sortedWith(compareBy({ !it.pinned }, { it.sortOrder }, { it.id }))
            mainHandler.post {
                subItems = list
                onSubItemsChanged(list.size, list.sumOf { AssetSubItemManager.convertedToDefault(it, null) })
            }
        }.start()
    }
    fun persistSubOrder() {
        val snapshot = subItems
        Thread {
            val db = AppDatabase.getDatabase(context)
            snapshot.forEachIndexed { index, itm ->
                itm.sortOrder = index
                itm.updatedAt = System.currentTimeMillis()
                db.assetSubItemDao().update(itm)
            }
        }.start()
    }
    fun openSubForm(sub: AssetSubItem?) {
        editingSubId = sub?.id ?: 0
        subName = sub?.name.orEmpty()
        subAmount = if (sub != null) String.format(Locale.US, "%.2f", sub.amount) else ""
        subNote = sub?.note.orEmpty()
        subColorIndex = (sub?.colorType ?: 0).coerceIn(0, 3)
        val hex = sub?.customColorHex?.trim().orEmpty()
        subCustomHex = if (hex.isEmpty()) "#3482FF" else if (hex.startsWith("#")) hex else "#$hex"
        subCustomColor = try { Color(AndroidColor.parseColor(subCustomHex)) } catch (_: Exception) { Color(0xFF3482FF) }
        subSvg = sub?.svgIcon.orEmpty()
        subCurrencyIndex = currencySymbols.indexOf(
            sub?.currencySymbol?.takeIf { it.isNotEmpty() }
                ?: AssetSubItemManager.defaultCurrencySymbol()
        ).coerceAtLeast(0)
        quoteTypeIndex = (sub?.quoteType ?: 0).coerceIn(0, 4)
        quoteMarketIndex = when (sub?.quoteMarket?.lowercase()) {
            "sh" -> 1; "sz" -> 2; "hk" -> 3; "us" -> 4; else -> 0
        }
        quoteCode = sub?.quoteCode.orEmpty()
        quoteShares = if (sub != null && sub.quoteShares > 0) {
            String.format(Locale.US, "%s", sub.quoteShares.toString().trimEnd('0').trimEnd('.'))
        } else ""
        quoteCost = if (sub != null && sub.quoteCostPrice > 0) sub.quoteCostPrice.toString() else ""
        quotePrincipal = if (sub != null && sub.quotePrincipal > 0) {
            String.format(Locale.US, "%.2f", sub.quotePrincipal)
        } else ""
        quoteRate = if (sub != null && sub.quoteAnnualRate > 0) {
            String.format(Locale.US, "%s", (sub.quoteAnnualRate * 100).toString().trimEnd('0').trimEnd('.'))
        } else ""
        quoteStart = if (sub != null && sub.quoteAccrualStart > 0) {
            java.text.SimpleDateFormat("yyyy-MM-dd", Locale.CHINA)
                .format(java.util.Date(sub.quoteAccrualStart))
        } else {
            java.text.SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(java.util.Date())
        }
        showSubForm = true
    }
    LaunchedEffect(assetId) { reloadSubItems() }
                    SmallTitle(text = "子项")
                    MiuixSubPageCard(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (!isEdit || assetId == 0) {
                                Text(
                                    text = "保存账户后，可在这里添加子项（如证券持仓、银行卡内分户）；有子项后账户金额自动等于子项之和。",
                                    fontSize = 13.sp,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                )
                            } else {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = if (subItems.isEmpty()) "暂无子项" else "共 ${subItems.size} 个子项 · 合计 ${AssetSubItemManager.defaultCurrencySymbol()}${String.format(Locale.US, "%.2f", subItems.sumOf { AssetSubItemManager.convertedToDefault(it, null) })}",
                                        fontSize = 13.sp,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                    )
                                    if (subItems.size > 1) {
                                        Text(
                                            text = if (subEditMode) "完成" else "编辑",
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MiuixTheme.colorScheme.primary,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(8.dp))
                                                .clickable {
                                                    HapticUtils.tap(hostView)
                                                    subEditMode = !subEditMode
                                                }
                                                .padding(start = 8.dp, end = 0.dp, top = 4.dp, bottom = 4.dp)
                                        )
                                    }
                                }
                                Box(
                                    modifier = Modifier.fillMaxWidth()
                                        .height(0.5.dp)
                                        .background(MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.25f))
                                )
                                val rowHeightPx = subRowHeightPx
                                // 编辑与非编辑一致：限高容器内部滚动，不随子项数无限撑高；
                                // 拖动期间禁用内层滚动，外层由 onDraggingChanged 锁定。
                                Column(
                                    modifier = Modifier.fillMaxWidth()
                                        .heightIn(max = 360.dp)
                                        // 必须在 verticalScroll 之前量：之后量到的是内容总高，
                                        // 底部自动滚动的触发条件永远达不到。
                                        .onSizeChanged { subListHeightPx = it.height.toFloat() }
                                        .verticalScroll(subListScroll, enabled = draggingSubId == 0)
                                ) {
                                subItems.forEachIndexed { subIndex, sub ->
                                    val isDragging = draggingSubId == sub.id
                                    // 让位预览：被拖项持续跟随手指，途经项平移让开，顺序松手才提交
                                    val dragTargetIndex = if (draggingSubId != 0 && dragStartIndex >= 0) {
                                        (dragStartIndex + kotlin.math.round(dragOffsetY / subRowHeightPx).toInt())
                                            .coerceIn(0, subItems.lastIndex)
                                    } else -1
                                    val previewShiftY = when {
                                        isDragging -> dragOffsetY
                                        dragTargetIndex > dragStartIndex && subIndex in (dragStartIndex + 1)..dragTargetIndex -> -subRowHeightPx
                                        dragTargetIndex in 0 until dragStartIndex && subIndex in dragTargetIndex until dragStartIndex -> subRowHeightPx
                                        else -> 0f
                                    }
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(60.dp)
                                            .zIndex(if (isDragging) 1f else 0f)
                                            .graphicsLayer {
                                                translationY = previewShiftY
                                                // 阴影跟随子项 12dp 圆角形状，保留拖动浮起感，
                                                // 不再是矩形阴影露在圆角四角外
                                                shape = RoundedCornerShape(12.dp)
                                                clip = false
                                                shadowElevation = if (isDragging) 8f else 0f
                                            }
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(
                                                if (isDragging) MiuixTheme.colorScheme.surfaceContainer
                                                else Color.Transparent
                                            )
                                            .clickable(enabled = !subEditMode) {
                                                if (sub.source == AssetSubItem.SOURCE_THS) {
                                                    Toast.makeText(context, "持仓子项由同花顺同步维护，不能手动修改", Toast.LENGTH_SHORT).show()
                                                } else {
                                                    openSubForm(sub)
                                                }
                                            }
                                            .padding(start = 0.dp, end = 0.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = (if (sub.pinned) "📌 " else "") + sub.name.orEmpty(),
                                                fontSize = 15.sp, maxLines = 1
                                            )
                                            Text(
                                                text = AssetSubItemManager.effectiveCurrency(sub, null) +
                                                    String.format(Locale.US, "%.2f", sub.amount) +
                                                    when {
                                                        sub.source == AssetSubItem.SOURCE_THS -> " · 同花顺同步"
                                                        sub.isQuoteBound() && sub.quoteCode.isNotEmpty() ->
                                                            " · 行情 ${sub.quoteCode}"
                                                        sub.isQuoteBound() -> " · 年化计提估算"
                                                        else -> ""
                                                    },
                                                fontSize = 12.sp,
                                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                            )
                                        }
                                        if (subEditMode) {
                                            Box(
                                                modifier = Modifier.width(44.dp).height(44.dp).clickable {
                                                    sub.pinned = !sub.pinned
                                                    val rest = subItems.filter { it.id != sub.id }
                                                    val pinnedCount = rest.count { it.pinned }
                                                    subItems = rest.toMutableList().apply {
                                                        add(if (sub.pinned) pinnedCount else pinnedCount, sub)
                                                    }
                                                    persistSubOrder()
                                                },
                                                contentAlignment = Alignment.Center
                                            ) {
                                                SubSortIcon(
                                                    kind = 0,
                                                    color = if (sub.pinned) MiuixTheme.colorScheme.primary
                                                    else MiuixTheme.colorScheme.onSurfaceVariantSummary
                                                )
                                            }
                                            Box(
                                                modifier = Modifier.width(44.dp).height(44.dp).clickable {
                                                    subItems = listOf(sub) + subItems.filter { it.id != sub.id }
                                                    persistSubOrder()
                                                },
                                                contentAlignment = Alignment.Center
                                            ) {
                                                SubSortIcon(kind = 1, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                                            }
                                            Box(
                                                modifier = Modifier.width(44.dp).height(44.dp)
                                                    .pointerInput(sub.id) {
                                                        // 按下手柄即独占手势：Initial 阶段消费事件，
                                                        // 外层 LazyColumn 滚动拿不到这次触摸；松手恢复。
                                                        awaitEachGesture {
                                                            val down = awaitFirstDown(
                                                                requireUnconsumed = false,
                                                                pass = PointerEventPass.Initial
                                                            )
                                                            down.consume()
                                                            hostView.parent?.requestDisallowInterceptTouchEvent(true)
                                                            draggingSubId = sub.id
                                                            dragStartIndex = subItems.indexOfFirst { it.id == sub.id }
                                                            onDraggingChanged(true)
                                                            dragOffsetY = 0f
                                                            var released = false
                                                            try {
                                                                var up = false
                                                                while (!up) {
                                                                    val event = awaitPointerEvent(PointerEventPass.Initial)
                                                                    val change = event.changes.firstOrNull { it.id == down.id }
                                                                        ?: event.changes.firstOrNull()
                                                                    if (change == null) break
                                                                    val dragAmount = change.positionChange().y
                                                                    change.consume()
                                                                    if (!change.pressed) {
                                                                        up = true
                                                                        released = true
                                                                    } else if (dragAmount != 0f) {
                                                                        // 只跟随手指+让位预览，中途不落位、不结束拖动态
                                                                        dragOffsetY += dragAmount
                                                                    }
                                                                }
                                                            } finally {
                                                                // 松手才真正落位提交顺序；取消则回原位不改顺序
                                                                if (released && dragStartIndex >= 0) {
                                                                    val target = (dragStartIndex +
                                                                        kotlin.math.round(dragOffsetY / rowHeightPx).toInt())
                                                                        .coerceIn(0, subItems.lastIndex)
                                                                    if (target != dragStartIndex) {
                                                                        val moved = subItems.toMutableList()
                                                                        val itm = moved.removeAt(dragStartIndex)
                                                                        moved.add(target, itm)
                                                                        subItems = moved
                                                                        persistSubOrder()
                                                                    }
                                                                }
                                                                hostView.parent?.requestDisallowInterceptTouchEvent(false)
                                                                draggingSubId = 0
                                                                dragStartIndex = -1
                                                                onDraggingChanged(false)
                                                                dragOffsetY = 0f
                                                            }
                                                        }
                                                    }
                                                ,
                                                contentAlignment = Alignment.Center
                                            ) {
                                                SubSortIcon(kind = 2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                                            }
                                        }
                                    }
                                }
                                }
                                Text(
                                    text = "+ 添加子项",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MiuixTheme.colorScheme.primary,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable { openSubForm(null) }
                                        .padding(start = 0.dp, end = 8.dp, top = 6.dp, bottom = 6.dp)
                                )
                            }
                        }
                    }
                
        // 子项添加/编辑（与资产项编辑一致的表单样式）
        WindowDialog(
            show = showSubForm,
            title = if (editingSubId == 0) "添加子项" else "编辑子项",
            onDismissRequest = { showSubForm = false }
        ) {
            // 表单限高可滚动：键盘弹起时弹窗收缩，内容不溢出测量崩溃
            Column(
                modifier = Modifier.fillMaxWidth()
                    .heightIn(max = 520.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                TextField(
                    value = subName, onValueChange = { subName = it },
                    label = "子项名称", singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                SuperDropdown(
                    title = "行情绑定",
                    items = quoteTypeOptions,
                    selectedIndex = quoteTypeIndex,
                    onSelectedIndexChange = { quoteTypeIndex = it }
                )
                if (quoteTypeIndex == 0) {
                    TextField(
                        value = subAmount, onValueChange = { subAmount = sanitizeSubDecimal(it) },
                        label = "金额", singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    if (quoteTypeIndex == 1) {
                        SuperDropdown(
                            title = "市场",
                            items = quoteMarketOptions,
                            selectedIndex = quoteMarketIndex,
                            onSelectedIndexChange = { quoteMarketIndex = it }
                        )
                    }
                    if (quoteTypeIndex != 4) {
                        TextField(
                            value = quoteCode, onValueChange = { quoteCode = it.trim() },
                            label = when (quoteTypeIndex) {
                                1 -> "代码（如 510300 / 00700 / AAPL）"
                                2 -> "基金代码（6 位）"
                                else -> "理财产品代码（如 120091A）"
                            },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        TextField(
                            value = quoteShares, onValueChange = { quoteShares = sanitizeSubDecimal(it) },
                            label = "持有份额", singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.fillMaxWidth()
                        )
                        TextField(
                            value = quoteCost, onValueChange = { quoteCost = sanitizeSubDecimal(it) },
                            label = "成本价（可选）", singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (quoteTypeIndex == 3 || quoteTypeIndex == 4) {
                        TextField(
                            value = quotePrincipal, onValueChange = { quotePrincipal = sanitizeSubDecimal(it) },
                            label = if (quoteTypeIndex == 4) "本金" else "本金（净值接不通时年化估算用，可选）",
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.fillMaxWidth()
                        )
                        TextField(
                            value = quoteRate, onValueChange = { quoteRate = sanitizeSubDecimal(it) },
                            label = "预期年化 %（如 2.1）", singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.fillMaxWidth()
                        )
                        TextField(
                            value = quoteStart, onValueChange = { quoteStart = it.trim() },
                            label = "起息日期（yyyy-MM-dd）", singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    Text(
                        text = "金额 = 份额 × 最新价自动浮动，打开资产页自动刷新；买入卖出改份额即可。",
                        fontSize = 12.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                    if (editingSubId != 0) {
                        TextButton(
                            text = "立即刷新行情",
                            onClick = {
                                val targetId = editingSubId
                                Thread {
                                    val ok = com.example.budgetapp.securities.SubItemQuoteManager
                                        .refreshOneSync(context, targetId)
                                    mainHandler.post {
                                        Toast.makeText(
                                            context,
                                            if (ok) "行情已刷新" else "刷新失败，已保留原金额（先保存绑定再刷新）",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                        reloadSubItems()
                                    }
                                }.start()
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
                TextField(
                    value = subNote, onValueChange = { subNote = it },
                    label = "备注（可选）", singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (quoteTypeIndex == 0) {
                    SuperDropdown(
                        title = "币种",
                        items = currencyDisplays,
                        selectedIndex = subCurrencyIndex,
                        onSelectedIndexChange = { subCurrencyIndex = it }
                    )
                }
                SuperDropdown(
                    title = "卡片颜色",
                    items = colorOptions,
                    selectedIndex = subColorIndex,
                    onSelectedIndexChange = { subColorIndex = it }
                )
                if (subColorIndex == 3) {
                    ColorPalette(
                        color = subCustomColor,
                        onColorChanged = { c ->
                            subCustomColor = c
                            subCustomHex = String.format(Locale.US, "#%06X", c.toArgb() and 0xFFFFFF)
                        },
                        showPreview = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                // 必须给多行输入框定 min/maxLines（同资产项 SVG 框）：默认 maxLines=无限，
                // 在弹窗不可滚动容器里点开键盘时高度测量无限约束会崩溃退回桌面。
                TextField(
                    value = subSvg, onValueChange = { subSvg = it.take(200_000) },
                    label = "SVG 图标代码（可选）", singleLine = false,
                    minLines = 3, maxLines = 5,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (editingSubId != 0) {
                        TextButton(
                            text = "删除子项",
                            onClick = {
                                val target = subItems.firstOrNull { it.id == editingSubId }
                                showSubForm = false
                                if (target != null) {
                                    Thread {
                                        val db = AppDatabase.getDatabase(context)
                                        AssetSubItemManager.delete(db, target)
                                        reloadSubItems()
                                    }.start()
                                }
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    TextButton(
                        text = "保存",
                        onClick = {
                            val qType = quoteTypeIndex
                            val qCode = quoteCode.trim()
                            val nm = subName.trim().ifEmpty { qCode }
                            val amt = subAmount.trim().toDoubleOrNull()
                            val shares = quoteShares.trim().toDoubleOrNull() ?: 0.0
                            val principal = quotePrincipal.trim().toDoubleOrNull() ?: 0.0
                            val valid = when (qType) {
                                0 -> nm.isNotEmpty() && amt != null
                                4 -> nm.isNotEmpty() && principal > 0
                                3 -> nm.isNotEmpty() && qCode.isNotEmpty() && (shares > 0 || principal > 0)
                                else -> nm.isNotEmpty() && qCode.isNotEmpty() && shares > 0
                            }
                            if (!valid) {
                                Toast.makeText(
                                    context,
                                    if (qType == 0) "请输入子项名称和有效金额" else "请输入代码和持有份额（年化计请输入本金）",
                                    Toast.LENGTH_SHORT
                                ).show()
                                return@TextButton
                            }
                            // 非法 SVG 不保存不崩溃，给提示（解析已在 helper 内捕获异常）
                            val normalizedSvg = AssetIconHelper.normalizeSvg(subSvg)
                            if (normalizedSvg.isNotEmpty() &&
                                AssetIconHelper.createSvgDrawable(context, normalizedSvg) == null
                            ) {
                                Toast.makeText(context, "SVG 解析失败，请检查代码", Toast.LENGTH_SHORT).show()
                                return@TextButton
                            }
                            val targetAssetId = assetId
                            val editId = editingSubId
                            val noteText = subNote.trim()
                            val colorIdx = subColorIndex
                            val customHex = if (subColorIndex == 3) subCustomHex else ""
                            val manualCurrency = currencySymbols.getOrElse(subCurrencyIndex) { "¥" }
                            val marketSel = quoteMarketIndex
                            val cost = quoteCost.trim().toDoubleOrNull() ?: 0.0
                            val rate = (quoteRate.trim().toDoubleOrNull() ?: 0.0) / 100.0
                            val startMs = try {
                                java.text.SimpleDateFormat("yyyy-MM-dd", Locale.CHINA)
                                    .parse(quoteStart.trim())?.time ?: System.currentTimeMillis()
                            } catch (_: Exception) {
                                System.currentTimeMillis()
                            }
                            showSubForm = false
                            Thread {
                                val db = AppDatabase.getDatabase(context)
                                val existing = if (editId != 0) {
                                    db.assetSubItemDao().getByAssetSync(targetAssetId)
                                        .firstOrNull { it.id == editId }
                                } else null
                                val itm = existing ?: AssetSubItem().apply {
                                    this.assetId = targetAssetId
                                    sortOrder = (db.assetSubItemDao().getByAssetSync(targetAssetId)
                                        .maxOfOrNull { it.sortOrder } ?: -1) + 1
                                    createdAt = System.currentTimeMillis()
                                }
                                itm.name = nm
                                itm.note = noteText
                                itm.colorType = colorIdx
                                itm.customColorHex = customHex
                                itm.svgIcon = normalizedSvg
                                if (qType == 0) {
                                    // 解绑/手动：金额冻结为当前值（手动输入优先），变回手动子项
                                    itm.source = AssetSubItem.SOURCE_MANUAL
                                    itm.quoteType = AssetSubItem.QUOTE_NONE
                                    itm.quoteMarket = ""
                                    itm.quoteCode = ""
                                    itm.amount = amt ?: itm.amount
                                    itm.currencySymbol = manualCurrency
                                } else {
                                    itm.source = AssetSubItem.SOURCE_QUOTE
                                    itm.quoteType = qType
                                    itm.quoteMarket = when (qType) {
                                        1 -> when (marketSel) {
                                            1 -> "sh"; 2 -> "sz"; 3 -> "hk"; 4 -> "us"
                                            else -> com.example.budgetapp.securities.SubItemQuoteManager
                                                .inferMarket(qCode)
                                        }
                                        2 -> "otc"
                                        else -> "bank"
                                    }
                                    itm.quoteCode = if (qType == 4) "" else
                                        com.example.budgetapp.securities.SubItemQuoteManager
                                            .normalizeCode(itm.quoteMarket, qCode)
                                    itm.quoteShares = shares
                                    itm.quoteCostPrice = cost
                                    itm.quotePrincipal = principal
                                    itm.quoteAnnualRate = rate
                                    itm.quoteAccrualStart = startMs
                                    itm.currencySymbol = com.example.budgetapp.securities
                                        .SubItemQuoteManager.currencyFor(itm)
                                    // 金额先按已有价格/成本估算，刷新后以行情为准
                                    if (itm.quoteLastPrice > 0 && shares > 0) {
                                        itm.amount = Math.round(shares * itm.quoteLastPrice * 100.0) / 100.0
                                    } else if (qType == 4 || (qType == 3 && shares <= 0)) {
                                        itm.amount = principal
                                    } else if (cost > 0 && shares > 0 && existing == null) {
                                        itm.amount = Math.round(shares * cost * 100.0) / 100.0
                                    }
                                }
                                itm.updatedAt = System.currentTimeMillis()
                                val savedId = if (existing == null) {
                                    db.assetSubItemDao().insert(itm).toInt()
                                } else {
                                    db.assetSubItemDao().update(itm)
                                    itm.id
                                }
                                AssetSubItemManager.recomputeParent(db, targetAssetId)
                                reloadSubItems()
                                if (qType != 0) {
                                    com.example.budgetapp.securities.SubItemQuoteManager
                                        .refreshOneSync(context, savedId)
                                    reloadSubItems()
                                }
                            }.start()
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

}


/** 子项排序按钮统一线条图标：0 固顶 / 1 移到最前 / 2 拖动，同尺寸同线宽圆角。 */
@Composable
private fun SubSortIcon(kind: Int, color: Color) {
    Canvas(modifier = Modifier.size(20.dp)) {
        val stroke = 1.8.dp.toPx()
        val w = size.width
        val h = size.height
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) {
            drawLine(color, Offset(w * x1, h * y1), Offset(w * x2, h * y2), stroke, StrokeCap.Round)
        }
        when (kind) {
            0 -> { // 图钉
                line(0.32f, 0.18f, 0.68f, 0.18f)
                line(0.38f, 0.18f, 0.38f, 0.48f)
                line(0.62f, 0.18f, 0.62f, 0.48f)
                line(0.24f, 0.48f, 0.76f, 0.48f)
                line(0.50f, 0.48f, 0.50f, 0.86f)
            }
            1 -> { // 箭头到顶线
                line(0.20f, 0.16f, 0.80f, 0.16f)
                line(0.50f, 0.86f, 0.50f, 0.34f)
                line(0.32f, 0.52f, 0.50f, 0.32f)
                line(0.68f, 0.52f, 0.50f, 0.32f)
            }
            else -> { // 拖动手柄三横线
                line(0.24f, 0.30f, 0.76f, 0.30f)
                line(0.24f, 0.50f, 0.76f, 0.50f)
                line(0.24f, 0.70f, 0.76f, 0.70f)
            }
        }
    }
}
