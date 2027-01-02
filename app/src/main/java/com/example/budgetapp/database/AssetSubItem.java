package com.example.budgetapp.database;

import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.Ignore;
import androidx.room.Index;
import androidx.room.PrimaryKey;

/**
 * 资产子项：每个资产项下面可建多个子项。
 * source=0 手动维护；source=1 同花顺同步维护（持仓股票与闲置资金），手动不可改；
 * source=2 行情绑定（代码+份额，金额=份额×价格自动浮动，金额锁定不可手改）。
 * 资产项有子项时，资产项金额 = 子项金额之和（见 AssetSubItemManager.recomputeParent）。
 */
@Entity(tableName = "asset_sub_items", indices = {@Index("assetId")})
public class AssetSubItem {
    public static final int SOURCE_MANUAL = 0;
    public static final int SOURCE_THS = 1;
    public static final int SOURCE_QUOTE = 2;

    /** 行情绑定类型：0 无 / 1 场内股票ETF / 2 场外基金 / 3 银行理财净值 / 4 年化计提估算。 */
    public static final int QUOTE_NONE = 0;
    public static final int QUOTE_EXCHANGE = 1;
    public static final int QUOTE_OTC_FUND = 2;
    public static final int QUOTE_BANK_NAV = 3;
    public static final int QUOTE_ACCRUAL = 4;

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
    // ---- 行情绑定（source=SOURCE_QUOTE 时有效，金额=份额×最新价自动浮动）----
    @ColumnInfo(defaultValue = "0")
    public int quoteType = QUOTE_NONE;
    /** 市场：sh/sz/bj/hk/us/otc/bank，空为未绑定。 */
    @ColumnInfo(defaultValue = "''")
    public String quoteMarket = "";
    /** 绑定代码：场内如 510300/00700/AAPL，场外基金 6 位，银行理财如 120091A。 */
    @ColumnInfo(defaultValue = "''")
    public String quoteCode = "";
    /** 持有份额（支持小数）。 */
    @ColumnInfo(defaultValue = "0")
    public double quoteShares = 0;
    /** 成本价（可选，0 表示未填，用于持仓盈亏展示）。 */
    @ColumnInfo(defaultValue = "0")
    public double quoteCostPrice = 0;
    /** 最新价/最新净值（年化计提时为估算净值系数）。 */
    @ColumnInfo(defaultValue = "0")
    public double quoteLastPrice = 0;
    /** 昨收/上一净值，算今日涨跌。 */
    @ColumnInfo(defaultValue = "0")
    public double quotePrevClose = 0;
    /** 行情时间（场外为净值日期零点，年化计提为计算时间）。 */
    @ColumnInfo(defaultValue = "0")
    public long quoteTime = 0;
    /** 年化计提：本金。 */
    @ColumnInfo(defaultValue = "0")
    public double quotePrincipal = 0;
    /** 年化计提：预期年化（如 0.021 表示 2.1%）。 */
    @ColumnInfo(defaultValue = "0")
    public double quoteAnnualRate = 0;
    /** 年化计提：起息时间。 */
    @ColumnInfo(defaultValue = "0")
    public long quoteAccrualStart = 0;
    public long createdAt;
    public long updatedAt;

    public boolean isQuoteBound() {
        return source == SOURCE_QUOTE && quoteType != QUOTE_NONE;
    }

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
