package com.example.budgetapp.database;

import java.util.List;

/**
 * 资产子项金额口径：
 * - 资产项有子项时，资产项金额 = 子项金额之和，子项增删改/同步后自动重算父项，
 *   分类总额、总资产与占比随父项金额自动跟随。
 * - 无子项时沿用资产项手动金额；删光子项后保留最后汇总金额作为手动金额。
 * 调用方需在后台线程执行（Room 同步查询）。
 */
public final class AssetSubItemManager {

    private AssetSubItemManager() {
    }

    /** 有子项则把父资产金额重算为子项之和；无子项不改动。返回是否有子项。 */
    public static boolean recomputeParent(AppDatabase db, int assetId) {
        if (assetId == 0) return false;
        int count = db.assetSubItemDao().countByAsset(assetId);
        if (count == 0) return false;
        AssetAccount parent = db.assetAccountDao().getAssetByIdSync(assetId);
        if (parent == null) return true;
        parent.amount = db.assetSubItemDao().sumByAsset(assetId);
        parent.updateTime = System.currentTimeMillis();
        db.assetAccountDao().update(parent);
        return true;
    }

    public static void addManual(AppDatabase db, int assetId, String name, double amount, String note) {
        addManual(db, assetId, name, amount, note, 0, "", "");
    }

    public static void addManual(AppDatabase db, int assetId, String name, double amount, String note,
                                 int colorType, String customColorHex, String svgIcon) {
        List<AssetSubItem> existing = db.assetSubItemDao().getByAssetSync(assetId);
        int order = existing.isEmpty() ? 0 : existing.get(existing.size() - 1).sortOrder + 1;
        AssetSubItem item = new AssetSubItem(
                assetId, name, amount, note, order, AssetSubItem.SOURCE_MANUAL);
        item.colorType = colorType;
        item.customColorHex = customColorHex != null ? customColorHex : "";
        item.svgIcon = svgIcon != null ? svgIcon : "";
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
