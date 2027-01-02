package com.example.budgetapp.util;

import android.content.Context;

import com.example.budgetapp.database.AppDatabase;
import com.example.budgetapp.database.AssetAccount;
import com.example.budgetapp.database.RecurringRule;
import com.example.budgetapp.database.Transaction;

import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * 周期记账管理器
 * 负责预生成周期账单和激活到期账单
 */
public class RecurringTransactionManager {

    /**
     * 为指定规则生成时间范围内的所有周期账单
     * @param context 上下文
     * @param rule 周期规则
     * @param viewStartDate 视窗开始日期
     * @param viewEndDate 视窗结束日期
     */
    public static void generateRecurringTransactions(Context context, RecurringRule rule, long viewStartDate, long viewEndDate) {
        AppDatabase db = AppDatabase.getDatabase(context);
        
        // 检查规则是否启用
        if (!rule.isEnabled) {
            return;
        }

        // 获取已存在的账单,避免重复生成
        List<Transaction> existingTransactions = db.transactionDao().getUnsettledTransactionsByRuleSync(rule.id);
        
        // 生成所有需要的周期日期
        List<Long> scheduleDates = calculateScheduleDates(rule, viewStartDate, viewEndDate);
        
        for (long scheduleDate : scheduleDates) {
            // 检查是否已存在
            boolean exists = false;
            for (Transaction t : existingTransactions) {
                if (isSameDay(t.date, scheduleDate)) {
                    exists = true;
                    break;
                }
            }
            
            if (!exists) {
                // 创建新的预生成账单
                Transaction transaction = new Transaction();
                transaction.date = scheduleDate;
                transaction.type = rule.type;
                transaction.category = rule.category;
                transaction.subCategory = rule.subCategory != null ? rule.subCategory : "";
                transaction.amount = rule.amount;
                transaction.currencySymbol = rule.currencySymbol;
                transaction.assetId = rule.assetId;
                transaction.assetSubItemId = rule.assetSubItemId;
                transaction.assetSubItemName = rule.assetSubItemName != null
                        ? rule.assetSubItemName : "";
                
                // 计算生效时间
                transaction.scheduledExecuteTime = calculateExecuteTime(scheduleDate, rule.triggerTime);
                
                // 【修改】备注：如果规则备注为空,自动生成"生效时间 MM-dd HH:mm"格式
                if (rule.note == null || rule.note.trim().isEmpty()) {
                    SimpleDateFormat sdf = new SimpleDateFormat("生效时间 MM-dd HH:mm", Locale.CHINA);
                    transaction.note = sdf.format(new Date(transaction.scheduledExecuteTime));
                } else {
                    transaction.note = rule.note;
                }
                
                transaction.remark = "";
                transaction.isSettled = false; // 未生效
                transaction.recurringRuleId = rule.id;
                
                db.transactionDao().insert(transaction);
            }
        }
    }

    /**
     * 计算指定规则在时间范围内的所有发生日期
     */
    private static List<Long> calculateScheduleDates(RecurringRule rule, long viewStartDate, long viewEndDate) {
        String mode = rule.scheduleMode == null ? "INTERVAL" : rule.scheduleMode;
        if (!"INTERVAL".equals(mode)) {
            return calculateCronLikeDates(rule, mode, viewStartDate, viewEndDate);
        }
        List<Long> dates = new ArrayList<>();
        Calendar calendar = Calendar.getInstance();
        calendar.setTimeInMillis(rule.startDate);
        clearTime(calendar);

        long ruleEndDate = rule.endDate > 0 ? rule.endDate : Long.MAX_VALUE;

        while (calendar.getTimeInMillis() <= Math.min(viewEndDate, ruleEndDate)) {
            long currentDate = calendar.getTimeInMillis();

            if (currentDate >= viewStartDate && currentDate <= viewEndDate) {
                dates.add(currentDate);
            }

            advanceToNextPeriod(calendar, rule.periodUnit,
                    Math.max(1, rule.periodInterval));
        }

        return dates;
    }

