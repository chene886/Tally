package com.example.budgetapp.miuix.assets

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.ColorUtils
import com.example.budgetapp.R
import com.example.budgetapp.database.AppDatabase
import com.example.budgetapp.database.AssetAccount
import com.example.budgetapp.database.AssetSubItem
import com.example.budgetapp.database.AssetSubItemManager
import com.example.budgetapp.miuix.BudgetMiuixTheme
import com.example.budgetapp.miuix.CardSourceBounds
import com.example.budgetapp.miuix.LocalMiuixGlassRefreshTick
import com.example.budgetapp.miuix.MIUIX_MODULE_TITLE_SIZE_SP
import com.example.budgetapp.miuix.MIUIX_MODULE_TITLE_WEIGHT
import com.example.budgetapp.miuix.MiuixAssetEditorActivity
import com.example.budgetapp.miuix.MiuixAssetTransferActivity
import com.example.budgetapp.miuix.MiuixBigItemEditorActivity
import com.example.budgetapp.miuix.MiuixBigItemsPane
import com.example.budgetapp.miuix.MiuixDebtLentActivity
import com.example.budgetapp.miuix.MiuixModuleContentTopSpacing
import com.example.budgetapp.miuix.MiuixModuleTitleOpticalOffsetY
import com.example.budgetapp.miuix.MiuixModuleTitleStartPadding
import com.example.budgetapp.miuix.MiuixModuleTopBarContentOffset
import com.example.budgetapp.miuix.MiuixModuleTopBarHeight
import com.example.budgetapp.miuix.MiuixReimburseActivity
import com.example.budgetapp.miuix.MiuixSlidingTabRow
import com.example.budgetapp.miuix.MiuixSubPageCard
import com.example.budgetapp.miuix.MiuixTopBarActionEdgePadding
import com.example.budgetapp.miuix.MiuixTopBarActionSpacing
import com.example.budgetapp.miuix.MiuixTopBarCircleButton
import com.example.budgetapp.miuix.MiuixInstallmentDetailActivity
import com.example.budgetapp.miuix.MiuixViewStyler
import com.example.budgetapp.miuix.MiuixWallpaperGlass
import com.example.budgetapp.miuix.miuixLiveGlass
import com.example.budgetapp.util.AssetCategoryManager
import com.example.budgetapp.securities.ThsSecuritiesSync
import com.example.budgetapp.util.AssetIconHelper
import com.example.budgetapp.util.AssistantConfig
import com.example.budgetapp.util.ExchangeRateManager
import com.example.budgetapp.util.HapticUtils
import com.example.budgetapp.util.PrivacyMaskManager
import com.example.budgetapp.util.PrivacyMaskManager.privacyMaskDoubleTap
import com.example.budgetapp.util.ThemeConfig
import com.example.budgetapp.viewmodel.FinanceViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Add
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.TreeMap
import kotlin.coroutines.resume

@Immutable
private data class AssetsSummaryUiState(
    val totalAssetsText: String = "0.00",
    val totalAssetsCompact: Boolean = false,
    val totalLiabilityText: String = "0.00",
    val totalLentText: String = "0.00",
)

/** 「全部」标签下按资产分类聚合后的一组：分类名、组内资产、分类总资产文案。 */
@Immutable
private data class AssetCategoryGroup(
    val name: String,
    val accounts: List<AssetAccount>,
    val totalText: String,
)

/**
 * 纯 Jetpack Compose + Miuix 实现的「资产」主模块：
 * - 1:1 保留原 Miuix 视觉与全部交互（顶栏互转/添加、总资产/负债/借出/待报销汇总卡含长按、
 *   「我的资产 | 我的大件」分段页、资产分类筛选、默认支付项长按切换、多币种折算、理财/分期卡片）；
 * - 直接内嵌纯 Compose 的 MiuixBigItemsPane，彻底告别 XML 套皮与 ComposeView 桥接开销。
 */
