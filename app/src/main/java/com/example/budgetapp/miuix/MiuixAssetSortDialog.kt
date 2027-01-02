package com.example.budgetapp.miuix

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.example.budgetapp.database.AppDatabase
import com.example.budgetapp.database.AssetAccount
import java.util.Locale
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 分类 tab 资产项拖动排序弹窗：复用子项拖动交互（拖动手柄、让位预览、
 * 边缘自动滚动、松手落位），顺序写回 asset_accounts.sortOrder 持久化，
 * 「全部」tab 分组内按同一顺序展示。
 */
@Composable
fun AssetSortOrderDialog(
    categoryName: String,
    accounts: List<AssetAccount>,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val hostView = LocalView.current
    var items by remember(categoryName) {
        mutableStateOf(accounts.sortedWith(compareBy({ it.sortOrder }, { it.id })))
    }
    var draggingId by remember { mutableIntStateOf(0) }
    var dragOffsetY by remember { mutableStateOf(0f) }
    var dragStartIndex by remember { mutableIntStateOf(-1) }
    val listScroll = rememberScrollState()
    var listHeightPx by remember { mutableStateOf(0f) }
    val density = LocalDensity.current
    val rowHeightPx = with(density) { 56.dp.toPx() }

    LaunchedEffect(draggingId) {
        if (draggingId == 0) return@LaunchedEffect
        val edgePx = with(density) { 96.dp.toPx() }
        while (true) {
            delay(16)
            val idx = items.indexOfFirst { it.id == draggingId }
            if (idx < 0) break
            val viewportCenter = idx * rowHeightPx + dragOffsetY + rowHeightPx / 2 - listScroll.value
            val delta = when {
                listHeightPx > 0 && viewportCenter > listHeightPx - edgePx ->
                    8f + 22f * ((viewportCenter - (listHeightPx - edgePx)) / edgePx).coerceIn(0f, 1f)
                viewportCenter < edgePx ->
                    -(8f + 22f * ((edgePx - viewportCenter) / edgePx).coerceIn(0f, 1f))
                else -> 0f
            }
            if (delta != 0f) {
                val consumed = listScroll.scrollBy(delta)
                if (consumed != 0f) dragOffsetY += consumed
            }
        }
    }

    fun persist() {
        val snapshot = items
        Thread {
            val db = AppDatabase.getDatabase(context)
            snapshot.forEachIndexed { index, acc ->
                acc.sortOrder = index
                db.assetAccountDao().update(acc)
            }
        }.start()
    }

    WindowDialog(
        show = true,
        title = "调整顺序 · $categoryName",
        onDismissRequest = onDismiss
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = "按住右侧手柄拖动排序，松手落位",
                fontSize = 12.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(bottom = 8.dp)
            )
            Column(
                modifier = Modifier.fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .onSizeChanged { listHeightPx = it.height.toFloat() }
                    .verticalScroll(listScroll, enabled = draggingId == 0)
            ) {
                items.forEachIndexed { index, acc ->
                    val isDragging = draggingId == acc.id
                    val dragTargetIndex = if (draggingId != 0 && dragStartIndex >= 0) {
                        (dragStartIndex + kotlin.math.round(dragOffsetY / rowHeightPx).toInt())
                            .coerceIn(0, items.lastIndex)
                    } else -1
                    val previewShiftY = when {
                        isDragging -> dragOffsetY
                        dragTargetIndex > dragStartIndex && index in (dragStartIndex + 1)..dragTargetIndex -> -rowHeightPx
                        dragTargetIndex in 0 until dragStartIndex && index in dragTargetIndex until dragStartIndex -> rowHeightPx
                        else -> 0f
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth()
                            .height(56.dp)
                            .zIndex(if (isDragging) 1f else 0f)
                            .graphicsLayer {
                                translationY = previewShiftY
                                shape = RoundedCornerShape(12.dp)
                                clip = false
                                shadowElevation = if (isDragging) 8f else 0f
                            }
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                if (isDragging) MiuixTheme.colorScheme.surfaceContainer
                                else Color.Transparent
                            )
                            .padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(text = acc.name.orEmpty(), fontSize = 15.sp, maxLines = 1)
                            Text(
                                text = String.format(
                                    Locale.CHINA, "%s%,.2f",
                                    acc.currencySymbol?.takeIf { it.isNotEmpty() } ?: "¥", acc.amount
                                ),
                                fontSize = 12.sp,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                            )
                        }
                        Box(
                            modifier = Modifier.width(44.dp).height(44.dp)
                                .pointerInput(acc.id) {
                                    awaitEachGesture {
                                        val down = awaitFirstDown(
                                            requireUnconsumed = false,
                                            pass = PointerEventPass.Initial
                                        )
                                        down.consume()
                                        hostView.parent?.requestDisallowInterceptTouchEvent(true)
                                        draggingId = acc.id
                                        dragStartIndex = items.indexOfFirst { it.id == acc.id }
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
                                                    dragOffsetY += dragAmount
                                                }
                                            }
                                        } finally {
                                            if (released && dragStartIndex >= 0) {
                                                val target = (dragStartIndex +
                                                    kotlin.math.round(dragOffsetY / rowHeightPx).toInt())
                                                    .coerceIn(0, items.lastIndex)
                                                if (target != dragStartIndex) {
                                                    val moved = items.toMutableList()
                                                    val itm = moved.removeAt(dragStartIndex)
                                                    moved.add(target, itm)
                                                    items = moved
                                                    persist()
                                                }
                                            }
                                            hostView.parent?.requestDisallowInterceptTouchEvent(false)
                                            draggingId = 0
                                            dragStartIndex = -1
                                            dragOffsetY = 0f
                                        }
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "≡",
                                fontSize = 20.sp,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                            )
                        }
                    }
                }
            }
            Text(
                text = "完成",
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = MiuixTheme.colorScheme.primary,
                modifier = Modifier
                    .align(Alignment.End)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { onDismiss() }
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            )
        }
    }
}