    /**
     * cron 式调度逐日匹配（视窗有界，逐日扫描足够）：
     * MONTH_DAYS 每N月指定日（L=月末）；WEEK_DAYS 每N周指定星期（1=周一..7=周日）；
     * YEAR_DATES 每N年指定月日。间隔以开始日期所在月/周/年为锚。
     */
    private static List<Long> calculateCronLikeDates(RecurringRule rule, String mode,
                                                     long viewStartDate, long viewEndDate) {
        List<Long> dates = new ArrayList<>();
        java.util.Set<String> values = new java.util.HashSet<>();
        if (rule.scheduleValues != null) {
            for (String v : rule.scheduleValues.split(",")) {
                if (!v.trim().isEmpty()) values.add(v.trim().toUpperCase(Locale.US));
            }
        }
        if (values.isEmpty()) return dates;
        int interval = Math.max(1, rule.periodInterval);
        Calendar start = Calendar.getInstance();
        start.setTimeInMillis(rule.startDate);
        clearTime(start);
        long ruleEndDate = rule.endDate > 0 ? rule.endDate : Long.MAX_VALUE;
        long from = Math.max(start.getTimeInMillis(), viewStartDate);
        long to = Math.min(viewEndDate, ruleEndDate);
        Calendar cursor = Calendar.getInstance();
        cursor.setTimeInMillis(from);
        clearTime(cursor);
        // 逐日扫描上限约 5 年，防视窗异常死循环
        for (int guard = 0; guard < 366 * 5 && cursor.getTimeInMillis() <= to; guard++) {
            if (matchesCronLike(cursor, start, mode, values, interval)) {
                dates.add(cursor.getTimeInMillis());
            }
            cursor.add(Calendar.DAY_OF_MONTH, 1);
        }
        return dates;
    }

    private static boolean matchesCronLike(Calendar day, Calendar start, String mode,
                                           java.util.Set<String> values, int interval) {
        switch (mode) {
            case "MONTH_DAYS": {
                int months = (day.get(Calendar.YEAR) - start.get(Calendar.YEAR)) * 12
                        + day.get(Calendar.MONTH) - start.get(Calendar.MONTH);
                if (months < 0 || months % interval != 0) return false;
                int dom = day.get(Calendar.DAY_OF_MONTH);
                if (values.contains(String.valueOf(dom))) return true;
                return values.contains("L")
                        && dom == day.getActualMaximum(Calendar.DAY_OF_MONTH);
            }
            case "WEEK_DAYS": {
                int dow = day.get(Calendar.DAY_OF_WEEK); // 1=周日..7=周六
                int iso = dow == Calendar.SUNDAY ? 7 : dow - 1; // 1=周一..7=周日
                if (!values.contains(String.valueOf(iso))) return false;
                long startMonday = mondayOf(start);
                long dayMonday = mondayOf(day);
                long weeks = (dayMonday - startMonday) / (7L * 86400000L);
                return weeks >= 0 && weeks % interval == 0;
            }
            case "YEAR_DATES": {
                int years = day.get(Calendar.YEAR) - start.get(Calendar.YEAR);
                if (years < 0 || years % interval != 0) return false;
                String md = String.format(Locale.US, "%02d-%02d",
                        day.get(Calendar.MONTH) + 1, day.get(Calendar.DAY_OF_MONTH));
                return values.contains(md);
            }
            default:
                return false;
        }
    }

    private static long mondayOf(Calendar cal) {
        Calendar c = (Calendar) cal.clone();
        clearTime(c);
        int dow = c.get(Calendar.DAY_OF_WEEK);
        int iso = dow == Calendar.SUNDAY ? 7 : dow - 1;
        c.add(Calendar.DAY_OF_MONTH, -(iso - 1));
        return c.getTimeInMillis();
    }

    /** 规则下一次发生日期（日历标记/倒计时展示用），无则返回 0。 */
    public static long nextOccurrence(RecurringRule rule, long fromMillis) {
        if (rule == null || !rule.isEnabled) return 0;
        long horizon = fromMillis + 366L * 86400000L;
        List<Long> dates = calculateScheduleDates(rule, fromMillis, horizon);
        return dates.isEmpty() ? 0 : dates.get(0);
    }

    /** 指定日期是否命中规则（日历标记用）。 */
    public static boolean isOccurrenceDate(RecurringRule rule, long dateMillis) {
        if (rule == null || !rule.isEnabled) return false;
        Calendar day = Calendar.getInstance();
        day.setTimeInMillis(dateMillis);
        clearTime(day);
        long start = day.getTimeInMillis();
        return !calculateScheduleDates(rule, start, start + 86399999L).isEmpty();
    }