class MiuixAssetsPage(
    private val activity: Activity,
    private val viewModel: FinanceViewModel,
) {
    private val prefs = activity.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
    private val assetDisplayPrefs = activity.getSharedPreferences("asset_display_prefs", Context.MODE_PRIVATE)
    private val config = AssistantConfig(activity)

    private var refreshRevision by mutableIntStateOf(0)
    private val glassRefreshTick = mutableIntStateOf(0)
    private var currentType by mutableIntStateOf(0) // 0=资产, 1=负债, 2=借出
    private var currentMainTab by mutableIntStateOf(0) // 0=我的资产, 1=我的大件
    private var defaultAssetId by mutableIntStateOf(config.defaultAssetId)
    private var selectedCategoryFilter by mutableStateOf("全部")
    private var cachedAccounts: List<AssetAccount> = emptyList()

    val view: View = FrameLayout(activity).apply {
        tag = "miuix_compose_module_page"
        val column = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            // 与 MainActivity 底栏切换动画对接：使用 R.id.tv_top_title 让顶栏在切 Tab 时保持固定交叉过渡
            val topBarCompose = ComposeView(activity).apply {
                id = R.id.tv_top_title
                consumeWindowInsets = false
                setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
                setContent {
                    CompositionLocalProvider(LocalMiuixGlassRefreshTick provides glassRefreshTick) {
                        BudgetMiuixTheme { AssetsTopBar() }
                    }
                }
            }
            val contentCompose = ComposeView(activity).apply {
                setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
                setContent {
                    CompositionLocalProvider(LocalMiuixGlassRefreshTick provides glassRefreshTick) {
                        BudgetMiuixTheme { AssetsContent() }
                    }
                }
            }
            addView(topBarCompose, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(contentCompose, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        }
        addView(column, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        // 注册毛玻璃重绘回调，确保 MainActivity 切页平移动画每一帧实时重采样壁纸模糊，不丢模糊
        MiuixWallpaperGlass.registerComposeGlassInvalidator(this) {
            glassRefreshTick.intValue++
        }
    }

    fun refresh() {
        defaultAssetId = config.defaultAssetId
        refreshRevision++
        glassRefreshTick.intValue++
        view.post { glassRefreshTick.intValue++ }
    }

    @Composable
    private fun AssetsTopBar() {
        val hostView = LocalView.current
        val isCustomBg = remember(refreshRevision) { ThemeConfig.isMiuixCustomBgActive(activity) }
        val useLightBare = remember(refreshRevision) {
            isCustomBg && MiuixWallpaperGlass.shouldUseLightBareText(activity)
        }
        val titleColor = if (isCustomBg) {
            if (useLightBare) Color.White else Color(0xFF1A1A1A)
        } else {
            MiuixTheme.colorScheme.onSurface
        }
        val barBg = if (isCustomBg) Color.Transparent else MiuixTheme.colorScheme.background

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(barBg)
                .statusBarsPadding()
                .height(MiuixModuleTopBarHeight)
                .privacyMaskDoubleTap(activity)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .offset(y = MiuixModuleTopBarContentOffset)
                    .padding(start = MiuixModuleTitleStartPadding, end = MiuixTopBarActionEdgePadding),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "资产",
                    fontSize = MIUIX_MODULE_TITLE_SIZE_SP.sp,
                    fontWeight = FontWeight(MIUIX_MODULE_TITLE_WEIGHT),
                    color = titleColor,
                    modifier = Modifier.offset(y = MiuixModuleTitleOpticalOffsetY)
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(MiuixTopBarActionSpacing)
                ) {
                    var transferBtnCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
                    Box(modifier = Modifier.onGloballyPositioned { transferBtnCoords = it }) {
                        MiuixTopBarCircleButton(
                            imageVector = MiuixViewStyler.miuixTransferIcon(),
                            contentDescription = "转移资产",
                            onClick = {
                                HapticUtils.tap(hostView)
                                if (cachedAccounts.size < 2) {
                                    Toast.makeText(activity, "至少需要两个资产账户才能进行转移", Toast.LENGTH_SHORT).show()
                                } else {
                                    val bounds = CardSourceBounds.fromLayoutCoordinates(transferBtnCoords, 21f, hostView, pinSnapshotInPlace = true)
                                    MiuixAssetTransferActivity.startFromBounds(activity, bounds)
                                }
                            }
                        )
                    }
                    var addBtnCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
                    Box(modifier = Modifier.onGloballyPositioned { addBtnCoords = it }) {
                        MiuixTopBarCircleButton(
                            imageVector = MiuixIcons.Regular.Add,
                            contentDescription = if (currentMainTab == 1) "添加大件" else "添加资产",
                            onClick = {
                                HapticUtils.tap(hostView)
                                // 按钮快照原地固定淡出/淡入，不跟随容器横向飞移
                                val bounds = CardSourceBounds.fromLayoutCoordinates(addBtnCoords, 21f, hostView, pinSnapshotInPlace = true)
                                if (currentMainTab == 1) {
                                    MiuixBigItemEditorActivity.startForNewFromBounds(activity, bounds)
                                } else {
                                    MiuixAssetEditorActivity.startForNewFromBounds(activity, currentType, bounds)
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    @Composable
    private fun AssetsContent() {
        val hostView = LocalView.current
        val scope = rememberCoroutineScope()
        val isCustomBg = remember(refreshRevision) { ThemeConfig.isMiuixCustomBgActive(activity) }
        val useLightBare = remember(refreshRevision) {
            isCustomBg && MiuixWallpaperGlass.shouldUseLightBareText(activity)
        }
        val rootBg = if (isCustomBg) Color.Transparent else MiuixTheme.colorScheme.background
        val bareTextColor = if (isCustomBg) {
            if (useLightBare) Color.White else Color(0xFF1A1A1A)
        } else {
            MiuixTheme.colorScheme.onSurfaceVariantSummary
        }

        val subItemsLive by remember {
            AppDatabase.getDatabase(activity).assetSubItemDao().getAllLive()
        }.observeAsState(emptyList())
        val subItemsByAsset = remember(subItemsLive) {
            subItemsLive.orEmpty().groupBy { it.assetId }
        }
        val allAccountsLive by viewModel.allAssets.observeAsState(emptyList())
        val allAccounts = allAccountsLive.orEmpty()
        cachedAccounts = allAccounts

        val pendingList by viewModel.pendingReimburseTransactionsLive.observeAsState(emptyList())
        val isCurrencyEnabled = remember(refreshRevision) { prefs.getBoolean("enable_currency", false) }
        val singleCurrencyMode = remember(refreshRevision) { prefs.getBoolean("single_currency_mode", false) }
        val defaultCurrencyCode = remember(refreshRevision) { prefs.getString("default_currency_code", "CNY") ?: "CNY" }
        val defaultCurrencySymbol = remember(refreshRevision) { prefs.getString("default_currency_symbol", "¥") ?: "¥" }
        val showAllAssets = remember(refreshRevision) {
            assetDisplayPrefs.getBoolean("show_all_assets_in_total", false)
        }
        val categoryFilterEnabled = remember(refreshRevision) { AssetCategoryManager.isEnabled(activity) }
        val assetCategories = remember(refreshRevision, categoryFilterEnabled) {
            if (categoryFilterEnabled) AssetCategoryManager.getCategories(activity).orEmpty() else emptyList()
        }

        LaunchedEffect(Unit) {
            ThsSecuritiesSync.maybeAutoSync(activity)
        }

        LaunchedEffect(assetCategories) {
            if (selectedCategoryFilter != "全部" && selectedCategoryFilter !in assetCategories) {
                selectedCategoryFilter = "全部"
            }
        }

        val pendingReimburseText = remember(pendingList, isCurrencyEnabled, defaultCurrencySymbol) {
            var sum = 0.0
            for (tx in pendingList.orEmpty()) {
                sum += tx.pendingReimburseAmount
            }
            val sym = if (isCurrencyEnabled) defaultCurrencySymbol else ""
            String.format(Locale.CHINA, "%s%.2f", sym, sum)
        }

        // 异步计算总资产/负债/借出（兼容单币种、分币种及统一货币汇率折算）
        var summaryState by remember { mutableStateOf(AssetsSummaryUiState()) }
        LaunchedEffect(allAccounts, isCurrencyEnabled, singleCurrencyMode, defaultCurrencyCode, defaultCurrencySymbol, refreshRevision) {
            if (!isCurrencyEnabled) {
                summaryState = withContext(Dispatchers.Default) {
                    computeSingleCurrencySummary(allAccounts)
                }
            } else if (!singleCurrencyMode) {
                summaryState = withContext(Dispatchers.Default) {
                    computeMultiCurrencySeparateSummary(allAccounts)
                }
            } else {
                summaryState = AssetsSummaryUiState(
                    totalAssetsText = "$defaultCurrencySymbol 计算中...",
                    totalLiabilityText = "$defaultCurrencySymbol 计算中...",
                    totalLentText = "$defaultCurrencySymbol 计算中..."
                )
                summaryState = computeUnifiedCurrencySummary(
                    appCtx = activity.applicationContext,
                    accounts = allAccounts,
                    targetCode = defaultCurrencyCode,
                    targetSymbol = defaultCurrencySymbol
                )
            }
        }

        // 后台过滤和排序当前显示的账户列表
        val filteredAccounts = remember(allAccounts, currentType, showAllAssets, selectedCategoryFilter, categoryFilterEnabled) {
            val activeCat = if (categoryFilterEnabled && currentType == 0) selectedCategoryFilter else "全部"
            val list = allAccounts.filter { acc ->
                when {
                    currentType == 0 && showAllAssets ->
                        activeCat == "全部" || activeCat == acc.assetCategory
                    currentType == 0 ->
                        (acc.type == 0 || acc.type == 3) && (activeCat == "全部" || activeCat == acc.assetCategory)
                    currentType == 1 ->
                        acc.type == 1 || acc.type == 4
                    else ->
                        acc.type == currentType
                }
            }
            if (currentType == 0) list.sortedBy { it.type } else list
        }

        // 「全部」标签下按资产分类聚合：分类标题显示该分类总资产，下方列出组内资产。
        // 选中具体分类标签时保持原来的平铺列表，不再分组。
        val showCategoryGroups = currentType == 0 && categoryFilterEnabled &&
            selectedCategoryFilter == "全部" && assetCategories.isNotEmpty()
        val groupedAccounts = remember(filteredAccounts, allAccounts, assetCategories, showCategoryGroups, isCurrencyEnabled) {
            if (!showCategoryGroups) {
                emptyList()
            } else {
                val byCategory = filteredAccounts.groupBy { acc ->
                    acc.assetCategory?.trim().orEmpty().ifEmpty { "未分类" }
                }
                // 顺序：设置里排好的分类在前，其余分类按出现顺序，未分类放最后
                val orderedNames = assetCategories.filter { it in byCategory } +
                    byCategory.keys.filter { it !in assetCategories && it != "未分类" } +
                    listOfNotNull("未分类".takeIf { it in byCategory })
                orderedNames.map { name ->
                    val accounts = byCategory.getValue(name)
                    AssetCategoryGroup(
                        name = name,
                        accounts = accounts,
                        totalText = formatCategoryTotalWithShare(accounts, allAccounts, isCurrencyEnabled)
                    )
                }
            }
        }

        // 分类分组折叠状态，持久化到本地，下次打开保持
        var collapsedCategories by remember {
            mutableStateOf(
                assetDisplayPrefs.getStringSet("collapsed_asset_categories", emptySet())?.toSet()
                    ?: emptySet()
            )
        }
        val toggleCategoryCollapsed: (String) -> Unit = { name ->
            collapsedCategories = if (name in collapsedCategories) {
                collapsedCategories - name
            } else {
                collapsedCategories + name
            }
            assetDisplayPrefs.edit()
                .putStringSet("collapsed_asset_categories", collapsedCategories)
                .apply()
        }

        val pagerState = rememberPagerState(initialPage = 0, pageCount = { 2 })
        LaunchedEffect(pagerState.currentPage) {
            currentMainTab = pagerState.currentPage
        }

        val firstTabTitle = when (currentType) {
            1 -> "我的负债"
            2 -> "我的借出"
            else -> "我的资产"
        }

        val switchTypeTo: (Int) -> Unit = { targetType ->
            if (pagerState.currentPage != 0) {
                scope.launch { pagerState.animateScrollToPage(0) }
            }
            currentType = targetType
        }

        val navBottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        val listBottomPadding = navBottomInset + 96.dp

        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(rootBg)
        ) {
            Spacer(modifier = Modifier.height(MiuixModuleContentTopSpacing))

            // 1. 顶部资产汇总大卡
            AssetsSummaryCard(
                summary = summaryState,
                pendingReimburseText = pendingReimburseText,
                onClickAssets = {
                    HapticUtils.tap(hostView)
                    switchTypeTo(0)
                },
                onClickLiability = {
                    HapticUtils.tap(hostView)
                    switchTypeTo(1)
                },
                onLongClickLiability = { bounds ->
                    HapticUtils.longPress(hostView)
                    MiuixDebtLentActivity.startFromBounds(activity, MiuixDebtLentActivity.MODE_LIABILITY, bounds)
                },
                onClickLent = {
                    HapticUtils.tap(hostView)
                    switchTypeTo(2)
                },
                onLongClickLent = { bounds ->
                    HapticUtils.longPress(hostView)
                    MiuixDebtLentActivity.startFromBounds(activity, MiuixDebtLentActivity.MODE_LENT, bounds)
                },
                onClickPendingReimburse = { bounds ->
                    HapticUtils.tap(hostView)
                    MiuixReimburseActivity.startFromBounds(activity, bounds)
                }
            )

            Spacer(modifier = Modifier.height(10.dp))

            // 2. 「我的资产 | 我的大件」分段栏
            MiuixSlidingTabRow(
                tabs = listOf(firstTabTitle, "我的大件"),
                selectedTabIndex = pagerState.currentPage,
                onTabSelected = { target ->
                    HapticUtils.tap(hostView, HapticUtils.Scope.TAB_FILTER)
                    scope.launch { pagerState.animateScrollToPage(target) }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                useHostGlassBackground = false
            )

            Spacer(modifier = Modifier.height(8.dp))

            // 3. 左右横滑内容区
            HorizontalPager(
                state = pagerState,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) { page ->
                if (page == 0) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        if (currentType == 0 && categoryFilterEnabled && assetCategories.isNotEmpty()) {
                            AssetCategoryFilterBar(
                                categories = assetCategories,
                                selected = selectedCategoryFilter,
                                labelColor = bareTextColor,
                                onSelect = { cat ->
                                    HapticUtils.tap(hostView, HapticUtils.Scope.TAB_FILTER)
                                    selectedCategoryFilter = cat
                                }
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                        }

                        if (filteredAccounts.isEmpty()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(bottom = listBottomPadding),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "暂无记录，点击右上角 + 添加",
                                    fontSize = 14.sp,
                                    color = bareTextColor.copy(alpha = 0.7f)
                                )
                            }
                        } else {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(
                                    start = 16.dp,
                                    end = 16.dp,
                                    top = 2.dp,
                                    bottom = listBottomPadding
                                ),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                if (showCategoryGroups) {
                                    items(groupedAccounts, key = { "asset_category_group_${it.name}" }) { group ->
                                        AssetCategoryGroupCard(
                                            group = group,
                                            isCurrencyEnabled = isCurrencyEnabled,
                                            isCustomBg = isCustomBg,
                                            hostView = hostView,
                                            collapsed = group.name in collapsedCategories,
                                            subItemsByAsset = subItemsByAsset,
                                            onToggleCollapsed = {
                                                HapticUtils.tap(hostView, HapticUtils.Scope.TAB_FILTER)
                                                toggleCategoryCollapsed(group.name)
                                            },
                                            onHeaderClick = if (group.name in assetCategories) {
                                                {
                                                    HapticUtils.tap(hostView, HapticUtils.Scope.TAB_FILTER)
                                                    selectedCategoryFilter = group.name
                                                }
                                            } else {
                                                null
                                            },
                                            modifier = Modifier.animateItem()
                                        )
                                    }
                                } else {
                                    items(filteredAccounts, key = { it.id }) { item ->
                                        AssetAccountCard(
                                            item = item,
                                            isCurrencyEnabled = isCurrencyEnabled,
                                            isCustomBg = isCustomBg,
                                            hostView = hostView,
                                            modifier = Modifier.animateItem(),
                                            subItems = subItemsByAsset[item.id].orEmpty(),
                                            shareText = if (currentType == 0 && categoryFilterEnabled &&
                                                selectedCategoryFilter != "全部"
                                            ) itemShareText(item, filteredAccounts) else null
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else {
                    MiuixBigItemsPane(
                        viewModel = viewModel,
                        glassRefreshTick = glassRefreshTick.intValue
                    )
                }
            }
        }
    }

    @OptIn(ExperimentalFoundationApi::class)
    @Composable
    private fun AssetsSummaryCard(
        summary: AssetsSummaryUiState,
        pendingReimburseText: String,
        onClickAssets: () -> Unit,
        onClickLiability: () -> Unit,
        onLongClickLiability: (CardSourceBounds?) -> Unit,
        onClickLent: () -> Unit,
        onLongClickLent: (CardSourceBounds?) -> Unit,
        onClickPendingReimburse: (CardSourceBounds?) -> Unit,
    ) {
        val colors = MiuixTheme.colorScheme
        val hostView = LocalView.current
        val isMasked = PrivacyMaskManager.isMasked
        val expenseGreen = Color(MiuixViewStyler.resolveColor(activity, R.color.expense_green))
        val incomeRed = Color(MiuixViewStyler.resolveColor(activity, R.color.income_red))
        val pendingOrange = Color(0xFFFF9500)

        MiuixSubPageCard(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            cornerRadius = 16.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 16.dp, bottom = 18.dp)
            ) {
                val assetsInteraction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(
                            interactionSource = assetsInteraction,
                            indication = null,
                            onClick = onClickAssets
                        )
                        .padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "总资产",
                        fontSize = 14.sp,
                        color = colors.onSurfaceVariantSummary
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = if (isMasked) PrivacyMaskManager.MASK_TEXT else summary.totalAssetsText,
                        fontSize = if (summary.totalAssetsCompact) 20.sp else 30.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.primary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                    thickness = 0.5.dp,
                    color = colors.dividerLine.copy(alpha = 0.65f)
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                ) {
                    var liabilityCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
                    val liabilityInteraction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .onGloballyPositioned { liabilityCoords = it }
                            .clip(RoundedCornerShape(12.dp))
                            .combinedClickable(
                                interactionSource = liabilityInteraction,
                                indication = null,
                                onClick = onClickLiability,
                                onLongClick = {
                                    onLongClickLiability(
                                        CardSourceBounds.fromLayoutCoordinates(
                                            liabilityCoords, 12f, hostView,
                                            pinSnapshotInPlace = true,
                                            startSurfaceColorArgb = colors.surfaceContainer.toArgb()
                                        )
                                    )
                                }
                            )
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(text = "负债", fontSize = 12.sp, color = colors.onSurfaceVariantSummary)
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = if (isMasked) PrivacyMaskManager.MASK_TEXT else summary.totalLiabilityText,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = expenseGreen,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    var lentCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
                    val lentInteraction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .onGloballyPositioned { lentCoords = it }
                            .clip(RoundedCornerShape(12.dp))
                            .combinedClickable(
                                interactionSource = lentInteraction,
                                indication = null,
                                onClick = onClickLent,
                                onLongClick = {
                                    onLongClickLent(
                                        CardSourceBounds.fromLayoutCoordinates(
                                            lentCoords, 12f, hostView,
                                            pinSnapshotInPlace = true,
                                            startSurfaceColorArgb = colors.surfaceContainer.toArgb()
                                        )
                                    )
                                }
                            )
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(text = "借出", fontSize = 12.sp, color = colors.onSurfaceVariantSummary)
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = if (isMasked) PrivacyMaskManager.MASK_TEXT else summary.totalLentText,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = incomeRed,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    var reimburseCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
                    val reimburseInteraction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .onGloballyPositioned { reimburseCoords = it }
                            .clip(RoundedCornerShape(12.dp))
                            .combinedClickable(
                                interactionSource = reimburseInteraction,
                                indication = null,
                                onClick = {
                                    onClickPendingReimburse(
                                        CardSourceBounds.fromLayoutCoordinates(
                                            reimburseCoords, 12f, hostView,
                                            pinSnapshotInPlace = true,
                                            startSurfaceColorArgb = colors.surfaceContainer.toArgb()
                                        )
                                    )
                                },
                                onLongClick = {
                                    onClickPendingReimburse(
                                        CardSourceBounds.fromLayoutCoordinates(
                                            reimburseCoords, 12f, hostView,
                                            pinSnapshotInPlace = true,
                                            startSurfaceColorArgb = colors.surfaceContainer.toArgb()
                                        )
                                    )
                                }
                            )
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(text = "待报销", fontSize = 12.sp, color = colors.onSurfaceVariantSummary)
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = if (isMasked) PrivacyMaskManager.MASK_TEXT else pendingReimburseText,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = pendingOrange,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }

    /** 单个资产卡片（理财走专属卡片，其余走普通卡片），分组与平铺列表共用。 */
    @Composable
    private fun AssetAccountCard(
        item: AssetAccount,
        isCurrencyEnabled: Boolean,
        isCustomBg: Boolean,
        hostView: View,
        modifier: Modifier = Modifier,
        shareText: String? = null,
        subItems: List<AssetSubItem> = emptyList(),
    ) {
        val secSyncTime = ThsSecuritiesSync.lastSyncTime(activity)
        val secAccount = remember(item.id, secSyncTime) { securitiesAccountForAsset(item.id) }
        var holdingsExpanded by remember(item.id) { mutableStateOf(false) }
        Column(modifier = modifier) {
        if (item.type == 3) {
            InvestmentAssetCard(
                item = item,
                isDefault = item.id == defaultAssetId,
                isCustomBg = isCustomBg,
                modifier = Modifier,
                shareText = shareText,
                onClick = { bounds ->
                    HapticUtils.tap(hostView, HapticUtils.Scope.BUTTON_ACTION)
                    MiuixAssetEditorActivity.startForEditFromBounds(activity, item, bounds)
                },
                onLongClick = {
                    HapticUtils.longPress(hostView)
                    toggleDefaultAsset(item)
                }
            )
        } else {
            NormalAssetCard(
                item = item,
                isDefault = item.id == defaultAssetId,
                isCurrencyEnabled = isCurrencyEnabled,
                isCustomBg = isCustomBg,
                modifier = Modifier,
                shareText = shareText,
                onClick = { bounds ->
                    HapticUtils.tap(hostView, HapticUtils.Scope.BUTTON_ACTION)
                    if (item.type == 4) {
                        MiuixInstallmentDetailActivity.startFromBounds(activity, item, bounds)
                    } else {
                        MiuixAssetEditorActivity.startForEditFromBounds(activity, item, bounds)
                    }
                },
                onLongClick = {
                    HapticUtils.longPress(hostView)
                    toggleDefaultAsset(item)
                }
            )
        }
        if (item.type != 4) {
            Spacer(modifier = Modifier.height(6.dp))
            AssetSubItemsToggle(
                item = item,
                subItems = subItems,
                isSecurities = secAccount != null,
                syncTime = secSyncTime,
                expanded = holdingsExpanded,
                onToggle = {
                    HapticUtils.tap(hostView, HapticUtils.Scope.TAB_FILTER)
                    holdingsExpanded = !holdingsExpanded
                }
            )
            if (holdingsExpanded) {
                Spacer(modifier = Modifier.height(6.dp))
                if (subItems.isEmpty() && secAccount != null) {
                    // 升级前缓存的持仓（尚未重新同步生成子项）走旧缓存展示
                    SecuritiesHoldingsPanel(account = secAccount, syncTime = secSyncTime)
                } else {
                    AssetSubItemsPanel(
                        item = item,
                        subItems = subItems,
                        isSecurities = secAccount != null,
                        syncTime = secSyncTime
                    )
                }
            }
        }
        }
    }


    /** 按绑定 assetId 从同花顺持仓缓存里找对应账户（多账户各自对应；单账户兼容旧绑定）。 */
    private fun securitiesAccountForAsset(assetId: Int): org.json.JSONObject? {
        if (assetId == 0) return null
        return try {
            val raw = ThsSecuritiesSync.cachedAccountsJson(activity)
            if (raw.isEmpty()) return null
            val accounts = org.json.JSONObject(raw).optJSONArray("accounts") ?: return null
            for (i in 0 until accounts.length()) {
                val acc = accounts.optJSONObject(i) ?: continue
                if (acc.optInt("assetId", 0) == assetId) return acc
            }
            if (accounts.length() == 1 && ThsSecuritiesSync.boundAssetId(activity) == assetId) {
                accounts.optJSONObject(0)
            } else {
                null
            }
        } catch (e: Exception) {
            null
        }
    }

    /** 资产项下方的子项展开行（证券账户显示为持仓明细；不影响卡片本身点击编辑）。 */
    @Composable
    private fun AssetSubItemsToggle(
        item: AssetAccount,
        subItems: List<AssetSubItem>,
        isSecurities: Boolean,
        syncTime: Long,
        expanded: Boolean,
        onToggle: () -> Unit,
    ) {
        val colors = MiuixTheme.colorScheme
        val label = if (isSecurities) {
            val count = subItems.count { it.source == AssetSubItem.SOURCE_THS && it.sourceKey != "CASH" }
            "持仓明细 · $count 只"
        } else {
            "子项 · ${subItems.size} 项"
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(colors.surfaceContainer.copy(alpha = 0.55f))
                .clickable { onToggle() }
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.onSurface,
                modifier = Modifier.weight(1f)
            )
            if (isSecurities && syncTime > 0) {
                Text(
                    text = "同步 " + java.text.SimpleDateFormat("MM-dd HH:mm", Locale.CHINA)
                        .format(java.util.Date(syncTime)) + "  ",
                    fontSize = 12.sp,
                    color = colors.onSurfaceVariantSummary
                )
            }
            Text(
                text = if (expanded) "▾" else "▸",
                fontSize = 14.sp,
                color = colors.primary
            )
        }
    }

    /**
     * 通用子项面板：子项名称/金额/占父资产项百分比及占比条；
     * 手动子项点行编辑，底部可新增；证券持仓子项由同步维护不可手动改。
     * 有子项时父项金额=子项之和（AssetSubItemManager 重算）。
     */
    @Composable
    private fun AssetSubItemsPanel(
        item: AssetAccount,
        subItems: List<AssetSubItem>,
        isSecurities: Boolean,
        syncTime: Long,
    ) {
        val colors = MiuixTheme.colorScheme
        val masked = PrivacyMaskManager.isMasked
        // 排序方式持久化：manual 手动 / amount_desc / amount_asc / name
        var sortMode by remember {
            mutableStateOf(
                assetDisplayPrefs.getString("subitem_sort_mode", "manual") ?: "manual"
            )
        }
        val sortedSubItems = remember(subItems, sortMode) {
            when (sortMode) {
                "amount_desc" -> subItems.sortedByDescending { it.amount }
                "amount_asc" -> subItems.sortedBy { it.amount }
                "name" -> subItems.sortedBy { it.name.orEmpty() }
                else -> subItems.sortedWith(compareBy({ it.sortOrder }, { it.id }))
            }
        }
        val sortLabel = when (sortMode) {
            "amount_desc" -> "金额↓"
            "amount_asc" -> "金额↑"
            "name" -> "名称"
            else -> "手动"
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(colors.surfaceContainer.copy(alpha = 0.38f))
                .padding(horizontal = 14.dp, vertical = 12.dp)
        ) {
            if (subItems.size > 1) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Spacer(modifier = Modifier.weight(1f))
                    Text(
                        text = "排序：$sortLabel",
                        fontSize = 12.sp,
                        color = colors.primary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                sortMode = when (sortMode) {
                                    "manual" -> "amount_desc"
                                    "amount_desc" -> "amount_asc"
                                    "amount_asc" -> "name"
                                    else -> "manual"
                                }
                                assetDisplayPrefs.edit()
                                    .putString("subitem_sort_mode", sortMode).apply()
                            }
                            .padding(horizontal = 6.dp, vertical = 4.dp)
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
            }
            if (subItems.isEmpty()) {
                Text(
                    text = "暂无子项。添加子项后，该资产项金额将自动等于子项金额之和。",
                    fontSize = 12.sp,
                    color = colors.onSurfaceVariantSummary
                )
                Spacer(modifier = Modifier.height(8.dp))
            } else {
                sortedSubItems.forEach { sub ->
                    AssetSubItemRow(
                        item, sub, masked,
                        showMoveButtons = sortMode == "manual" &&
                            sub.source == AssetSubItem.SOURCE_MANUAL,
                        onMove = { dir -> moveSubItem(subItems, sub, dir) }
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                }
            }
            if (isSecurities) {
                Text(
                    text = "持仓子项由同花顺同步自动维护，不可手动修改" +
                        if (syncTime > 0) {
                            " · 数据同步于 " + java.text.SimpleDateFormat("MM-dd HH:mm", Locale.CHINA)
                                .format(java.util.Date(syncTime))
                        } else {
                            ""
                        },
                    fontSize = 12.sp,
                    color = colors.onSurfaceVariantSummary
                )
            } else {
                Text(
                    text = "+ 添加子项",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.primary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { showSubItemDialog(item, null) }
                        .padding(horizontal = 6.dp, vertical = 6.dp)
                )
            }
        }
    }

    @Composable
    private fun AssetSubItemRow(
        item: AssetAccount,
        sub: AssetSubItem,
        masked: Boolean,
        showMoveButtons: Boolean = false,
        onMove: (Int) -> Unit = {},
    ) {
        val colors = MiuixTheme.colorScheme
        val pct = if (item.amount != 0.0) sub.amount / item.amount * 100 else null
        // 同花顺持仓 note 编码：THS1|代码|股数|现价|今日盈亏|今日涨跌幅|持仓盈亏
        val thsParts = if (sub.source == AssetSubItem.SOURCE_THS &&
            sub.note.orEmpty().startsWith("THS1|")
        ) {
            sub.note.split("|")
        } else {
            null
        }
        fun part(i: Int): Double? = thsParts?.getOrNull(i)?.toDoubleOrNull()
        val todayProfit = part(4)
        val todayPct = part(5)
        val change = todayProfit ?: part(6)
        val red = Color(0xFFE53935)
        val green = Color(0xFF43A047)
        val subText = if (thsParts != null) {
            buildString {
                val code = thsParts.getOrNull(1).orEmpty()
                if (code.isNotEmpty()) append(code)
                part(2)?.let {
                    if (isNotEmpty()) append(" · ")
                    append(String.format(Locale.CHINA, "%.0f 股", it))
                }
                part(3)?.let {
                    if (isNotEmpty()) append(" · ")
                    append(String.format(Locale.CHINA, "现价 %.2f", it))
                }
            }
        } else {
            sub.note.orEmpty()
        }
        val tintArgb = resolveSubItemColorArgb(sub)
        val mainTextColor = when {
            tintArgb == null -> colors.onSurface
            ColorUtils.calculateLuminance(tintArgb) > 0.40 -> Color(0xFF111111)
            else -> Color.White
        }
        val subTextColor = if (tintArgb == null) {
            colors.onSurfaceVariantSummary
        } else {
            mainTextColor.copy(alpha = 0.8f)
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .then(
                    if (tintArgb != null) {
                        Modifier.background(Color(tintArgb).copy(alpha = 0.85f))
                    } else {
                        Modifier
                    }
                )
                .then(
                    if (sub.source == AssetSubItem.SOURCE_MANUAL) {
                        Modifier.clickable { showSubItemDialog(item, sub) }
                    } else {
                        Modifier
                    }
                )
                .padding(horizontal = 10.dp, vertical = 8.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth()) {
                if (AssetIconHelper.hasSvgIcon(sub.svgIcon)) {
                    AssetSvgIconView(svg = sub.svgIcon, modifier = Modifier.size(24.dp))
                    Spacer(modifier = Modifier.width(10.dp))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = sub.name.orEmpty(),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = mainTextColor
                    )
                    if (subText.isNotEmpty()) {
                        Text(text = subText, fontSize = 12.sp, color = subTextColor)
                    }
                }
                if (showMoveButtons) {
                    Column {
                        Text(
                            text = "↑",
                            fontSize = 14.sp,
                            color = colors.primary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { onMove(-1) }
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                        Text(
                            text = "↓",
                            fontSize = 14.sp,
                            color = colors.primary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { onMove(1) }
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = if (masked) {
                            PrivacyMaskManager.MASK_TEXT
                        } else {
                            String.format(Locale.CHINA, "¥%,.2f", sub.amount)
                        },
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = mainTextColor
                    )
                    if (change != null || todayPct != null) {
                        val label = if (todayProfit != null) "今日" else "持仓盈亏"
                        val changeText = buildString {
                            append(label).append(' ')
                            if (change != null) {
                                append(
                                    if (masked) PrivacyMaskManager.MASK_TEXT
                                    else String.format(Locale.CHINA, "%+,.2f", change)
                                )
                            }
                            if (todayPct != null) {
                                append(String.format(Locale.CHINA, " (%+.2f%%)", todayPct))
                            }
                        }
                        Text(
                            text = changeText,
                            fontSize = 12.sp,
                            color = when {
                                (change ?: 0.0) > 0 || (todayPct ?: 0.0) > 0 -> red
                                (change ?: 0.0) < 0 || (todayPct ?: 0.0) < 0 -> green
                                else -> colors.onSurfaceVariantSummary
                            }
                        )
                    }
                    if (pct != null) {
                        Text(
                            text = String.format(Locale.CHINA, "占该项 %.1f%%", pct),
                            fontSize = 12.sp,
                            color = subTextColor
                        )
                    }
                }
            }
            if (pct != null) {
                Spacer(modifier = Modifier.height(4.dp))
                Box(
                    modifier = Modifier.fillMaxWidth().height(4.dp)
                        .background(colors.surfaceVariant, RoundedCornerShape(2.dp))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth((pct / 100).toFloat().coerceIn(0f, 1f))
                            .height(4.dp)
                            .background(colors.primary, RoundedCornerShape(2.dp))
                    )
                }
            }
        }
    }

    /** 手动排序：与相邻子项交换 sortOrder 并持久化。 */
    private fun moveSubItem(subItems: List<AssetSubItem>, sub: AssetSubItem, dir: Int) {
        val ordered = subItems.sortedWith(compareBy({ it.sortOrder }, { it.id }))
        val idx = ordered.indexOfFirst { it.id == sub.id }
        val swapIdx = idx + dir
        if (idx < 0 || swapIdx !in ordered.indices) return
        val other = ordered[swapIdx]
        AppDatabase.databaseWriteExecutor.execute {
            val db = AppDatabase.getDatabase(activity)
            // 归一化 sortOrder 后交换，避免历史 sortOrder 重复导致交换无效
            ordered.forEachIndexed { i, s ->
                if (s.sortOrder != i) {
                    s.sortOrder = i
                    db.assetSubItemDao().update(s)
                }
            }
            val a = ordered[idx]
            val b = ordered[swapIdx]
            val tmp = a.sortOrder
            a.sortOrder = b.sortOrder
            b.sortOrder = tmp
            db.assetSubItemDao().update(a)
            db.assetSubItemDao().update(b)
        }
    }

    /** 新增/编辑/删除手动子项（保存后父项金额自动重算为子项之和）。 */
    private fun showSubItemDialog(item: AssetAccount, existing: AssetSubItem?) {
        val pad = (16 * activity.resources.displayMetrics.density).toInt()
        val layout = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, 0)
        }
        val nameInput = android.widget.EditText(activity).apply {
            hint = "子项名称"
            setText(existing?.name.orEmpty())
        }
        val amountInput = android.widget.EditText(activity).apply {
            hint = "金额"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or
                android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL or
                android.text.InputType.TYPE_NUMBER_FLAG_SIGNED
            if (existing != null) {
                setText(String.format(Locale.US, "%.2f", existing.amount))
            }
        }
        val noteInput = android.widget.EditText(activity).apply {
            hint = "备注（可选）"
            setText(existing?.note.orEmpty())
        }
        // 颜色选择与资产项同口径：默认/红色/绿色/自定义HEX
        val colorOptions = listOf("默认颜色", "红色背景", "绿色背景", "自定义")
        val colorSpinner = android.widget.Spinner(activity).apply {
            adapter = android.widget.ArrayAdapter(
                activity, android.R.layout.simple_spinner_dropdown_item, colorOptions
            )
            setSelection((existing?.colorType ?: 0).coerceIn(0, colorOptions.lastIndex))
        }
        val hexInput = android.widget.EditText(activity).apply {
            hint = "自定义颜色（示例：#4A90E2，选「自定义」时填）"
            setText(existing?.customColorHex.orEmpty())
        }
        // 图标与资产项同口径：粘贴 SVG 代码
        val svgInput = android.widget.EditText(activity).apply {
            hint = "SVG 图标代码（可选，粘贴 SVG 即可）"
            minLines = 2
            maxLines = 4
            setText(existing?.svgIcon.orEmpty())
        }
        layout.addView(nameInput)
        layout.addView(amountInput)
        layout.addView(noteInput)
        layout.addView(colorSpinner)
        layout.addView(hexInput)
        layout.addView(svgInput)
        val builder = android.app.AlertDialog.Builder(activity)
            .setTitle(if (existing == null) "添加子项" else "编辑子项")
            .setMessage("有子项时，「${item.name.orEmpty()}」金额自动等于子项金额之和。")
            .setView(layout)
            .setNegativeButton("取消", null)
            .setPositiveButton("保存") { _, _ ->
                val name = nameInput.text.toString().trim()
                val amount = amountInput.text.toString().trim().toDoubleOrNull()
                if (name.isEmpty() || amount == null) {
                    Toast.makeText(activity, "请输入子项名称和有效金额", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val note = noteInput.text.toString().trim()
                val colorType = colorSpinner.selectedItemPosition
                var customHex = ""
                if (colorType == 3) {
                    val raw = hexInput.text.toString().trim()
                    val normalized = if (raw.startsWith("#")) raw else "#$raw"
                    try {
                        AndroidColor.parseColor(normalized)
                        customHex = normalized
                    } catch (_: Exception) {
                        Toast.makeText(
                            activity, "自定义色值格式不正确（示例：#4A90E2）", Toast.LENGTH_SHORT
                        ).show()
                        return@setPositiveButton
                    }
                }
                val svgIcon = AssetIconHelper.normalizeSvg(svgInput.text.toString())
                if (svgIcon.isNotEmpty() &&
                    AssetIconHelper.createSvgDrawable(activity, svgIcon) == null
                ) {
                    Toast.makeText(activity, "SVG 解析失败，请检查代码", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                AppDatabase.databaseWriteExecutor.execute {
                    val db = AppDatabase.getDatabase(activity)
                    if (existing == null) {
                        AssetSubItemManager.addManual(
                            db, item.id, name, amount, note, colorType, customHex, svgIcon
                        )
                    } else {
                        existing.name = name
                        existing.amount = amount
                        existing.note = note
                        existing.colorType = colorType
                        existing.customColorHex = customHex
                        existing.svgIcon = svgIcon
                        AssetSubItemManager.updateManual(db, existing)
                    }
                }
            }
        if (existing != null) {
            builder.setNeutralButton("删除子项") { _, _ ->
                AppDatabase.databaseWriteExecutor.execute {
                    AssetSubItemManager.delete(AppDatabase.getDatabase(activity), existing)
                }
            }
        }
        builder.show()
    }

    /** 资产页内展开的持仓明细：每只股票市值/今日涨跌/占账户占比，底部闲置资金。 */
    @Composable
    private fun SecuritiesHoldingsPanel(account: org.json.JSONObject, syncTime: Long) {
        val colors = MiuixTheme.colorScheme
        val masked = PrivacyMaskManager.isMasked
        val total = account.optDouble("totalAsset", 0.0)
        val positions = account.optJSONArray("positions")
        fun money(v: Double): String =
            if (masked) PrivacyMaskManager.MASK_TEXT
            else String.format(Locale.CHINA, "¥%,.2f", v)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(colors.surfaceContainer.copy(alpha = 0.38f))
                .padding(horizontal = 14.dp, vertical = 12.dp)
        ) {
            if (positions == null || positions.length() == 0) {
                Text(
                    text = "该账户未返回持仓明细（可能只返回汇总）",
                    fontSize = 12.sp,
                    color = colors.onSurfaceVariantSummary
                )
            } else {
                for (pi in 0 until positions.length()) {
                    val pos = positions.optJSONObject(pi) ?: continue
                    SecuritiesPositionRow(pos, total, masked)
                    Spacer(modifier = Modifier.height(10.dp))
                }
            }
            if (account.has("cash")) {
                val cash = account.optDouble("cash", 0.0)
                val cashPct = if (total > 0) cash / total * 100 else 0.0
                Row(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "闲置资金",
                        fontSize = 14.sp,
                        color = colors.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = money(cash) + String.format(Locale.CHINA, " · %.1f%%", cashPct),
                        fontSize = 14.sp,
                        color = colors.onSurfaceVariantSummary
                    )
                }
            }
            if (syncTime > 0) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "数据同步于 " + java.text.SimpleDateFormat("MM-dd HH:mm", Locale.CHINA)
                        .format(java.util.Date(syncTime)) + "（离线显示上次同步结果）",
                    fontSize = 12.sp,
                    color = colors.onSurfaceVariantSummary
                )
            }
        }
    }

    @Composable
    private fun SecuritiesPositionRow(pos: org.json.JSONObject, accountTotal: Double, masked: Boolean) {
        val colors = MiuixTheme.colorScheme
        val mv = if (pos.has("marketValue")) pos.optDouble("marketValue") else null
        val pct = if (mv != null && accountTotal > 0) mv / accountTotal * 100 else null
        val todayProfit = if (pos.has("todayProfit")) pos.optDouble("todayProfit") else null
        val todayPct = if (pos.has("todayPct")) pos.optDouble("todayPct") else null
        val profit = if (pos.has("profit")) pos.optDouble("profit") else null
        val change = todayProfit ?: profit
        val changeLabel = if (todayProfit != null) "今日" else "持仓盈亏"
        val red = Color(0xFFE53935)
        val green = Color(0xFF43A047)
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = pos.optString("name").ifEmpty { pos.optString("code") },
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurface
                    )
                    val sub = buildString {
                        val code = pos.optString("code")
                        if (code.isNotEmpty()) append(code)
                        if (pos.has("quantity")) {
                            if (isNotEmpty()) append(" · ")
                            append(String.format(Locale.CHINA, "%.0f 股", pos.optDouble("quantity")))
                        }
                        if (pos.has("price")) {
                            if (isNotEmpty()) append(" · ")
                            append(String.format(Locale.CHINA, "现价 %.2f", pos.optDouble("price")))
                        }
                    }
                    if (sub.isNotEmpty()) {
                        Text(text = sub, fontSize = 12.sp, color = colors.onSurfaceVariantSummary)
                    }
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = when {
                            masked -> PrivacyMaskManager.MASK_TEXT
                            mv != null -> String.format(Locale.CHINA, "¥%,.2f", mv)
                            else -> "—"
                        },
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurface
                    )
                    if (change != null || todayPct != null) {
                        val changeText = buildString {
                            append(changeLabel).append(' ')
                            if (change != null) {
                                append(
                                    if (masked) PrivacyMaskManager.MASK_TEXT
                                    else String.format(Locale.CHINA, "%+,.2f", change)
                                )
                            }
                            if (todayPct != null) {
                                append(String.format(Locale.CHINA, " (%+.2f%%)", todayPct))
                            }
                        }
                        Text(
                            text = changeText,
                            fontSize = 12.sp,
                            color = when {
                                (change ?: 0.0) > 0 || (todayPct ?: 0.0) > 0 -> red
                                (change ?: 0.0) < 0 || (todayPct ?: 0.0) < 0 -> green
                                else -> colors.onSurfaceVariantSummary
                            }
                        )
                    }
                    if (pct != null) {
                        Text(
                            text = String.format(Locale.CHINA, "占账户 %.1f%%", pct),
                            fontSize = 12.sp,
                            color = colors.onSurfaceVariantSummary
                        )
                    }
                }
            }
            if (pct != null) {
                Spacer(modifier = Modifier.height(4.dp))
                Box(
                    modifier = Modifier.fillMaxWidth().height(4.dp)
                        .background(colors.surfaceVariant, RoundedCornerShape(2.dp))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth((pct / 100).toFloat().coerceIn(0f, 1f))
                            .height(4.dp)
                            .background(colors.primary, RoundedCornerShape(2.dp))
                    )
                }
            }
        }
    }

    /**
     * 分类大卡片：顶部是分类标题行（箭头折叠/展开、点标题切到该分类标签、
     * 项数与分类总资产），下方在同一张大卡片内列组内资产小卡片；
     * 折叠时只剩标题行。外层用半透明 surface 与内层实心资产卡片拉开层次，
     * 自定义壁纸背景时走毛玻璃，与资产卡片保持一致。
     */
    @Composable
    private fun AssetCategoryGroupCard(
        group: AssetCategoryGroup,
        isCurrencyEnabled: Boolean,
        isCustomBg: Boolean,
        hostView: View,
        collapsed: Boolean,
        subItemsByAsset: Map<Int, List<AssetSubItem>> = emptyMap(),
        onToggleCollapsed: () -> Unit,
        onHeaderClick: (() -> Unit)?,
        modifier: Modifier = Modifier,
    ) {
        val colors = MiuixTheme.colorScheme
        val isMasked = PrivacyMaskManager.isMasked
        val outerModifier = if (isCustomBg) {
            modifier
                .fillMaxWidth()
                .miuixLiveGlass(cornerRadius = 20.dp, blurRadiusDp = 24f)
                .clip(RoundedCornerShape(20.dp))
                .background(colors.surfaceContainer.copy(alpha = 0.38f))
        } else {
            modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(colors.surfaceContainer.copy(alpha = 0.55f))
        }
        Column(modifier = outerModifier) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 8.dp, end = 16.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .clickable { onToggleCollapsed() },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (collapsed) "▸" else "▾",
                        fontSize = 16.sp,
                        color = colors.onSurface
                    )
                }
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .then(if (onHeaderClick != null) Modifier.clickable { onHeaderClick() } else Modifier)
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = group.name,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "${group.accounts.size} 项",
                        fontSize = 12.sp,
                        color = colors.onSurfaceVariantSummary
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    Text(
                        text = if (isMasked) PrivacyMaskManager.MASK_TEXT else group.totalText,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.primary,
                        maxLines = 1
                    )
                }
            }
            if (!collapsed) {
                Column(
                    modifier = Modifier.padding(start = 10.dp, end = 10.dp, bottom = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    group.accounts.forEach { item ->
                        AssetAccountCard(
                            item = item,
                            isCurrencyEnabled = isCurrencyEnabled,
                            isCustomBg = isCustomBg,
                            hostView = hostView,
                            subItems = subItemsByAsset[item.id].orEmpty(),
                            shareText = itemShareText(item, group.accounts)
                        )
                    }
                }
            }
        }
    }

    @Composable
    private fun AssetCategoryFilterBar(
        categories: List<String>,
        selected: String,
        labelColor: Color,
        onSelect: (String) -> Unit,
    ) {
        val colors = MiuixTheme.colorScheme
        val chips = remember(categories) { listOf("全部") + categories }
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            item(key = "filter_label") {
                Text(
                    text = "筛选",
                    fontSize = 13.sp,
                    color = labelColor,
                    modifier = Modifier.padding(end = 4.dp)
                )
            }
            items(chips, key = { it }) { cat ->
                val isSelected = cat == selected
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(
                            if (isSelected) colors.primary
                            else colors.surfaceContainerHigh.copy(alpha = 0.85f)
                        )
                        .clickable { onSelect(cat) }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = cat,
                        fontSize = 13.sp,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (isSelected) colors.onPrimary else colors.onSurface
                    )
                }
            }
        }
    }

    @OptIn(ExperimentalFoundationApi::class)
    @Composable
    private fun NormalAssetCard(
        item: AssetAccount,
        isDefault: Boolean,
        isCurrencyEnabled: Boolean,
        isCustomBg: Boolean,
        modifier: Modifier = Modifier,
        shareText: String? = null,
        onClick: (CardSourceBounds?) -> Unit,
        onLongClick: () -> Unit,
    ) {
        val colors = MiuixTheme.colorScheme
        val hostView = LocalView.current
        var cardCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
        val symbol = if (!item.currencySymbol.isNullOrEmpty()) item.currencySymbol else "¥"
        val displaySymbol = if (isCurrencyEnabled) symbol else ""

        val isMasked = PrivacyMaskManager.isMasked
        val amountText = if (isMasked) {
            PrivacyMaskManager.MASK_TEXT
        } else if (item.type == 4) {
            displaySymbol + String.format(Locale.CHINA, "%.2f", item.remainingAmount)
        } else {
            displaySymbol + String.format(Locale.CHINA, "%.2f", item.amount)
        }
        val subtitle = if (item.type == 4) {
            if (isMasked) {
                "还剩 ${item.remainingInstallments}/${item.totalInstallments} 期 | ****/期"
            } else {
                String.format(
                    Locale.CHINA,
                    "还剩 %d/%d 期 | %s%.2f/期",
                    item.remainingInstallments,
                    item.totalInstallments,
                    displaySymbol,
                    item.installmentAmount
                )
            }
        } else if (securitiesAccountForAsset(item.id) != null) {
            val secAcc = securitiesAccountForAsset(item.id)
            val profit = if (secAcc != null && secAcc.has("todayProfit")) {
                secAcc.optDouble("todayProfit")
            } else {
                ThsSecuritiesSync.todayProfit(activity)
            }
            val pct = if (profit != null && secAcc != null) {
                val total = secAcc.optDouble("totalAsset", 0.0)
                val base = total - profit
                if (base > 0) profit / base * 100 else ThsSecuritiesSync.todayProfitPct(activity)
            } else {
                ThsSecuritiesSync.todayProfitPct(activity)
            }
            val syncTime = ThsSecuritiesSync.lastSyncTime(activity)
            val profitText = if (isMasked) {
                "今日 ${PrivacyMaskManager.MASK_TEXT}"
            } else if (profit != null) {
                val pctText = if (pct != null) String.format(Locale.CHINA, " (%+.2f%%)", pct) else ""
                String.format(Locale.CHINA, "今日 %+.2f%s", profit, pctText)
            } else {
                "证券账户"
            }
            val timeText = if (syncTime > 0) {
                " · 同步 " + java.text.SimpleDateFormat("HH:mm", Locale.CHINA)
                    .format(java.util.Date(syncTime))
            } else {
                ""
            }
            profitText + timeText
        } else {
            item.assetCategory.orEmpty()
        }
        val subtitleWithShare = when {
            shareText.isNullOrEmpty() -> subtitle
            subtitle.isEmpty() -> shareText
            else -> "$subtitle · $shareText"
        }

        val customColorArgb = resolveCustomColorArgb(item)
        val hasHighlight = isDefault || customColorArgb != null
        val cardTintArgb = if (isDefault) colors.primary.toArgb() else customColorArgb
        val highlightTextColor = when {
            isDefault -> colors.onPrimary
            customColorArgb != null && ColorUtils.calculateLuminance(customColorArgb) > 0.40 -> Color(0xFF111111)
            else -> Color.White
        }

        val defaultAmountColor = when (item.type) {
            0 -> colors.primary
            1, 4 -> Color(MiuixViewStyler.resolveColor(activity, R.color.expense_green))
            else -> Color(MiuixViewStyler.resolveColor(activity, R.color.income_red))
        }

        val cardContent: @Composable () -> Unit = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .combinedClickable(
                        onClick = { onClick(CardSourceBounds.fromLayoutCoordinates(cardCoords, 16f, hostView)) },
                        onLongClick = onLongClick
                    )
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (AssetIconHelper.hasSvgIcon(item.svgIcon)) {
                    AssetSvgIconView(svg = item.svgIcon, modifier = Modifier.size(26.dp))
                    Spacer(modifier = Modifier.width(12.dp))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.name.orEmpty(),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (hasHighlight) highlightTextColor else colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (subtitleWithShare.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(3.dp))
                        Text(
                            text = subtitleWithShare,
                            fontSize = 12.sp,
                            color = if (hasHighlight) highlightTextColor.copy(alpha = 0.8f) else colors.onSurfaceVariantSummary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = amountText,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (hasHighlight) highlightTextColor else defaultAmountColor
                )
            }
        }

        if (cardTintArgb != null) {
            val tintedColor = Color(cardTintArgb)
            val cardModifier = if (isCustomBg) {
                modifier
                    .fillMaxWidth()
                    .onGloballyPositioned { cardCoords = it }
                    .miuixLiveGlass(cornerRadius = 16.dp, blurRadiusDp = 24f)
                    .clip(RoundedCornerShape(16.dp))
                    .background(tintedColor.copy(alpha = 0.72f))
            } else {
                modifier
                    .fillMaxWidth()
                    .onGloballyPositioned { cardCoords = it }
                    .clip(RoundedCornerShape(16.dp))
                    .background(tintedColor)
            }
            Box(modifier = cardModifier) { cardContent() }
        } else {
            MiuixSubPageCard(
                modifier = modifier
                    .fillMaxWidth()
                    .onGloballyPositioned { cardCoords = it },
                cornerRadius = 16.dp
            ) {
                cardContent()
            }
        }
    }

    @OptIn(ExperimentalFoundationApi::class)
    @Composable
    private fun InvestmentAssetCard(
        item: AssetAccount,
        isDefault: Boolean,
        isCustomBg: Boolean,
        modifier: Modifier = Modifier,
        shareText: String? = null,
        onClick: (CardSourceBounds?) -> Unit,
        onLongClick: () -> Unit,
    ) {
        val colors = MiuixTheme.colorScheme
        val hostView = LocalView.current
        var cardCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
        val symbol = if (!item.currencySymbol.isNullOrEmpty()) item.currencySymbol else "¥"
        val typeStr = if (item.isFixedTerm) "定期" else "活期"
        val interestModeStr = if (item.isCompoundInterest) "复利" else "单利"

        val (depositStr, settlementStr) = remember(item.depositDate, item.durationMonths) {
            if (item.depositDate > 0L) {
                val fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd")
                val dDate = Instant.ofEpochMilli(item.depositDate).atZone(ZoneId.systemDefault()).toLocalDate()
                val sDate = dDate.plusMonths(item.durationMonths.toLong())
                dDate.format(fmt) to sDate.format(fmt)
            } else {
                "--" to "--"
            }
        }

        val isMasked = PrivacyMaskManager.isMasked
        val infoText = if (isMasked) {
            String.format(
                Locale.CHINA,
                "%s (%s | %s)\n本金: %s\n存入: %s | 结算: %s\n周期: %d个月 | 年化: %.2f%%\n预计结算: %s",
                item.name.orEmpty(),
                typeStr,
                interestModeStr,
                PrivacyMaskManager.MASK_TEXT,
                depositStr,
                settlementStr,
                item.durationMonths,
                item.interestRate,
                PrivacyMaskManager.MASK_TEXT
            )
        } else {
            String.format(
                Locale.CHINA,
                "%s (%s | %s)\n本金: %s%.2f\n存入: %s | 结算: %s\n周期: %d个月 | 年化: %.2f%%\n预计结算: %s%.2f",
                item.name.orEmpty(),
                typeStr,
                interestModeStr,
                symbol,
                item.amount,
                depositStr,
                settlementStr,
                item.durationMonths,
                item.interestRate,
                symbol,
                item.expectedReturn
            )
        }
        val infoTextWithShare =
            if (shareText.isNullOrEmpty()) infoText else infoText + "\n" + shareText

        val customColorArgb = resolveCustomColorArgb(item)
        val hasHighlight = isDefault || customColorArgb != null
        val cardTintArgb = if (isDefault) colors.primary.toArgb() else customColorArgb
        val textColor = when {
            isDefault -> colors.onPrimary
            customColorArgb != null && ColorUtils.calculateLuminance(customColorArgb) > 0.40 -> Color(0xFF111111)
            hasHighlight -> Color.White
            else -> colors.onSurface
        }

        val cardContent: @Composable () -> Unit = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .combinedClickable(
                        onClick = { onClick(CardSourceBounds.fromLayoutCoordinates(cardCoords, 16f, hostView)) },
                        onLongClick = onLongClick
                    )
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (AssetIconHelper.hasSvgIcon(item.svgIcon)) {
                    AssetSvgIconView(svg = item.svgIcon, modifier = Modifier.size(28.dp))
                    Spacer(modifier = Modifier.width(12.dp))
                }
                Text(
                    text = infoTextWithShare,
                    fontSize = 13.sp,
                    lineHeight = 20.sp,
                    color = textColor,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        if (cardTintArgb != null) {
            val tintedColor = Color(cardTintArgb)
            val cardModifier = if (isCustomBg) {
                modifier
                    .fillMaxWidth()
                    .onGloballyPositioned { cardCoords = it }
                    .miuixLiveGlass(cornerRadius = 16.dp, blurRadiusDp = 24f)
                    .clip(RoundedCornerShape(16.dp))
                    .background(tintedColor.copy(alpha = 0.72f))
            } else {
                modifier
                    .fillMaxWidth()
                    .onGloballyPositioned { cardCoords = it }
                    .clip(RoundedCornerShape(16.dp))
                    .background(tintedColor)
            }
            Box(modifier = cardModifier) { cardContent() }
        } else {
            MiuixSubPageCard(
                modifier = modifier
                    .fillMaxWidth()
                    .onGloballyPositioned { cardCoords = it },
                cornerRadius = 16.dp
            ) {
                cardContent()
            }
        }
    }

    @Composable
    private fun AssetSvgIconView(svg: String?, modifier: Modifier = Modifier) {
        AndroidView(
            modifier = modifier,
            factory = { ctx ->
                ImageView(ctx).apply {
                    scaleType = ImageView.ScaleType.FIT_CENTER
                }
            },
            update = { iv ->
                AssetIconHelper.bindSvgIcon(iv, svg)
            }
        )
    }

    private fun resolveSubItemColorArgb(sub: AssetSubItem): Int? {
        return when (sub.colorType) {
            1 -> MiuixViewStyler.resolveColor(activity, R.color.income_red)
            2 -> MiuixViewStyler.resolveColor(activity, R.color.expense_green)
            3 -> try {
                AndroidColor.parseColor(sub.customColorHex)
            } catch (_: Exception) {
                null
            }
            else -> null
        }
    }

    private fun resolveCustomColorArgb(item: AssetAccount): Int? {
        return when (item.colorType) {
            1 -> MiuixViewStyler.resolveColor(activity, R.color.income_red)
            2 -> MiuixViewStyler.resolveColor(activity, R.color.expense_green)
            3 -> try {
                AndroidColor.parseColor(item.customColorHex)
            } catch (_: Exception) {
                null
            }
            else -> null
        }
    }

    private fun toggleDefaultAsset(account: AssetAccount) {
        if (account.type == 0 || account.type == 1) {
            if (config.defaultAssetId == account.id) {
                config.defaultAssetId = -1
                defaultAssetId = -1
                Toast.makeText(activity, "已取消默认支付项", Toast.LENGTH_SHORT).show()
            } else {
                config.defaultAssetId = account.id
                defaultAssetId = account.id
                Toast.makeText(activity, "已设为默认支付项", Toast.LENGTH_SHORT).show()
            }
        } else {
            Toast.makeText(activity, "仅支持将资产或负债设为默认支付项", Toast.LENGTH_SHORT).show()
        }
    }

    private fun computeSingleCurrencySummary(accounts: List<AssetAccount>): AssetsSummaryUiState {
        var totalAsset = 0.0
        var totalLiability = 0.0
        var totalLent = 0.0
        for (acc in accounts) {
            if (acc.type == 1 || acc.type == 4) {
                totalLiability += acc.amount
            } else if (acc.type == 2) {
                totalLent += acc.amount
            }
            if (acc.isIncludedInTotal) {
                when (acc.type) {
                    0, 3, 2 -> totalAsset += acc.amount
                    1, 4 -> totalAsset -= acc.amount
                }
            }
        }
        return AssetsSummaryUiState(
            totalAssetsText = String.format(Locale.CHINA, "%.2f", totalAsset),
            totalAssetsCompact = false,
            totalLiabilityText = String.format(Locale.CHINA, "%.2f", totalLiability),
            totalLentText = String.format(Locale.CHINA, "%.2f", totalLent)
        )
    }

    private fun computeMultiCurrencySeparateSummary(accounts: List<AssetAccount>): AssetsSummaryUiState {
        val assetMap = TreeMap<String, Double>()
        val liabilityMap = TreeMap<String, Double>()
        val lentMap = TreeMap<String, Double>()

        for (acc in accounts) {
            val symbol = if (!acc.currencySymbol.isNullOrEmpty()) acc.currencySymbol else "¥"
            if (acc.type == 1 || acc.type == 4) {
                liabilityMap[symbol] = (liabilityMap[symbol] ?: 0.0) + acc.amount
            } else if (acc.type == 2) {
                lentMap[symbol] = (lentMap[symbol] ?: 0.0) + acc.amount
            }
            if (acc.isIncludedInTotal) {
                val cur = assetMap[symbol] ?: 0.0
                when (acc.type) {
                    0, 3, 2 -> assetMap[symbol] = cur + acc.amount
                    1, 4 -> assetMap[symbol] = cur - acc.amount
                }
            }
        }
        return AssetsSummaryUiState(
            totalAssetsText = formatMultiCurrency(assetMap),
            totalAssetsCompact = assetMap.size > 1,
            totalLiabilityText = formatMultiCurrency(liabilityMap),
            totalLentText = formatMultiCurrency(lentMap)
        )
    }

    private suspend fun computeUnifiedCurrencySummary(
        appCtx: Context,
        accounts: List<AssetAccount>,
        targetCode: String,
        targetSymbol: String,
    ): AssetsSummaryUiState {
        val assetAmounts = HashMap<String, Double>()
        val liabilityAmounts = HashMap<String, Double>()
        val lentAmounts = HashMap<String, Double>()

        for (acc in accounts) {
            val code = symbolToCurrencyCode(acc.currencySymbol)
            if (acc.type == 1 || acc.type == 4) {
                liabilityAmounts[code] = (liabilityAmounts[code] ?: 0.0) + acc.amount
            } else if (acc.type == 2) {
                lentAmounts[code] = (lentAmounts[code] ?: 0.0) + acc.amount
            }
            if (acc.isIncludedInTotal) {
                val cur = assetAmounts[code] ?: 0.0
                when (acc.type) {
                    0, 3, 2 -> assetAmounts[code] = cur + acc.amount
                    1, 4 -> assetAmounts[code] = cur - acc.amount
                }
            }
        }

        val rateManager = ExchangeRateManager(appCtx)
        val totalAssetText = convertAmountMap(rateManager, assetAmounts, targetCode)?.let {
            targetSymbol + String.format(Locale.CHINA, "%.2f", it)
        } ?: "$targetSymbol 网络错误"
        val totalLiabText = convertAmountMap(rateManager, liabilityAmounts, targetCode)?.let {
            targetSymbol + String.format(Locale.CHINA, "%.2f", it)
        } ?: "$targetSymbol -"
        val totalLentText = convertAmountMap(rateManager, lentAmounts, targetCode)?.let {
            targetSymbol + String.format(Locale.CHINA, "%.2f", it)
        } ?: "$targetSymbol -"

        return AssetsSummaryUiState(
            totalAssetsText = totalAssetText,
            totalAssetsCompact = false,
            totalLiabilityText = totalLiabText,
            totalLentText = totalLentText
        )
    }

    private suspend fun convertAmountMap(
        rateManager: ExchangeRateManager,
        amounts: Map<String, Double>,
        targetCode: String,
    ): Double? = suspendCancellableCoroutine { cont ->
        rateManager.convertAmounts(amounts, targetCode, object : ExchangeRateManager.ConvertCallback {
            override fun onSuccess(convertedAmount: Double) {
                if (cont.isActive) cont.resume(convertedAmount)
            }

            override fun onError(error: String) {
                if (cont.isActive) cont.resume(null)
            }
        })
    }

    /** 资产带符号金额：负债/分期为负，分期取剩余应还，与卡片显示一致。 */
    private fun signedAssetValue(acc: AssetAccount): Double {
        val value = if (acc.type == 4) acc.remainingAmount else acc.amount
        return if (acc.type == 1 || acc.type == 4) -value else value
    }

    private fun currencySymbolOf(acc: AssetAccount): String =
        if (!acc.currencySymbol.isNullOrEmpty()) acc.currencySymbol else "¥"

    /**
     * 分类总额 + 占总资产比例。分母与顶部汇总口径一致：全部计入总资产
     * （isIncludedInTotal）的资产按币种带符号求和；分子为该分类计入总资产
     * 部分（未计入总资产的资产不虚增占比）。多币种逐币种算比例，不混加；
     * 分母为 0 时不显示比例。隐私遮罩时金额被遮、比例保留（标题行统一处理）。
     */
    private fun formatCategoryTotalWithShare(
        accounts: List<AssetAccount>,
        allAccounts: List<AssetAccount>,
        isCurrencyEnabled: Boolean,
    ): String {
        val totals = TreeMap<String, Double>()
        val includedTotals = HashMap<String, Double>()
        for (acc in accounts) {
            val symbol = currencySymbolOf(acc)
            totals[symbol] = (totals[symbol] ?: 0.0) + signedAssetValue(acc)
            if (acc.isIncludedInTotal) {
                includedTotals[symbol] = (includedTotals[symbol] ?: 0.0) + signedAssetValue(acc)
            }
        }
        if (totals.isEmpty()) return "0.00"
        val grandTotals = HashMap<String, Double>()
        for (acc in allAccounts) {
            if (acc.isIncludedInTotal) {
                val symbol = currencySymbolOf(acc)
                grandTotals[symbol] = (grandTotals[symbol] ?: 0.0) + signedAssetValue(acc)
            }
        }
        fun shareSuffix(symbol: String): String {
            val denom = grandTotals[symbol] ?: 0.0
            if (denom == 0.0) return ""
            val pct = (includedTotals[symbol] ?: 0.0) / denom * 100
            return String.format(Locale.CHINA, " · %.1f%%", pct)
        }
        if (totals.size == 1 && !isCurrencyEnabled) {
            val (symbol, value) = totals.entries.first()
            return String.format(Locale.CHINA, "%.2f", value) + shareSuffix(symbol)
        }
        return totals.entries.joinToString("  ") { (sym, v) ->
            sym + String.format(Locale.CHINA, "%.2f", v) + shareSuffix(sym)
        }
    }

    /**
     * 资产项占所在分类总额的比例（同币种口径）。负债/负数按带符号金额计算，
     * 在正资产分类中显示负占比（如「占分类 -12.3%」），负债分类中负债项为正占比；
     * 分类同币种总额为 0 时不显示。
     */
    private fun itemShareText(item: AssetAccount, categoryAccounts: List<AssetAccount>): String? {
        val symbol = currencySymbolOf(item)
        var denom = 0.0
        for (acc in categoryAccounts) {
            if (currencySymbolOf(acc) == symbol) denom += signedAssetValue(acc)
        }
        if (denom == 0.0) return null
        val pct = signedAssetValue(item) / denom * 100
        return String.format(Locale.CHINA, "占分类 %.1f%%", pct)
    }

    /**
     * 分类总资产：组内资产按币种分别汇总（多币种不混加）。
     * 负债/分期按负数计，分期取剩余应还，与卡片上显示的金额一致。
     */
    private fun formatCategoryTotal(accounts: List<AssetAccount>, isCurrencyEnabled: Boolean): String {
        val totals = TreeMap<String, Double>()
        for (acc in accounts) {
            val symbol = if (!acc.currencySymbol.isNullOrEmpty()) acc.currencySymbol else "¥"
            val value = if (acc.type == 4) acc.remainingAmount else acc.amount
            val signed = if (acc.type == 1 || acc.type == 4) -value else value
            totals[symbol] = (totals[symbol] ?: 0.0) + signed
        }
        if (totals.isEmpty()) return "0.00"
        // 单币种且未开启币种显示时与卡片保持一致，不带符号；多币种必须带符号区分
        if (totals.size == 1 && !isCurrencyEnabled) {
            return String.format(Locale.CHINA, "%.2f", totals.values.first())
        }
        return formatMultiCurrency(totals)
    }

    private fun formatMultiCurrency(map: Map<String, Double>): String {
        if (map.isEmpty()) return "0.00"
        return map.entries.joinToString("  ") { (sym, v) ->
            sym + String.format(Locale.CHINA, "%.2f", v)
        }
    }

    private fun symbolToCurrencyCode(symbol: String?): String =
        ExchangeRateManager.symbolToCurrencyCode(symbol)
}
