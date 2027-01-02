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
 * 规则排序（金额/名称）保留。独立文件降低大文件编译内存。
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
    // 编辑模式子项列表限高容器：内部滚动，拖到上下边缘自动滚动
    val subListScroll = rememberScrollState()
    var subListHeightPx by remember { mutableStateOf(0f) }
    val density = LocalDensity.current
    val subRowHeightPx = with(density) { 60.dp.toPx() }
    LaunchedEffect(draggingSubId) {
        if (draggingSubId == 0) return@LaunchedEffect
        val edgePx = with(density) { 72.dp.toPx() }
        while (true) {
            delay(16)
            val idx = subItems.indexOfFirst { it.id == draggingSubId }
            if (idx < 0) break
            val viewportCenter = idx * subRowHeightPx + dragOffsetY + subRowHeightPx / 2 - subListScroll.value
            val delta = when {
                subListHeightPx > 0 && viewportCenter > subListHeightPx - edgePx -> 14f
                viewportCenter < edgePx -> -14f
                else -> 0f
            }
            if (delta != 0f) {
                val consumed = subListScroll.scrollBy(delta)
                if (consumed != 0f) {
                    // 容器滚动时被拖项跟随手指，并继续挤开让位
                    dragOffsetY += consumed
                    val steps = kotlin.math.round(dragOffsetY / subRowHeightPx).toInt()
                    if (steps != 0) {
                        val cur = subItems.indexOfFirst { it.id == draggingSubId }
                        val target = (cur + steps).coerceIn(0, subItems.lastIndex)
                        if (target != cur && cur >= 0) {
                            val moved = subItems.toMutableList()
                            val itm = moved.removeAt(cur)
                            moved.add(target, itm)
                            subItems = moved
                            dragOffsetY -= (target - cur) * subRowHeightPx
                            HapticUtils.tick(hostView)
                        }
                    }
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
    val mainHandler = remember { android.os.Handler(android.os.Looper.getMainLooper()) }
    fun reloadSubItems() {
        val id = assetId
        if (id == 0) return
        Thread {
            val list = AppDatabase.getDatabase(context).assetSubItemDao().getByAssetSync(id)
                .sortedWith(compareBy({ !it.pinned }, { it.sortOrder }, { it.id }))
            mainHandler.post {
                subItems = list
                onSubItemsChanged(list.size, list.sumOf { it.amount })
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
                                    modifier = Modifier.fillMaxWidth().padding(start = 8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = if (subItems.isEmpty()) "暂无子项" else "共 ${subItems.size} 个子项 · 合计 ${String.format(Locale.US, "%.2f", subItems.sumOf { it.amount })}",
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
                                                .padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }
                                }
                                if (subEditMode && subItems.size > 1) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("规则排序", fontSize = 12.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                            listOf("金额↓" to "amount_desc", "金额↑" to "amount_asc", "名称" to "name").forEach { (label, mode) ->
                                                Text(
                                                    text = label, fontSize = 13.sp,
                                                    color = MiuixTheme.colorScheme.primary,
                                                    modifier = Modifier.clickable {
                                                        val sorted = when (mode) {
                                                            "amount_desc" -> subItems.sortedByDescending { it.amount }
                                                            "amount_asc" -> subItems.sortedBy { it.amount }
                                                            else -> subItems.sortedBy { it.name.orEmpty() }
                                                        }
                                                        // 固顶组保持在前
                                                        subItems = sorted.sortedBy { !it.pinned }
                                                        persistSubOrder()
                                                    }.padding(vertical = 2.dp)
                                                )
                                            }
                                        }
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(end = 8.dp),
                                        horizontalArrangement = Arrangement.End
                                    ) {
                                        listOf("固顶", "移到最前", "拖动").forEach { label ->
                                            Box(
                                                modifier = Modifier.width(44.dp),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(label, fontSize = 11.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                                            }
                                        }
                                    }
                                }
                                Box(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp)
                                        .height(0.5.dp)
                                        .background(MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.25f))
                                )
                                val rowHeightPx = subRowHeightPx
                                // 编辑与非编辑一致：限高容器内部滚动，不随子项数无限撑高；
                                // 拖动期间禁用内层滚动，外层由 onDraggingChanged 锁定。
                                Column(
                                    modifier = Modifier.fillMaxWidth()
                                        .heightIn(max = 360.dp)
                                        .verticalScroll(subListScroll, enabled = draggingSubId == 0)
                                        .onSizeChanged { subListHeightPx = it.height.toFloat() }
                                ) {
                                subItems.forEach { sub ->
                                    val isDragging = draggingSubId == sub.id
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(60.dp)
                                            .zIndex(if (isDragging) 1f else 0f)
                                            .graphicsLayer {
                                                translationY = if (isDragging) dragOffsetY else 0f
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
                                            .padding(horizontal = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = (if (sub.pinned) "📌 " else "") + sub.name.orEmpty(),
                                                fontSize = 15.sp, maxLines = 1
                                            )
                                            Text(
                                                text = String.format(Locale.US, "%.2f", sub.amount) +
                                                    if (sub.source == AssetSubItem.SOURCE_THS) " · 同花顺同步" else "",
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
                                                            onDraggingChanged(true)
                                                            dragOffsetY = 0f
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
                                                                    } else if (dragAmount != 0f) {
                                                                        dragOffsetY += dragAmount
                                                                        val steps = kotlin.math.round(dragOffsetY / rowHeightPx).toInt()
                                                                        if (steps != 0) {
                                                                            val cur = subItems.indexOfFirst { it.id == sub.id }
                                                                            val target = (cur + steps).coerceIn(0, subItems.lastIndex)
                                                                            if (target != cur && cur >= 0) {
                                                                                val moved = subItems.toMutableList()
                                                                                val itm = moved.removeAt(cur)
                                                                                moved.add(target, itm)
                                                                                subItems = moved
                                                                                dragOffsetY -= (target - cur) * rowHeightPx
                                                                                HapticUtils.tick(hostView)
                                                                            }
                                                                        }
                                                                    }
                                                                }
                                                            } finally {
                                                                hostView.parent?.requestDisallowInterceptTouchEvent(false)
                                                                draggingSubId = 0
                                                                onDraggingChanged(false)
                                                                dragOffsetY = 0f
                                                                persistSubOrder()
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
                                        .padding(horizontal = 8.dp, vertical = 6.dp)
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
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                TextField(
                    value = subName, onValueChange = { subName = it },
                    label = "子项名称", singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                TextField(
                    value = subAmount, onValueChange = { subAmount = sanitizeSubDecimal(it) },
                    label = "金额", singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )
                TextField(
                    value = subNote, onValueChange = { subNote = it },
                    label = "备注（可选）", singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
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
                TextField(
                    value = subSvg, onValueChange = { subSvg = it },
                    label = "SVG 图标代码（可选）", singleLine = false,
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
                            val nm = subName.trim()
                            val amt = subAmount.trim().toDoubleOrNull()
                            if (nm.isEmpty() || amt == null) {
                                Toast.makeText(context, "请输入子项名称和有效金额", Toast.LENGTH_SHORT).show()
                                return@TextButton
                            }
                            val targetAssetId = assetId
                            showSubForm = false
                            Thread {
                                val db = AppDatabase.getDatabase(context)
                                if (editingSubId == 0) {
                                    AssetSubItemManager.addManual(
                                        db, targetAssetId, nm, amt, subNote.trim(),
                                        subColorIndex, if (subColorIndex == 3) subCustomHex else "", subSvg.trim()
                                    )
                                } else {
                                    subItems.firstOrNull { it.id == editingSubId }?.let { itm ->
                                        itm.name = nm
                                        itm.amount = amt
                                        itm.note = subNote.trim()
                                        itm.colorType = subColorIndex
                                        itm.customColorHex = if (subColorIndex == 3) subCustomHex else ""
                                        itm.svgIcon = subSvg.trim()
                                        AssetSubItemManager.updateManual(db, itm)
                                    }
                                }
                                reloadSubItems()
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
