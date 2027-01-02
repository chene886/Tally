package com.example.budgetapp.database;

import android.content.Context;

import com.example.budgetapp.util.ExchangeRateManager;

import java.util.List;

/**
 * 资产子项金额口径：
 * - 每个子项有独立币种；资产项有子项时，资产项币种切换为设置里的默认货币，
 *   资产项金额 = 各子项按汇率换算到默认货币后之和，子项增删改/同步后自动重算，
 *   分类总额、总资产与占比随父项金额自动跟随。
 * - 汇率优先实时缓存，无缓存用内置参考汇率（ExchangeRateManager 既有降级），
 *   不静默 1:1；子项币种为空（旧数据）按父项原币种计。
 * - 无子项时沿用资产项手动金额；删光子项后保留最后汇总金额作为手动金额。
 * 调用方需在后台线程执行（Room 同步查询）。
 */
public final class AssetSubItemManager {

    private AssetSubItemManager() {
    }

    /** 设置里选择的默认货币符号。 */
    public static String defaultCurrencySymbol() {
        Context ctx = AppDatabase.getAppContext();
        if (ctx == null) return "¥";
        String s = ctx.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
                .getString("default_currency_symbol", "¥");
        return s == null || s.isEmpty() ? "¥" : s;
    }

    /** 子项有效币种：自身币种优先，空则继承父项币种，再空为默认货币。 */
    public static String effectiveCurrency(AssetSubItem sub, AssetAccount parent) {
        if (sub != null && sub.currencySymbol != null && !sub.currencySymbol.trim().isEmpty()) {
            return sub.currencySymbol.trim();
        }
        if (parent != null && parent.currencySymbol != null && !parent.currencySymbol.trim().isEmpty()) {
            return parent.currencySymbol.trim();
        }
        return defaultCurrencySymbol();
    }

    /** 子项金额换算到默认货币（父项汇总口径）。 */
    public static double convertedToDefault(AssetSubItem sub, AssetAccount parent) {
        String from = effectiveCurrency(sub, parent);
        String to = defaultCurrencySymbol();
        if (ExchangeRateManager.isSameCurrency(from, to)) return sub.amount;
        return ExchangeRateManager.convertAmountSync(AppDatabase.getAppContext(), sub.amount, from, to);
    }

    /** 有子项则父项币种切默认货币、金额重算为子项换算之和；无子项不改动。 */
    public static boolean recomputeParent(AppDatabase db, int assetId) {
        if (assetId == 0) return false;
        List<AssetSubItem> subs = db.assetSubItemDao().getByAssetSync(assetId);
        if (subs.isEmpty()) return false;
        AssetAccount parent = db.assetAccountDao().getAssetByIdSync(assetId);
        if (parent == null) return true;
        double sum = 0.0;
        for (AssetSubItem sub : subs) sum += convertedToDefault(sub, parent);
        parent.amount = Math.round(sum * 100.0) / 100.0;
        parent.currencySymbol = defaultCurrencySymbol();
        parent.updateTime = System.currentTimeMillis();
        db.assetAccountDao().update(parent);
        return true;
    }

    /** 默认货币变更后重算全部有子项的父项（设置页切换默认货币时调用，后台线程）。 */
    public static void recomputeAllParents(AppDatabase db) {
        java.util.Set<Integer> ids = new java.util.HashSet<>();
        for (AssetSubItem sub : db.assetSubItemDao().getAllSync()) ids.add(sub.assetId);
        for (int id : ids) recomputeParent(db, id);
    }

    public static void addManual(AppDatabase db, int assetId, String name, double amount, String note) {
        addManual(db, assetId, name, amount, note, 0, "", "");
    }

    public static void addManual(AppDatabase db, int assetId, String name, double amount, String note,
                                 int colorType, String customColorHex, String svgIcon) {
        addManual(db, assetId, name, amount, note, colorType, customColorHex, svgIcon, "");
    }