    /**
     * 根据周期单位前进到下一个周期
     */
    private static void advanceToNextPeriod(Calendar calendar, String periodUnit, int interval) {
        int originalDay = calendar.get(Calendar.DAY_OF_MONTH);
        
        switch (periodUnit) {
            case "DAY":
                calendar.add(Calendar.DAY_OF_MONTH, interval);
                break;
            case "WEEK":
                calendar.add(Calendar.WEEK_OF_YEAR, interval);
                break;
            case "MONTH":
                calendar.add(Calendar.MONTH, interval);
                // 处理跨月时不存在的日期（如31日在小月）
                int maxDay = calendar.getActualMaximum(Calendar.DAY_OF_MONTH);
                if (originalDay > maxDay) {
                    calendar.set(Calendar.DAY_OF_MONTH, maxDay);
                }
                break;
            case "YEAR":
                calendar.add(Calendar.YEAR, interval);
                // 处理闰年2月29日的情况
                if (originalDay == 29 && calendar.get(Calendar.MONTH) == Calendar.FEBRUARY) {
                    int yearMaxDay = calendar.getActualMaximum(Calendar.DAY_OF_MONTH);
                    if (yearMaxDay < 29) {
                        calendar.set(Calendar.DAY_OF_MONTH, yearMaxDay);
                    }
                }
                break;
        }
    }

    /**
     * 计算账单的生效时间戳
     */
    private static long calculateExecuteTime(long dateMillis, String triggerTime) {
        Calendar calendar = Calendar.getInstance();
        calendar.setTimeInMillis(dateMillis);
        
        // 解析触发时间
        String[] parts = triggerTime.split(":");
        int hour = 0;
        int minute = 0;
        
        if (parts.length >= 2) {
            try {
                hour = Integer.parseInt(parts[0]);
                minute = Integer.parseInt(parts[1]);
            } catch (NumberFormatException e) {
                // 使用默认值 00:00
            }
        }
        
        calendar.set(Calendar.HOUR_OF_DAY, hour);
        calendar.set(Calendar.MINUTE, minute);
        calendar.set(Calendar.SECOND, 0);
        calendar.set(Calendar.MILLISECOND, 0);
        
        return calendar.getTimeInMillis();
    }

    /**
     * 激活所有已到期的待生效账单
     */
    public static int activatePendingTransactions(Context context) {
        AppDatabase db = AppDatabase.getDatabase(context);
        long currentTime = System.currentTimeMillis();
        
        List<Transaction> pendingTransactions = db.transactionDao().getPendingActivationTransactionsSync(currentTime);
        int activatedCount = 0;
        
        for (Transaction transaction : pendingTransactions) {
            // 标记为已生效
            transaction.isSettled = true;
            
            // 【修改】删除备注中的"生效时间"四个字,保留时间格式 "MM-dd HH:mm"
            if (transaction.note != null && transaction.note.startsWith("生效时间 ")) {
                // 删除前缀"生效时间 ",保留后面的时间
                transaction.note = transaction.note.substring("生效时间 ".length());
            }
            
            db.transactionDao().update(transaction);
            
            // 更新资产账户余额
            updateAssetBalance(context, transaction);
            
            activatedCount++;
        }
        
        return activatedCount;
    }

    /**
     * 更新资产账户余额
     */
    private static void updateAssetBalance(Context context, Transaction transaction) {
        AppDatabase db = AppDatabase.getDatabase(context);
        
        if (transaction.assetId > 0) {
            AssetAccount asset = db.assetAccountDao().getAssetByIdSync(transaction.assetId);
            if (asset != null) {
                // 子项粒度：金额换算到子项币种并记录 assetAmount，改账/删账精准回滚
                String targetCurrency = asset.currencySymbol;
                if (transaction.assetSubItemId > 0) {
                    for (com.example.budgetapp.database.AssetSubItem sub
                            : db.assetSubItemDao().getByAssetSync(asset.id)) {
                        if (sub.id == transaction.assetSubItemId) {
                            targetCurrency = com.example.budgetapp.database
                                    .AssetSubItemManager.effectiveCurrency(sub, asset);
                            break;
                        }
                    }
                }
                double baseAmt = transaction.amount;
                if (!ExchangeRateManager.isSameCurrency(
                        transaction.currencySymbol, targetCurrency)) {
                    baseAmt = ExchangeRateManager.convertAmountSync(context,
                            transaction.amount, transaction.currencySymbol, targetCurrency);
                    transaction.assetAmount = baseAmt;
                    db.transactionDao().update(transaction);
                }
                double delta = 0.0;
                if (asset.type == 0) {
                    if (transaction.type == 0) delta = -baseAmt;
                    else if (transaction.type == 1) delta = baseAmt;
                } else if (asset.type == 1 || asset.type == 2) {
                    if (transaction.type == 0) delta = baseAmt;
                    else if (transaction.type == 1) delta = -baseAmt;
                }
                com.example.budgetapp.database.AssetSubItemManager
                        .applyDeltaToEndpoint(db, asset, transaction.assetSubItemId, delta);
            }
        }
    }

