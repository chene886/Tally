package com.example.budgetapp.database;

import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.Ignore;
import androidx.room.Index;
import androidx.room.PrimaryKey;

/**
 * 资产子项：每个资产项下面可建多个子项。
 * source=0 手动维护；source=1 同花顺同步维护（持仓股票与闲置资金），手动不可改。
 * 资产项有子项时，资产项金额 = 子项金额之和（见 AssetSubItemManager.recomputeParent）。
 */
@Entity(tableName = "asset_sub_items", indices = {@Index("assetId")})
public class AssetSubItem {
    public static final int SOURCE_MANUAL = 0;
    public static final int SOURCE_THS = 1;

    @PrimaryKey(autoGenerate = true)
    public int id;

    public int assetId;
    public String name = "";
    public double amount;
    public String note = "";
    public int sortOrder;
    /** 固顶：手动排序时固顶子项排在最前组。 */
    @ColumnInfo(defaultValue = "0")
    public boolean pinned = false;
    public int source = SOURCE_MANUAL;
    /** 同步来源的稳定键（股票代码 / CASH），手动子项为空。 */
    public String sourceKey = "";
    // 卡片颜色与图标，与资产项同口径：0默认 1红色 2绿色 3自定义HEX；svgIcon 为 SVG 代码
    @ColumnInfo(defaultValue = "0")
    public int colorType = 0;
    public String customColorHex = "";
    public String svgIcon = "";
    /** 子项独立币种符号（如 ¥/$/HK$）；空表示继承父资产项币种（旧数据）。 */
    @ColumnInfo(defaultValue = "''")
    public String currencySymbol = "";
    public long createdAt;
    public long updatedAt;

    public AssetSubItem() {
    }

    @Ignore
    public AssetSubItem(int assetId, String name, double amount, String note, int sortOrder, int source) {
        this.assetId = assetId;
        this.name = name != null ? name : "";
        this.amount = amount;
        this.note = note != null ? note : "";
        this.sortOrder = sortOrder;
        this.source = source;
        this.createdAt = System.currentTimeMillis();
        this.updatedAt = this.createdAt;
    }
}