    public static void addManual(AppDatabase db, int assetId, String name, double amount, String note,
                                 int colorType, String customColorHex, String svgIcon,
                                 String currencySymbol) {
        List<AssetSubItem> existing = db.assetSubItemDao().getByAssetSync(assetId);
        int order = existing.isEmpty() ? 0 : existing.get(existing.size() - 1).sortOrder + 1;
        AssetSubItem item = new AssetSubItem(
                assetId, name, amount, note, order, AssetSubItem.SOURCE_MANUAL);
        item.colorType = colorType;
        item.customColorHex = customColorHex != null ? customColorHex : "";
        item.svgIcon = svgIcon != null ? svgIcon : "";
        item.currencySymbol = currencySymbol != null ? currencySymbol : "";
        db.assetSubItemDao().insert(item);
        recomputeParent(db, assetId);
    }

    public static void updateManual(AppDatabase db, AssetSubItem item) {
        item.updatedAt = System.currentTimeMillis();
        db.assetSubItemDao().update(item);
        recomputeParent(db, item.assetId);
    }

    public static void delete(AppDatabase db, AssetSubItem item) {
        int assetId = item.assetId;
        db.assetSubItemDao().delete(item);
        // 删光子项时 recomputeParent 不改金额，保留最后汇总作为手动金额
        recomputeParent(db, assetId);
    }

    /**
     * 无子项粒度入口（报销、自动续费、负债/借出对方账户、自动/AI 记账等）的
     * 金额增减兜底：无子项直接改父项；有子项落到手动「未分配」子项
     * （不存在则创建），保证父项金额始终等于子项之和，不静默不一致。
     * 用户可在资产页把未分配子项改名/转移到具体子项。
     */
    public static void applyDelta(AppDatabase db, AssetAccount asset, double delta) {
        if (asset == null || Math.abs(delta) < 0.0000001) return;
        List<AssetSubItem> subs = db.assetSubItemDao().getByAssetSync(asset.id);
        if (subs.isEmpty()) {
            asset.amount += delta;
            asset.updateTime = System.currentTimeMillis();
            db.assetAccountDao().update(asset);
            return;
        }
        AssetSubItem unalloc = null;
        int maxSort = -1;
        for (AssetSubItem sub : subs) {
            maxSort = Math.max(maxSort, sub.sortOrder);
            if (sub.source == AssetSubItem.SOURCE_MANUAL
                    && "UNALLOCATED".equals(sub.sourceKey)) {
                unalloc = sub;
            }
        }
        long now = System.currentTimeMillis();
        if (unalloc == null) {
            unalloc = new AssetSubItem();
            unalloc.assetId = asset.id;
            unalloc.name = "未分配";
            unalloc.amount = delta;
            unalloc.note = "由未选子项的金额变动自动生成，可改名或转移到具体子项";
            unalloc.sortOrder = maxSort + 1;
            unalloc.source = AssetSubItem.SOURCE_MANUAL;
            unalloc.sourceKey = "UNALLOCATED";
            unalloc.currencySymbol = defaultCurrencySymbol();
            unalloc.createdAt = now;
            unalloc.updatedAt = now;
            db.assetSubItemDao().insert(unalloc);
        } else {
            unalloc.amount += delta;
            unalloc.updatedAt = now;
            db.assetSubItemDao().update(unalloc);
        }
        recomputeParent(db, asset.id);
        AssetAccount refreshed = db.assetAccountDao().getAssetByIdSync(asset.id);
        if (refreshed != null) asset.amount = refreshed.amount;
    }

    /** 指定子项端点的增减（账单撤回等已知子项时）；子项已删则不动父项。 */
    public static void applyDeltaToEndpoint(AppDatabase db, AssetAccount asset,
                                            int subItemId, double delta) {
        if (asset == null) return;
        if (subItemId > 0) {
            for (AssetSubItem sub : db.assetSubItemDao().getByAssetSync(asset.id)) {
                if (sub.id == subItemId) {
                    // 行情绑定/同花顺同步子项金额由外部维护，增减落未分配子项保汇总
                    if (sub.source != AssetSubItem.SOURCE_MANUAL) {
                        applyDelta(db, asset, delta);
                        return;
                    }
                    sub.amount += delta;
                    sub.updatedAt = System.currentTimeMillis();
                    db.assetSubItemDao().update(sub);
                    recomputeParent(db, asset.id);
                    AssetAccount refreshed = db.assetAccountDao().getAssetByIdSync(asset.id);
                    if (refreshed != null) asset.amount = refreshed.amount;
                    return;
                }
            }
            return;
        }
        applyDelta(db, asset, delta);
    }
}