    /**
     * 清空时间部分,只保留日期
     */
    private static void clearTime(Calendar calendar) {
        calendar.set(Calendar.HOUR_OF_DAY, 0);
        calendar.set(Calendar.MINUTE, 0);
        calendar.set(Calendar.SECOND, 0);
        calendar.set(Calendar.MILLISECOND, 0);
    }

    /**
     * 判断两个时间戳是否在同一天
     */
    private static boolean isSameDay(long time1, long time2) {
        Calendar cal1 = Calendar.getInstance();
        Calendar cal2 = Calendar.getInstance();
        cal1.setTimeInMillis(time1);
        cal2.setTimeInMillis(time2);
        
        return cal1.get(Calendar.YEAR) == cal2.get(Calendar.YEAR) &&
               cal1.get(Calendar.DAY_OF_YEAR) == cal2.get(Calendar.DAY_OF_YEAR);
    }

    /**
     * 展示层适配：周期规则转旧续费展示模型（日历标记/倒计时小组件/预览共用），
     * 自动续费功能已合并进周期记账，不再读旧续费列表。
     */
    private static volatile List<com.example.budgetapp.database.RenewalItem> displayCache =
            new ArrayList<>();

    /** 主线程安全：返回缓存并后台刷新（日历/小组件展示用）。 */
    public static List<com.example.budgetapp.database.RenewalItem> displayItemsCached(Context context) {
        Context appCtx = context.getApplicationContext();
        new Thread(() -> {
            try {
                displayCache = displayItems(appCtx);
            } catch (Throwable ignored) {
            }
        }).start();
        return displayCache;
    }

    public static List<com.example.budgetapp.database.RenewalItem> displayItems(Context context) {
        List<com.example.budgetapp.database.RenewalItem> result = new ArrayList<>();
        AppDatabase db = AppDatabase.getDatabase(context);
        for (RecurringRule rule : db.recurringRuleDao().getEnabledRulesSync()) {
            long next = nextOccurrence(rule, System.currentTimeMillis());
            if (next <= 0) continue;
            Calendar cal = Calendar.getInstance();
            cal.setTimeInMillis(next);
            com.example.budgetapp.database.RenewalItem item =
                    new com.example.budgetapp.database.RenewalItem();
            item.id = "recurring-" + rule.id;
            item.period = "Custom";
            item.year = cal.get(Calendar.YEAR);
            item.month = cal.get(Calendar.MONTH) + 1;
            item.day = cal.get(Calendar.DAY_OF_MONTH);
            item.object = rule.note != null && !rule.note.trim().isEmpty()
                    ? rule.note.trim()
                    : (rule.category != null ? rule.category : "周期记账");
            item.amount = (float) rule.amount;
            if (rule.scheduleMode != null && !"INTERVAL".equals(rule.scheduleMode)) {
                // cron 式规则展示层只标记下一次发生日（精确标记走 isOccurrenceDate）
                item.durationValue = 100000;
                item.durationUnit = "Day";
            } else {
                item.durationValue = Math.max(1, rule.periodInterval);
                item.durationUnit = rule.periodUnit == null ? "Month"
                        : rule.periodUnit.charAt(0) + rule.periodUnit.substring(1).toLowerCase(Locale.US);
            }
            result.add(item);
        }
        return result;
    }

    /**
     * 批量为所有启用的规则生成指定月份的周期账单
     */
    public static void generateMonthlyRecurringTransactions(Context context, int year, int month) {
        AppDatabase db = AppDatabase.getDatabase(context);
        List<RecurringRule> rules = db.recurringRuleDao().getEnabledRulesSync();
        
        // 计算月份的开始和结束时间
        Calendar calendar = Calendar.getInstance();
        calendar.set(year, month, 1, 0, 0, 0);
        calendar.set(Calendar.MILLISECOND, 0);
        long startDate = calendar.getTimeInMillis();
        
        calendar.set(Calendar.DAY_OF_MONTH, calendar.getActualMaximum(Calendar.DAY_OF_MONTH));
        calendar.set(Calendar.HOUR_OF_DAY, 23);
        calendar.set(Calendar.MINUTE, 59);
        calendar.set(Calendar.SECOND, 59);
        long endDate = calendar.getTimeInMillis();
        
        // 为每个规则生成账单
        for (RecurringRule rule : rules) {
            generateRecurringTransactions(context, rule, startDate, endDate);
        }
    }
}
