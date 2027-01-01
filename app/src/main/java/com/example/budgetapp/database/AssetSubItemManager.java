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
}
