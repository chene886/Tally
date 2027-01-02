package com.example.budgetapp.securities;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.util.Base64;

import com.example.budgetapp.database.AppDatabase;
import com.example.budgetapp.database.AssetAccount;
import com.example.budgetapp.database.AssetSubItem;
import com.example.budgetapp.database.AssetSubItemManager;
import com.example.budgetapp.util.LocalOnlyModeManager;
import com.example.budgetapp.util.SecurePrefsHelper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 同花顺投资账本官方 MCP 证券账户同步（只读）。
 *
 * 授权走 OAuth 2.1 授权码 + PKCE，动态注册公开客户端，回调 budgetapp://oauth
 * （已实测服务端接受自定义 scheme redirect）。Access/Refresh Token 用
 * SecurePrefsHelper（Android Keystore AES-256-GCM）加密存储，绝不明文；
 * 备份导出会自动跳过 ENC_V1: 密文，Token 不会进备份包。
 *
 * 同步通过极简 JSON-RPC over HTTP 调用 MCP：initialize → promptAccountSelection
 * 拿账户列表 → 逐账户 queryStockPosition/queryFundAccount 解析总资产与持仓，
 * 今日涨跌缺失时 queryDayProfitSummary 补充。
 * 解析不到总资产时报错并保留旧金额，绝不清零、绝不编造。
 */
public final class ThsSecuritiesSync {

    public static final String MCP_URL = "https://tzzb.10jqka.com.cn/mcp";
    private static final String AUTHORIZE_URL = "https://tzzb.10jqka.com.cn/oauth2/authorize";
    private static final String TOKEN_URL = "https://tzzb.10jqka.com.cn/oauth2/token";
    private static final String REGISTER_URL = "https://tzzb.10jqka.com.cn/oauth2/register";
    private static final String REVOKE_URL = "https://tzzb.10jqka.com.cn/oauth2/revoke";
    public static final String REDIRECT_URI = "budgetapp://oauth";
    private static final String SCOPE = "tools.read";

    private static final String PREFS = "app_prefs";
    private static final String K_CLIENT_ID = "ths_mcp_client_id";
    private static final String K_ACCESS = "ths_mcp_access_token";
    private static final String K_REFRESH = "ths_mcp_refresh_token";
    private static final String K_EXPIRY = "ths_mcp_token_expiry";
    private static final String K_VERIFIER = "ths_mcp_code_verifier";
    private static final String K_STATE = "ths_mcp_oauth_state";
    private static final String K_BOUND_ASSET = "ths_mcp_bound_asset_id";
    private static final String K_LAST_SYNC = "ths_mcp_last_sync";
    private static final String K_TODAY_PROFIT = "ths_mcp_today_profit";
    private static final String K_TODAY_PCT = "ths_mcp_today_profit_pct";
    private static final String K_LAST_ERROR = "ths_mcp_last_error";
    private static final String K_DIAGNOSTIC = "ths_mcp_last_diagnostic";
    private static final String K_ACCOUNTS_CACHE = "ths_mcp_accounts_cache";
    private static final String K_ACCOUNT_BINDINGS = "ths_mcp_account_bindings";
    private static final long AUTO_SYNC_THROTTLE_MS = 10 * 60 * 1000L;

    private static final ExecutorService EXEC = Executors.newSingleThreadExecutor();
    private static volatile long lastAutoAttempt = 0L;

    private ThsSecuritiesSync() {}

    public interface Callback {
        void onResult(boolean ok, String message);
    }

    public static final class Snapshot {
        public double totalAsset;
        public Double todayProfit;
        public Double todayProfitPct;
        public Double cash;
        public List<AccountSnapshot> accounts = new ArrayList<>();
    }

    public static final class AccountSnapshot {
        public String key;
        public String name;
        public double totalAsset;
        public Double cash;
        public Double todayProfit;
        public List<Position> positions = new ArrayList<>();
    }

    public static final class Position {
        public String name;
        public String code;
        public Double quantity;
        public Double price;
        public Double marketValue;
        public Double todayProfit;
        public Double todayPct;
        public Double profit;
        public Double costPrice;
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static boolean isConnected(Context ctx) {
        return !SecurePrefsHelper.getSecret(prefs(ctx), K_ACCESS).isEmpty()
                || !SecurePrefsHelper.getSecret(prefs(ctx), K_REFRESH).isEmpty();
    }

    public static long lastSyncTime(Context ctx) {
        return prefs(ctx).getLong(K_LAST_SYNC, 0L);
    }

    public static String lastError(Context ctx) {
        return prefs(ctx).getString(K_LAST_ERROR, "");
    }

    /** 持仓明细本地缓存 JSON（随同步更新，离线可看；结构见 cacheAccounts）。 */
    public static String cachedAccountsJson(Context ctx) {
        return prefs(ctx).getString(K_ACCOUNTS_CACHE, "");
    }

    /** 同步失败时的诊断信息（工具列表 + 响应结构骨架，数值已打码），成功后清空。 */
    public static String lastDiagnostic(Context ctx) {
        return prefs(ctx).getString(K_DIAGNOSTIC, "");
    }

    public static int boundAssetId(Context ctx) {
        return prefs(ctx).getInt(K_BOUND_ASSET, 0);
    }

    public static void setBoundAssetId(Context ctx, int id) {
        prefs(ctx).edit().putInt(K_BOUND_ASSET, id).apply();
    }

    public static Double todayProfit(Context ctx) {
        SharedPreferences p = prefs(ctx);
        return p.contains(K_TODAY_PROFIT)
                ? Double.longBitsToDouble(p.getLong(K_TODAY_PROFIT, 0L)) : null;
    }

    public static Double todayProfitPct(Context ctx) {
        SharedPreferences p = prefs(ctx);
        return p.contains(K_TODAY_PCT)
                ? Double.longBitsToDouble(p.getLong(K_TODAY_PCT, 0L)) : null;
    }

    // ---------- OAuth ----------

    /** 打开系统浏览器去同花顺授权页；未注册客户端时先动态注册。 */
    public static void startConnect(Activity activity, Callback cb) {
        Context app = activity.getApplicationContext();
        EXEC.execute(() -> {
            try {
                String clientId = ensureClientId(app);
                String verifier = randomUrlSafe(48);
                String state = randomUrlSafe(24);
                SharedPreferences p = prefs(app);
                SecurePrefsHelper.putSecret(p.edit(), K_VERIFIER, verifier).apply();
                p.edit().putString(K_STATE, state).apply();
                String challenge = base64Url(MessageDigest.getInstance("SHA-256")
                        .digest(verifier.getBytes(StandardCharsets.US_ASCII)));
                String url = AUTHORIZE_URL
                        + "?response_type=code"
                        + "&client_id=" + enc(clientId)
                        + "&redirect_uri=" + enc(REDIRECT_URI)
                        + "&scope=" + enc(SCOPE)
                        + "&state=" + enc(state)
                        + "&code_challenge=" + enc(challenge)
                        + "&code_challenge_method=S256"
                        + "&resource=" + enc(MCP_URL);
                activity.runOnUiThread(() -> {
                    try {
                        activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
                    } catch (Exception e) {
                        cb.onResult(false, "无法打开浏览器：" + e.getMessage());
                    }
                });
            } catch (Exception e) {
                cb.onResult(false, "准备授权失败：" + msg(e));
            }
        });
    }

    /** 处理 budgetapp://oauth?code=... 回调，换 Token 后立即同步一次。 */
    public static void handleRedirect(Context ctx, Uri uri, Callback cb) {
        Context app = ctx.getApplicationContext();
        EXEC.execute(() -> {
            try {
                String error = uri.getQueryParameter("error");
                if (error != null) throw new Exception("授权被拒绝：" + error);
                String code = uri.getQueryParameter("code");
                String state = uri.getQueryParameter("state");
                SharedPreferences p = prefs(app);
                if (code == null || code.isEmpty()) throw new Exception("回调缺少授权码");
                if (state == null || !state.equals(p.getString(K_STATE, ""))) {
                    throw new Exception("state 校验失败，已中止");
                }
                String verifier = SecurePrefsHelper.getSecret(p, K_VERIFIER);
                String body = "grant_type=authorization_code"
                        + "&code=" + enc(code)
                        + "&redirect_uri=" + enc(REDIRECT_URI)
                        + "&client_id=" + enc(ensureClientId(app))
                        + "&code_verifier=" + enc(verifier)
                        + "&resource=" + enc(MCP_URL);
                JSONObject token = postForm(TOKEN_URL, body);
                saveTokens(app, token);
                p.edit().remove(K_STATE).apply();
                SecurePrefsHelper.putSecret(p.edit(), K_VERIFIER, "").apply();
                syncInternal(app);
                cb.onResult(true, "已连接并完成首次同步");
            } catch (Exception e) {
                setError(app, msg(e));
                cb.onResult(false, msg(e));
            }
        });
    }

    public static void disconnect(Context ctx, Callback cb) {
        Context app = ctx.getApplicationContext();
        EXEC.execute(() -> {
            try {
                String refresh = SecurePrefsHelper.getSecret(prefs(app), K_REFRESH);
                if (!refresh.isEmpty()) {
                    try {
                        postForm(REVOKE_URL, "token=" + enc(refresh)
                                + "&client_id=" + enc(prefs(app).getString(K_CLIENT_ID, "")));
                    } catch (Exception ignored) {
                        // 撤销失败不阻塞本地断开
                    }
                }
            } finally {
                SharedPreferences p = prefs(app);
                SecurePrefsHelper.putSecret(p.edit(), K_ACCESS, "").apply();
                SecurePrefsHelper.putSecret(p.edit(), K_REFRESH, "").apply();
                p.edit().remove(K_EXPIRY).remove(K_LAST_ERROR).remove(K_DIAGNOSTIC).apply();
                cb.onResult(true, "已断开连接");
            }
        });
    }

    private static String ensureClientId(Context ctx) throws Exception {
        SharedPreferences p = prefs(ctx);
        String existing = p.getString(K_CLIENT_ID, "");
        if (existing != null && !existing.isEmpty()) return existing;
        JSONObject req = new JSONObject();
        req.put("client_name", "Tally");
        req.put("redirect_uris", new JSONArray().put(REDIRECT_URI));
        req.put("grant_types", new JSONArray().put("authorization_code").put("refresh_token"));
        req.put("response_types", new JSONArray().put("code"));
        req.put("token_endpoint_auth_method", "none");
        JSONObject resp = postJson(REGISTER_URL, req.toString(), null, null);
        String clientId = resp.optString("client_id", "");
        if (clientId.isEmpty()) throw new Exception("动态注册客户端失败");
        p.edit().putString(K_CLIENT_ID, clientId).apply();
        return clientId;
    }

    private static void saveTokens(Context ctx, JSONObject token) throws Exception {
        String access = token.optString("access_token", "");
        if (access.isEmpty()) throw new Exception("授权响应缺少 access_token");
        SharedPreferences p = prefs(ctx);
        SecurePrefsHelper.putSecret(p.edit(), K_ACCESS, access).apply();
        String refresh = token.optString("refresh_token", "");
        if (!refresh.isEmpty()) {
            SecurePrefsHelper.putSecret(p.edit(), K_REFRESH, refresh).apply();
        }
        long expiresIn = token.optLong("expires_in", 3600L);
        p.edit().putLong(K_EXPIRY, System.currentTimeMillis() + expiresIn * 1000L).apply();
    }

    private static String validAccessToken(Context ctx) throws Exception {
        SharedPreferences p = prefs(ctx);
        long expiry = p.getLong(K_EXPIRY, 0L);
        String access = SecurePrefsHelper.getSecret(p, K_ACCESS);
        if (!access.isEmpty() && System.currentTimeMillis() < expiry - 60_000L) return access;
        String refresh = SecurePrefsHelper.getSecret(p, K_REFRESH);
        if (refresh.isEmpty()) throw new Exception("未连接同花顺投资账本");
        String body = "grant_type=refresh_token"
                + "&refresh_token=" + enc(refresh)
                + "&client_id=" + enc(ensureClientId(ctx))
                + "&resource=" + enc(MCP_URL);
        JSONObject token = postForm(TOKEN_URL, body);
        saveTokens(ctx, token);
        return SecurePrefsHelper.getSecret(p, K_ACCESS);
    }

    // ---------- 同步 ----------

    public static void syncNow(Context ctx, Callback cb) {
        Context app = ctx.getApplicationContext();
        EXEC.execute(() -> {
            try {
                Snapshot s = syncInternal(app);
                cb.onResult(true, String.format(Locale.CHINA, "同步成功，总资产 ¥%.2f", s.totalAsset));
            } catch (Exception e) {
                setError(app, msg(e));
                cb.onResult(false, msg(e));
            }
        });
    }

    /** 打开资产页时自动同步（节流 10 分钟，纯本地模式下不联网）。 */
    public static void maybeAutoSync(Context ctx) {
        if (LocalOnlyModeManager.isEnabled(ctx)) return;
        if (!isConnected(ctx)) return;
        long now = System.currentTimeMillis();
        if (now - lastAutoAttempt < AUTO_SYNC_THROTTLE_MS) return;
        if (now - lastSyncTime(ctx) < AUTO_SYNC_THROTTLE_MS) return;
        lastAutoAttempt = now;
        syncNow(ctx, (ok, message) -> { /* 自动同步失败静默保留旧金额，错误记在设置页 */ });
    }

    /** promptAccountSelection 返回的一个账户引用。 */
    private static final class AccountRef {
        String group;      // fund_key / rzrq_fund_key / manual_id / fund_id / cust_id
        String id;
        String name;
        String param;
    }

    /**
     * 正规调用流程（2027-01-01 用户诊断实测确认）：
     * 1) promptAccountSelection(scope="") 拿账户列表（fund_key 等五组）；
     * 2) 股票账户把账户 param（失败再试 id）作为 fundKey/rzrqFundKey/manualId
     *    调 queryStockPosition；基金账户 fund_id→fundId、cust_id→custId
     *    调 queryFundAccount；每个账户单独调用、单独绑定资产项；
     * 3) 今日涨跌缺失时用 queryDayProfitSummary(date=今天) 补。
     * 不再遍历全部工具空参试探。诊断只记录实际调用与响应骨架（数值打码）。
     */
    private static Snapshot syncInternal(Context ctx) throws Exception {
        String access = validAccessToken(ctx);
        McpSession session = new McpSession(access);
        session.initialize();
        StringBuilder diag = new StringBuilder();
        try {
            JSONArray tools = session.listTools();
            diag.append("tools/list 共 ").append(tools.length()).append(" 个工具: ");
            for (int i = 0; i < tools.length(); i++) {
                JSONObject t = tools.optJSONObject(i);
                if (t != null) diag.append(t.optString("name")).append(" ");
            }
            diag.append("\n");
        } catch (Exception e) {
            diag.append("tools/list 失败（继续按已知工具名调用）: ").append(msg(e)).append("\n");
        }

        // 1) 账户列表
        List<AccountRef> refs;
        try {
            JSONObject args = new JSONObject().put("scope", "");
            JSONObject result = session.callTool("promptAccountSelection", args);
            diagCall(diag, "promptAccountSelection", "scope=\"\"", result);
            String err = toolErrorText(result);
            if (err != null) throw new Exception(err);
            refs = parseAccountRefs(result);
        } catch (Exception e) {
            saveDiagnostic(ctx, diag.toString());
            throw new Exception("获取投资账本账户列表失败：" + msg(e)
                    + "。诊断信息已生成，可在设置页复制发回定位");
        }
        if (refs.isEmpty()) {
            saveDiagnostic(ctx, diag.toString());
            throw new Exception("投资账本未返回任何账户，请确认已在同花顺投资账本同步券商账户；"
                    + "诊断信息已生成，可在设置页复制发回定位");
        }
        diag.append("账户列表: ");
        for (AccountRef r : refs) diag.append(r.group).append("×1 ");
        diag.append("\n");

        // 2) 逐账户查询
        Snapshot snap = new Snapshot();
        List<String> failures = new ArrayList<>();
        for (AccountRef ref : refs) {
            try {
                AccountSnapshot account = queryAccount(session, ref, diag);
                if (account == null) {
                    failures.add(refLabel(ref) + "：响应未解析出总资产");
                } else {
                    snap.accounts.add(account);
                }
            } catch (Exception e) {
                failures.add(refLabel(ref) + "：" + abbreviate(msg(e), 120));
            }
        }
        if (snap.accounts.isEmpty()) {
            saveDiagnostic(ctx, diag.toString());
            throw new Exception("已获取 " + refs.size() + " 个账户但全部同步失败："
                    + String.join("；", failures)
                    + "。诊断信息已生成，可在设置页复制发回定位");
        }

        // 3) 今日涨跌补充（股票账户缺失时）
        fillTodayProfit(session, refs, snap, diag);

        double total = 0;
        Double todaySum = null;
        boolean anyPositions = false;
        for (AccountSnapshot a : snap.accounts) {
            total += a.totalAsset;
            if (a.todayProfit != null) {
                todaySum = (todaySum != null ? todaySum : 0) + a.todayProfit;
            }
            if (!a.positions.isEmpty()) anyPositions = true;
        }
        snap.totalAsset = total;
        snap.todayProfit = todaySum;
        if (todaySum != null && total - todaySum > 0) {
            snap.todayProfitPct = todaySum / (total - todaySum) * 100.0;
        }

        if (failures.isEmpty() && anyPositions) {
            prefs(ctx).edit().remove(K_DIAGNOSTIC).apply();
        } else {
            if (!anyPositions) diag.append("\n注意：已解析总资产，但未找到持仓明细。\n");
            if (!failures.isEmpty()) {
                diag.append("\n部分账户失败: ").append(String.join("；", failures)).append("\n");
            }
            saveDiagnostic(ctx, diag.toString());
        }
        writeToBoundAsset(ctx, snap);
        if (!failures.isEmpty()) {
            setError(ctx, "部分账户同步失败：" + String.join("；", failures));
        }
        return snap;
    }

    private static String refLabel(AccountRef ref) {
        return ref.name != null && !ref.name.isEmpty() ? ref.name : ref.group;
    }

    private static void diagCall(StringBuilder diag, String tool, String argsDesc,
                                 JSONObject result) {
        diag.append("\n调用工具: ").append(tool).append(" 参数: ").append(argsDesc)
                .append("\n响应骨架: ").append(skeleton(result, 0)).append("\n");
        String err = toolErrorText(result);
        if (err != null) diag.append("工具错误: ").append(abbreviate(err, 200)).append("\n");
    }

    /**
     * 工具级错误文本：isError、或 content JSON 里的 error_code/error_msg，
     * 无错误返回 null。message 字段（基金空结果提示）不当错误。
     */
    private static String toolErrorText(JSONObject result) {
        if (result == null) return "无响应";
        List<Object> roots = new ArrayList<>();
        List<String> texts = new ArrayList<>();
        collectRoots(result, roots, texts, 0);
        for (Object root : roots) {
            if (root instanceof JSONObject) {
                JSONObject obj = (JSONObject) root;
                String code = obj.optString("error_code", "");
                String errMsg = obj.optString("error_msg", "");
                if (!errMsg.isEmpty() && !"0".equals(code)) {
                    return errMsg + (code.isEmpty() ? "" : "（error_code=" + code + "）");
                }
            }
        }
        if (result.optBoolean("isError", false)) {
            String text = extractContentText(result);
            return text.isEmpty() ? "工具返回 isError" : text;
        }
        return null;
    }

    /** 解析 promptAccountSelection：{fund_key:[{id,name,param,lastSyncTime}], ...} */
    private static List<AccountRef> parseAccountRefs(JSONObject result) {
        String[] groups = {"fund_key", "rzrq_fund_key", "manual_id", "fund_id", "cust_id"};
        List<AccountRef> refs = new ArrayList<>();
        List<Object> roots = new ArrayList<>();
        List<String> texts = new ArrayList<>();
        collectRoots(result, roots, texts, 0);
        for (Object root : roots) {
            if (!(root instanceof JSONObject)) continue;
            JSONObject obj = (JSONObject) root;
            boolean hasGroup = false;
            for (String g : groups) if (obj.has(g)) { hasGroup = true; break; }
            if (!hasGroup) continue;
            for (String group : groups) {
                JSONArray arr = obj.optJSONArray(group);
                if (arr == null) continue;
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject item = arr.optJSONObject(i);
                    if (item == null) continue;
                    AccountRef ref = new AccountRef();
                    ref.group = group;
                    ref.id = item.optString("id", "");
                    ref.name = item.optString("name", "");
                    ref.param = item.optString("param", "");
                    if (ref.id.isEmpty() && ref.param.isEmpty()) continue;
                    refs.add(ref);
                }
            }
            if (!refs.isEmpty()) break;
        }
        return refs;
    }

    /** 单账户查询：先用 param 作为账户参数，失败/解析不到再用 id 重试。 */
    private static AccountSnapshot queryAccount(McpSession session, AccountRef ref,
                                                StringBuilder diag) throws Exception {
        boolean isFund = "fund_id".equals(ref.group) || "cust_id".equals(ref.group);
        String tool = isFund ? "queryFundAccount" : "queryStockPosition";
        List<String[]> attempts = new ArrayList<>(); // {字段名, 值}
        if (ref.param != null && !ref.param.isEmpty()) attempts.add(new String[]{"param", ref.param});
        if (ref.id != null && !ref.id.isEmpty() && !ref.id.equals(ref.param)) {
            attempts.add(new String[]{"id", ref.id});
        }
        Exception lastError = null;
        for (String[] attempt : attempts) {
            JSONObject args = new JSONObject();
            if (isFund) {
                args.put("fundId", "fund_id".equals(ref.group) ? attempt[1] : "");
                args.put("custId", "cust_id".equals(ref.group) ? attempt[1] : "");
            } else {
                args.put("fundKey", "fund_key".equals(ref.group) ? attempt[1] : "");
                args.put("rzrqFundKey", "rzrq_fund_key".equals(ref.group) ? attempt[1] : "");
                args.put("manualId", "manual_id".equals(ref.group) ? attempt[1] : "");
            }
            try {
                JSONObject result = session.callTool(tool, args);
                diagCall(diag, tool, ref.group + "←" + attempt[0], result);
                String err = toolErrorText(result);
                if (err != null) {
                    lastError = new Exception(err);
                    continue;
                }
                AccountSnapshot account = parseAccountResponse(result, ref);
                if (account != null) return account;
                diag.append("该响应未解析出总资产\n");
            } catch (Exception e) {
                diag.append("\n调用工具: ").append(tool).append(" 报错: ")
                        .append(abbreviate(msg(e), 200)).append("\n");
                lastError = e;
            }
        }
        if (lastError != null) throw lastError;
        return null;
    }

    /**
     * 解析单账户响应（股票持仓汇总 / 基金 account+funds）：
     * 总资产优先汇总字段，缺失时持仓市值+闲置资金求和；都不行返回 null。
     */
    private static AccountSnapshot parseAccountResponse(JSONObject result, AccountRef ref) {
        Snapshot parsed = parseSnapshot(result);
        List<Object> roots = new ArrayList<>();
        List<String> texts = new ArrayList<>();
        collectRoots(normalizeTables(result), roots, texts, 0);
        List<AccountSnapshot> fromPositions = parseAccounts(roots, 0);

        AccountSnapshot account = new AccountSnapshot();
        account.key = ref.group + ":" + (ref.id != null && !ref.id.isEmpty() ? ref.id : ref.param);
        account.name = ref.name != null && !ref.name.isEmpty() ? ref.name
                : ("fund_id".equals(ref.group) || "cust_id".equals(ref.group)
                        ? "基金账户" : "证券账户");
        if (!fromPositions.isEmpty()) {
            // 多组持仓时取市值合计最大的一组（其余多为重复/子集）
            AccountSnapshot best = fromPositions.get(0);
            for (AccountSnapshot a : fromPositions) {
                if (positionSum(a) > positionSum(best)) best = a;
            }
            account.positions = best.positions;
            account.cash = best.cash;
            account.todayProfit = best.todayProfit;
            if (best.totalAsset > 0) account.totalAsset = best.totalAsset;
        }
        if (parsed != null) {
            if (parsed.totalAsset > 0) account.totalAsset = parsed.totalAsset;
            if (account.cash == null) account.cash = parsed.cash;
            if (account.todayProfit == null) account.todayProfit = parsed.todayProfit;
            if (account.positions.isEmpty() && !parsed.accounts.isEmpty()) {
                account.positions = parsed.accounts.get(0).positions;
            }
        }
        if (account.cash == null) account.cash = pickTotal(roots, CASH_KEYS);
        if (account.todayProfit == null) {
            Double sum = null;
            for (Position pos : account.positions) {
                if (pos.todayProfit != null) sum = (sum != null ? sum : 0) + pos.todayProfit;
            }
            account.todayProfit = sum != null ? sum : pickTotal(roots, TODAY_PROFIT_KEYS);
        }
        if (account.totalAsset <= 0 && !account.positions.isEmpty()) {
            account.totalAsset = positionSum(account)
                    + (account.cash != null && account.cash > 0 ? account.cash : 0);
        }
        return account.totalAsset > 0 ? account : null;
    }

    private static double positionSum(AccountSnapshot account) {
        double sum = 0;
        for (Position pos : account.positions) {
            if (pos.marketValue != null) sum += pos.marketValue;
        }
        return sum;
    }

    /**
     * 今日涨跌补充：queryDayProfitSummary(date=今天) 逐品种盈亏，
     * 按代码/名称回填持仓今日盈亏，账户今日盈亏取汇总或逐品种求和。
     * 拿不到就保留原值（可能为 null），不编造。
     */
    private static void fillTodayProfit(McpSession session, List<AccountRef> refs,
                                        Snapshot snap, StringBuilder diag) {
        boolean need = false;
        for (AccountSnapshot a : snap.accounts) if (a.todayProfit == null) need = true;
        if (!need) return;
        try {
            String today = new java.text.SimpleDateFormat("yyyy-MM-dd", Locale.CHINA)
                    .format(new java.util.Date());
            JSONObject args = new JSONObject();
            args.put("date", today);
            args.put("fundKey", joinRefs(refs, "fund_key"));
            args.put("rzrqFundKey", joinRefs(refs, "rzrq_fund_key"));
            args.put("manualId", joinRefs(refs, "manual_id"));
            args.put("fundId", joinRefs(refs, "fund_id"));
            args.put("custId", joinRefs(refs, "cust_id"));
            JSONObject result = session.callTool("queryDayProfitSummary", args);
            diagCall(diag, "queryDayProfitSummary", "date=今天", result);
            if (toolErrorText(result) != null) return;
            List<Object> roots = new ArrayList<>();
            List<String> texts = new ArrayList<>();
            collectRoots(normalizeTables(result), roots, texts, 0);
            List<AccountSnapshot> daily = parseAccounts(roots, 0);
            for (AccountSnapshot account : snap.accounts) {
                if (account.todayProfit != null) continue;
                Double sum = null;
                for (AccountSnapshot d : daily) {
                    for (Position dp : d.positions) {
                        if (dp.todayProfit == null && dp.profit == null) continue;
                        double value = dp.todayProfit != null ? dp.todayProfit : dp.profit;
                        for (Position pos : account.positions) {
                            boolean same = (dp.code != null && dp.code.equals(pos.code))
                                    || (dp.name != null && dp.name.equals(pos.name));
                            if (same && pos.todayProfit == null) {
                                pos.todayProfit = value;
                                sum = (sum != null ? sum : 0) + value;
                            }
                        }
                    }
                }
                if (sum != null) account.todayProfit = sum;
            }
            if (snap.accounts.size() == 1 && snap.accounts.get(0).todayProfit == null) {
                snap.accounts.get(0).todayProfit = pickTotal(roots, TODAY_PROFIT_KEYS);
            }
        } catch (Exception e) {
            diag.append("\nqueryDayProfitSummary 失败（忽略）: ")
                    .append(abbreviate(msg(e), 160)).append("\n");
        }
    }

    /** 同组多账户 ID 逗号拼接（参数为 string）。 */
    private static String joinRefs(List<AccountRef> refs, String group) {
        StringBuilder sb = new StringBuilder();
        for (AccountRef ref : refs) {
            if (!group.equals(ref.group)) continue;
            String value = ref.param != null && !ref.param.isEmpty() ? ref.param : ref.id;
            if (value == null || value.isEmpty()) continue;
            if (sb.length() > 0) sb.append(",");
            sb.append(value);
        }
        return sb.toString();
    }

    private static void saveDiagnostic(Context ctx, String diag) {
        String text = diag.length() > 12000 ? diag.substring(0, 12000) : diag;
        prefs(ctx).edit().putString(K_DIAGNOSTIC, text).apply();
    }

    private static String extractContentText(JSONObject result) {
        StringBuilder sb = new StringBuilder();
        JSONArray content = result.optJSONArray("content");
        if (content != null) {
            for (int i = 0; i < content.length(); i++) {
                JSONObject item = content.optJSONObject(i);
                if (item != null) sb.append(item.optString("text", "")).append(' ');
            }
        }
        return sb.toString().trim();
    }

    /**
     * JSON 结构骨架：只保留键名与值类型，数值/字符串内容全部打码，
     * 避免诊断信息泄露资产数额与持仓明细。数组只展示首元素骨架与长度。
     */
    static String skeleton(Object node, int depth) {
        if (depth > 6) return "…";
        if (node instanceof JSONObject) {
            JSONObject obj = (JSONObject) node;
            StringBuilder sb = new StringBuilder("{");
            Iterator<String> it = obj.keys();
            boolean first = true;
            while (it.hasNext()) {
                String k = it.next();
                if (!first) sb.append(", ");
                first = false;
                if ("columns".equals(k) && obj.opt(k) instanceof JSONArray) {
                    JSONArray cols = (JSONArray) obj.opt(k);
                    StringBuilder cb = new StringBuilder("[");
                    for (int i = 0; i < cols.length() && i < 30; i++) {
                        if (i > 0) cb.append(", ");
                        Object col = cols.opt(i);
                        cb.append(col instanceof JSONObject
                                ? skeleton(col, depth + 1) : String.valueOf(col));
                    }
                    sb.append(k).append(": ").append(cb.append("]"));
                } else {
                    sb.append(k).append(": ").append(skeleton(obj.opt(k), depth + 1));
                }
                if (sb.length() > 3000) { sb.append(", …"); break; }
            }
            return sb.append("}").toString();
        }
        if (node instanceof JSONArray) {
            JSONArray arr = (JSONArray) node;
            if (arr.length() == 0) return "[]";
            return "[" + skeleton(arr.opt(0), depth + 1) + " ×" + arr.length() + "]";
        }
        if (node instanceof Number) return "number";
        if (node instanceof Boolean) return "boolean";
        if (node instanceof String) {
            String str = (String) node;
            String t = str.trim();
            // content[].text 里嵌 JSON 时展开骨架（仍打码数值）
            if (t.startsWith("{") || t.startsWith("[")) {
                try {
                    Object parsed = t.startsWith("{") ? new JSONObject(t) : new JSONArray(t);
                    return "json-string " + skeleton(parsed, depth + 1);
                } catch (Exception ignored) {}
            }
            return "string(len=" + str.length() + ")";
        }
        return node == null || node == JSONObject.NULL ? "null" : node.getClass().getSimpleName();
    }

    private static void writeToBoundAsset(Context ctx, Snapshot snap) {
        AppDatabase db = AppDatabase.getDatabase(ctx);
        List<AssetAccount> all = db.assetAccountDao().getAllAssetsSync();
        if (all == null) all = new ArrayList<>();
        JSONObject bindings = readBindings(ctx);

        if (snap.accounts.isEmpty()) {
            AccountSnapshot single = new AccountSnapshot();
            single.key = "default";
            single.name = "证券账户";
            single.totalAsset = snap.totalAsset;
            single.cash = snap.cash;
            single.todayProfit = snap.todayProfit;
            snap.accounts.add(single);
        }

        for (AccountSnapshot account : snap.accounts) {
            int assetId = bindings.optInt(account.key, 0);
            AssetAccount target = null;
            for (AssetAccount a : all) {
                if (a.id == assetId) { target = a; break; }
            }
            if (target == null && snap.accounts.size() == 1) {
                int boundId = boundAssetId(ctx);
                for (AssetAccount a : all) {
                    if (a.id == boundId) { target = a; break; }
                }
            }
            if (target == null) {
                for (AssetAccount a : all) {
                    if (account.name != null && account.name.equals(a.name)) { target = a; break; }
                }
            }
            if (target == null) {
                target = new AssetAccount(
                        account.name != null && !account.name.isEmpty() ? account.name : "证券账户",
                        account.totalAsset, 0);
                target.assetCategory = "";
                db.assetAccountDao().insert(target);
                AssetAccount inserted = db.assetAccountDao()
                        .getAssetByNameAndType(target.name, 0);
                if (inserted != null) target.id = inserted.id;
                all.add(target);
            } else {
                target.amount = account.totalAsset;
                target.updateTime = System.currentTimeMillis();
                db.assetAccountDao().update(target);
            }
            try {
                bindings.put(account.key, target.id);
            } catch (Exception ignored) {}
            if (target.id != 0) {
                syncThsSubItems(db, target.id, account);
            }
            if (snap.accounts.size() == 1) setBoundAssetId(ctx, target.id);
        }
        prefs(ctx).edit().putString(K_ACCOUNT_BINDINGS, bindings.toString()).apply();
        cacheAccounts(ctx, snap, bindings);

        SharedPreferences.Editor ed = prefs(ctx).edit()
                .putLong(K_LAST_SYNC, System.currentTimeMillis())
                .remove(K_LAST_ERROR);
        if (snap.todayProfit != null) {
            ed.putLong(K_TODAY_PROFIT, Double.doubleToLongBits(snap.todayProfit));
        } else {
            ed.remove(K_TODAY_PROFIT);
        }
        if (snap.todayProfitPct != null) {
            ed.putLong(K_TODAY_PCT, Double.doubleToLongBits(snap.todayProfitPct));
        } else {
            ed.remove(K_TODAY_PCT);
        }
        ed.apply();
    }


    /**
     * 持仓股票即证券资产项的子项（source=1，同步自动维护，手动不可改）：
     * 每只股票一行（金额=市值，note 编码代码/股数/现价/今日涨跌供资产页展示），
     * 闲置资金一行（金额=总资产-持仓市值-手动子项，保证父项金额=子项之和=总资产）。
     * 未返回持仓明细时清掉旧同步子项，父项金额保持同步总资产。
     */
    private static void syncThsSubItems(AppDatabase db, int assetId, AccountSnapshot account) {
        try {
            db.assetSubItemDao().deleteByAssetAndSource(assetId, AssetSubItem.SOURCE_THS);
            if (account.positions == null || account.positions.isEmpty()) return;
            double positionsSum = 0.0;
            int order = 0;
            for (Position pos : account.positions) {
                double mv = pos.marketValue != null ? pos.marketValue : 0.0;
                positionsSum += mv;
                String name = pos.name != null && !pos.name.isEmpty() ? pos.name
                        : (pos.code != null ? pos.code : "持仓");
                AssetSubItem item = new AssetSubItem(assetId, name, mv,
                        encodePositionNote(pos), order++, AssetSubItem.SOURCE_THS);
                item.sourceKey = pos.code != null ? pos.code : name;
                item.currencySymbol = "¥"; // A股持仓人民币
                db.assetSubItemDao().insert(item);
            }
            // 手动子项按换算到人民币计入，避免多币种时闲置资金算错
            double manualSum = 0.0;
            AssetAccount parentAcc = db.assetAccountDao().getAssetByIdSync(assetId);
            for (AssetSubItem existing : db.assetSubItemDao().getByAssetSync(assetId)) {
                if (existing.source == AssetSubItem.SOURCE_MANUAL) {
                    String from = AssetSubItemManager.effectiveCurrency(existing, parentAcc);
                    manualSum += com.example.budgetapp.util.ExchangeRateManager
                            .convertAmountSync(AppDatabase.getAppContext(), existing.amount, from, "¥");
                }
            }
            double cash = account.totalAsset - positionsSum - manualSum;
            if (Math.abs(cash) > 0.005 || account.cash != null) {
                AssetSubItem cashItem = new AssetSubItem(assetId, "闲置资金", cash, "",
                        order, AssetSubItem.SOURCE_THS);
                cashItem.sourceKey = "CASH";
                cashItem.currencySymbol = "¥";
                db.assetSubItemDao().insert(cashItem);
            }
            AssetSubItemManager.recomputeParent(db, assetId);
        } catch (Exception ignored) {
            // 子项同步失败不影响总资产已写入
        }
    }

    /** note 编码：THS1|代码|股数|现价|今日盈亏|今日涨跌幅|持仓盈亏（空=无数据）。 */
    private static String encodePositionNote(Position pos) {
        StringBuilder sb = new StringBuilder("THS1");
        Double[] vals = {pos.quantity, pos.price, pos.todayProfit, pos.todayPct, pos.profit};
        sb.append('|').append(pos.code != null ? pos.code : "");
        for (Double v : vals) {
            sb.append('|');
            if (v != null) sb.append(String.format(Locale.US, "%.4f", v));
        }
        return sb.toString();
    }

    private static JSONObject readBindings(Context ctx) {
        try {
            String raw = prefs(ctx).getString(K_ACCOUNT_BINDINGS, "");
            return raw == null || raw.isEmpty() ? new JSONObject() : new JSONObject(raw);
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    /** 持仓缓存：{syncTime, accounts:[{key,name,totalAsset,cash,todayProfit,assetId,positions:[...]}]} */
    private static void cacheAccounts(Context ctx, Snapshot snap, JSONObject bindings) {
        try {
            JSONObject root = new JSONObject();
            root.put("syncTime", System.currentTimeMillis());
            JSONArray arr = new JSONArray();
            for (AccountSnapshot a : snap.accounts) {
                JSONObject o = new JSONObject();
                o.put("key", a.key);
                o.put("name", a.name != null ? a.name : "证券账户");
                o.put("totalAsset", a.totalAsset);
                if (a.cash != null) o.put("cash", a.cash.doubleValue());
                if (a.todayProfit != null) o.put("todayProfit", a.todayProfit.doubleValue());
                o.put("assetId", bindings.optInt(a.key, 0));
                JSONArray ps = new JSONArray();
                for (Position pos : a.positions) {
                    JSONObject po = new JSONObject();
                    po.put("name", pos.name != null ? pos.name : "");
                    po.put("code", pos.code != null ? pos.code : "");
                    if (pos.quantity != null) po.put("quantity", pos.quantity.doubleValue());
                    if (pos.price != null) po.put("price", pos.price.doubleValue());
                    if (pos.marketValue != null) po.put("marketValue", pos.marketValue.doubleValue());
                    if (pos.todayProfit != null) po.put("todayProfit", pos.todayProfit.doubleValue());
                    if (pos.todayPct != null) po.put("todayPct", pos.todayPct.doubleValue());
                    if (pos.profit != null) po.put("profit", pos.profit.doubleValue());
                    if (pos.costPrice != null) po.put("costPrice", pos.costPrice.doubleValue());
                    ps.put(po);
                }
                o.put("positions", ps);
                arr.put(o);
            }
            root.put("accounts", arr);
            prefs(ctx).edit().putString(K_ACCOUNTS_CACHE, root.toString()).apply();
        } catch (Exception ignored) {}
    }

    // ---------- MCP 极简客户端 ----------

    private static final class McpSession {
        private final String accessToken;
        private String sessionId;
        private int nextId = 1;

        McpSession(String accessToken) { this.accessToken = accessToken; }

        void initialize() throws Exception {
            JSONObject params = new JSONObject();
            params.put("protocolVersion", "2025-03-26");
            params.put("capabilities", new JSONObject());
            params.put("clientInfo", new JSONObject().put("name", "Tally").put("version", "3.9.9"));
            rpc("initialize", params);
            // 通知不需要响应
            try { rpcNotification("notifications/initialized"); } catch (Exception ignored) {}
        }

        JSONArray listTools() throws Exception {
            JSONObject result = rpc("tools/list", new JSONObject());
            JSONArray tools = result.optJSONArray("tools");
            return tools != null ? tools : new JSONArray();
        }

        JSONObject callTool(String name, JSONObject args) throws Exception {
            JSONObject params = new JSONObject();
            params.put("name", name);
            params.put("arguments", args != null ? args : new JSONObject());
            return rpc("tools/call", params);
        }

        private JSONObject rpc(String method, JSONObject params) throws Exception {
            JSONObject req = new JSONObject();
            req.put("jsonrpc", "2.0");
            req.put("id", nextId++);
            req.put("method", method);
            req.put("params", params);
            HttpResult r = httpPost(MCP_URL, req.toString(), "application/json", accessToken, sessionId);
            if (r.sessionId != null) sessionId = r.sessionId;
            JSONObject body = parseRpcBody(r.body);
            if (body.has("error")) {
                throw new Exception("MCP 错误：" + body.optJSONObject("error"));
            }
            JSONObject result = body.optJSONObject("result");
            return result != null ? result : new JSONObject();
        }

        private void rpcNotification(String method) throws Exception {
            JSONObject req = new JSONObject();
            req.put("jsonrpc", "2.0");
            req.put("method", method);
            httpPost(MCP_URL, req.toString(), "application/json", accessToken, sessionId);
        }
    }

    /** 兼容普通 JSON 与 SSE（data: 行）两种响应。 */
    private static JSONObject parseRpcBody(String body) throws Exception {
        if (body == null || body.trim().isEmpty()) return new JSONObject();
        String trimmed = body.trim();
        if (trimmed.startsWith("{")) return new JSONObject(trimmed);
        JSONObject last = null;
        for (String line : trimmed.split("\n")) {
            String l = line.trim();
            if (l.startsWith("data:")) {
                String data = l.substring(5).trim();
                if (data.startsWith("{")) last = new JSONObject(data);
            }
        }
        if (last != null) return last;
        throw new Exception("无法解析 MCP 响应");
    }

    /**
     * 表格格式归一化：同花顺部分工具返回 {columns:[...], rows:[[...]]}
     * （如 queryFundAccount 的 funds），转成对象数组后按列名映射解析。
     * columns 元素可为字符串或 {name/title/key/field/label} 对象；
     * rows 元素可为数组（与 columns 对位）或已是对象。
     */
    static Object normalizeTables(Object node) {
        if (node instanceof JSONObject) {
            JSONObject obj = (JSONObject) node;
            JSONArray columns = obj.optJSONArray("columns");
            JSONArray rows = obj.optJSONArray("rows");
            if (columns != null && rows != null) {
                List<String> names = new ArrayList<>();
                for (int i = 0; i < columns.length(); i++) {
                    Object col = columns.opt(i);
                    if (col instanceof JSONObject) {
                        JSONObject c = (JSONObject) col;
                        String name = firstNonEmpty(c.optString("name", ""),
                                c.optString("title", ""), c.optString("key", ""),
                                c.optString("field", ""), c.optString("label", ""));
                        names.add(name);
                    } else {
                        names.add(col != null ? String.valueOf(col) : "");
                    }
                }
                JSONArray out = new JSONArray();
                for (int i = 0; i < rows.length(); i++) {
                    Object row = rows.opt(i);
                    if (row instanceof JSONObject) {
                        out.put(normalizeTables(row));
                    } else if (row instanceof JSONArray) {
                        JSONArray cells = (JSONArray) row;
                        JSONObject item = new JSONObject();
                        for (int j = 0; j < names.size() && j < cells.length(); j++) {
                            if (names.get(j).isEmpty()) continue;
                            try {
                                item.put(names.get(j), normalizeTables(cells.opt(j)));
                            } catch (Exception ignored) {}
                        }
                        out.put(item);
                    }
                }
                return out;
            }
            JSONObject copy = new JSONObject();
            Iterator<String> it = obj.keys();
            while (it.hasNext()) {
                String k = it.next();
                try {
                    copy.put(k, normalizeTables(obj.opt(k)));
                } catch (Exception ignored) {}
            }
            return copy;
        }
        if (node instanceof JSONArray) {
            JSONArray arr = (JSONArray) node;
            JSONArray out = new JSONArray();
            for (int i = 0; i < arr.length(); i++) {
                out.put(normalizeTables(arr.opt(i)));
            }
            return out;
        }
        if (node instanceof String) {
            String t = ((String) node).trim();
            if (t.startsWith("{") || t.startsWith("[")) {
                try {
                    Object parsed = t.startsWith("{") ? new JSONObject(t) : new JSONArray(t);
                    return normalizeTables(parsed).toString();
                } catch (Exception ignored) {}
            }
        }
        return node;
    }

    private static String firstNonEmpty(String... values) {
        for (String v : values) {
            if (v != null && !v.trim().isEmpty()) return v.trim();
        }
        return "";
    }

    // ---------- 返回解析（启发式，宁缺毋滥） ----------

    // 总资产类字段（归一化后匹配：小写、去 _- 空格）
    private static final String[] TOTAL_KEYS = {
            "totalasset", "totalassets", "assettotal", "accountasset", "totalaccountasset",
            "netasset", "netassets", "netassetvalue", "assetvalue", "totalvalue",
            "fundasset", "stockasset", "securitiesasset",
            "总资产", "账户总资产", "资产总值", "净资产", "账户资产", "总资产额"};
    // 市值类字段（无总资产时用市值+现金兜底）
    private static final String[] MARKET_VALUE_KEYS = {
            "totalmarketvalue", "marketvalue", "holdingmarketvalue", "positionmarketvalue",
            "stockmarketvalue", "holdingvalue", "positionvalue",
            "总市值", "持仓市值", "股票市值", "市值"};
    private static final String[] CASH_KEYS = {
            "cash", "cashbalance", "availablebalance", "availablefund", "available",
            "可用资金", "可用余额", "现金", "资金余额", "余额"};
    private static final String[] TODAY_PROFIT_KEYS = {
            "todayprofit", "todayprofitloss", "todaypnl", "dayprofit", "dailyprofit",
            "todayincome", "dayincome", "profittoday", "todaygain",
            "当日盈亏", "今日盈亏", "当日收益", "今日收益", "今日涨跌", "当日涨跌"};
    private static final String[] TODAY_PCT_KEYS = {
            "todayprofitrate", "todayrate", "dayprofitrate", "dailyprofitrate",
            "todaychangerate", "todaypct",
            "当日收益率", "今日收益率", "今日涨跌幅", "当日涨跌幅", "今日涨幅"};

    static Snapshot parseSnapshot(JSONObject result) {
        List<Object> roots = new ArrayList<>();
        List<String> plainTexts = new ArrayList<>();
        collectRoots(normalizeTables(result), roots, plainTexts, 0);

        Double total = pickTotal(roots, TOTAL_KEYS);
        if (total == null) {
            // 市值 + 现金兜底（同一层级对象内相加，避免跨层重复）
            Double mv = pickTotal(roots, MARKET_VALUE_KEYS);
            if (mv != null) {
                Double cash = pickTotal(roots, CASH_KEYS);
                total = mv + (cash != null && cash > 0 && cash < mv * 10 ? cash : 0);
            }
        }
        if (total == null) total = regexTotal(plainTexts);
        if (total == null || total <= 0) return null;

        Snapshot snap = new Snapshot();
        snap.totalAsset = total;
        snap.cash = pickTotal(roots, CASH_KEYS);
        snap.accounts = parseAccounts(roots, total);
        snap.todayProfit = pickTotal(roots, TODAY_PROFIT_KEYS);
        if (snap.todayProfit == null) snap.todayProfit = regexByLabel(plainTexts,
                new String[]{"今日盈亏", "当日盈亏", "今日收益", "当日收益", "今日涨跌"});
        snap.todayProfitPct = pickTotal(roots, TODAY_PCT_KEYS);
        return snap;
    }

    /**
     * 收集 JSON 根：result 本体、structuredContent、content[].text 里的 JSON，
     * 以及任意字段里嵌套的 JSON 字符串；普通嵌套对象不单独成根，
     * 避免同一数值多层重复计数。纯文本收集待正则兜底。
     */
    private static void collectRoots(Object node, List<Object> roots,
                                     List<String> plainTexts, int depth) {
        if (node == null || depth > 8) return;
        if (node instanceof JSONObject) {
            JSONObject obj = (JSONObject) node;
            roots.add(obj);
            if (obj.has("structuredContent")) {
                collectRoots(obj.opt("structuredContent"), roots, plainTexts, depth + 1);
            }
            JSONArray content = obj.optJSONArray("content");
            if (content != null) {
                for (int i = 0; i < content.length(); i++) {
                    JSONObject item = content.optJSONObject(i);
                    if (item != null) {
                        collectRoots(item.optString("text", ""), roots, plainTexts, depth + 1);
                    }
                }
            }
            // 其他字段里嵌套的 JSON 字符串
            Iterator<String> it = obj.keys();
            while (it.hasNext()) {
                Object v = obj.opt(it.next());
                if (v instanceof String) {
                    String t = ((String) v).trim();
                    if (t.startsWith("{") || t.startsWith("[")) {
                        collectRoots(t, roots, plainTexts, depth + 1);
                    }
                }
            }
        } else if (node instanceof JSONArray) {
            roots.add(node);
            JSONArray arr = (JSONArray) node;
            for (int i = 0; i < arr.length(); i++) {
                Object v = arr.opt(i);
                if (v instanceof String) collectRoots(v, roots, plainTexts, depth + 1);
            }
        } else if (node instanceof String) {
            String text = ((String) node).trim();
            if (text.isEmpty()) return;
            if (text.startsWith("{") || text.startsWith("[")) {
                try {
                    collectRoots(text.startsWith("{") ? new JSONObject(text) : new JSONArray(text),
                            roots, plainTexts, depth + 1);
                    return;
                } catch (Exception ignored) {}
            }
            if (text.length() > 4) plainTexts.add(text);
        }
    }

    /**
     * 在所有根中找目标字段：优先最浅层级的值（账户总览层），
     * 同层多个不同值视为多账户求和，相同值去重防父子重复计数。
     */
    private static Double pickTotal(List<Object> roots, String[] keys) {
        List<double[]> found = new ArrayList<>(); // {depth, value}
        for (Object root : roots) {
            collectAtDepth(root, keys, 0, found);
        }
        if (found.isEmpty()) return null;
        int minDepth = Integer.MAX_VALUE;
        for (double[] f : found) minDepth = Math.min(minDepth, (int) f[0]);
        // 只取最浅两层内、且与最浅层同量级的值，避免把个股明细市值加进来
        java.util.Set<Long> seen = new java.util.HashSet<>();
        double sum = 0;
        boolean any = false;
        for (double[] f : found) {
            if ((int) f[0] > minDepth + 1) continue;
            long cents = Math.round(f[1] * 100);
            if (cents == 0 || !seen.add(cents)) continue;
            sum += f[1];
            any = true;
        }
        return any ? sum : null;
    }

    private static void collectAtDepth(Object node, String[] keys, int depth,
                                       List<double[]> out) {
        if (node instanceof JSONObject) {
            JSONObject obj = (JSONObject) node;
            Iterator<String> it = obj.keys();
            while (it.hasNext()) {
                String k = it.next();
                Object v = obj.opt(k);
                if (keyMatches(k, keys)) {
                    Double d = toDouble(v);
                    if (d != null) out.add(new double[]{depth, d});
                }
                if (v instanceof JSONObject || v instanceof JSONArray) {
                    collectAtDepth(v, keys, depth + 1, out);
                } else if (v instanceof String) {
                    String t = ((String) v).trim();
                    if (t.startsWith("{") || t.startsWith("[")) {
                        try {
                            collectAtDepth(t.startsWith("{") ? new JSONObject(t) : new JSONArray(t),
                                    keys, depth + 1, out);
                        } catch (Exception ignored) {}
                    }
                }
            }
        } else if (node instanceof JSONArray) {
            JSONArray arr = (JSONArray) node;
            for (int i = 0; i < arr.length(); i++) {
                collectAtDepth(arr.opt(i), keys, depth + 1, out);
            }
        }
    }

    private static String normalizeKey(String k) {
        return k.toLowerCase(Locale.ROOT)
                .replace("_", "").replace("-", "").replace(" ", "");
    }

    private static boolean keyMatches(String rawKey, String[] keys) {
        String lk = normalizeKey(rawKey);
        for (String key : keys) {
            String nk = normalizeKey(key);
            if (lk.equals(nk)) return true;
            // 包含匹配但排除明显是比率/成本/价格的字段，避免误认
            if (lk.contains(nk)
                    && !lk.contains("rate") && !lk.contains("ratio")
                    && !lk.contains("cost") && !lk.contains("price")
                    && !lk.contains("率") && !lk.contains("成本") && !lk.contains("价")) {
                return true;
            }
        }
        return false;
    }

    // ---------- 持仓明细解析 ----------

    private static final String[] POS_NAME_KEYS = {
            "stockname", "securityname", "name", "股票名称", "证券名称", "名称"};
    private static final String[] POS_CODE_KEYS = {
            "stockcode", "securitycode", "code", "symbol", "股票代码", "证券代码", "代码"};
    private static final String[] POS_QTY_KEYS = {
            "holdquantity", "holdingquantity", "quantity", "shares", "currentamount",
            "holdamount", "volume", "持仓数量", "持仓股数", "股数", "数量"};
    private static final String[] POS_PRICE_KEYS = {
            "currentprice", "lastprice", "nowprice", "price", "现价", "最新价", "当前价"};
    private static final String[] POS_MV_KEYS = {
            "marketvalue", "holdingmarketvalue", "value", "市值", "持仓市值"};
    private static final String[] POS_PROFIT_KEYS = {
            "floatprofit", "profitloss", "holdingprofit", "profit",
            "持仓盈亏", "浮动盈亏", "累计盈亏", "盈亏"};
    private static final String[] POS_COST_KEYS = {
            "costprice", "avgcost", "成本价", "持仓成本"};
    private static final String[] ACCOUNT_NAME_KEYS = {
            "accountname", "ledgername", "brokername", "账户名称", "账本名称", "券商", "name"};
    private static final String[] ACCOUNT_ID_KEYS = {
            "accountid", "ledgerid", "accountno", "账户id", "账本id", "id"};

    /**
     * 找持仓数组并按父对象分组为账户。数组元素需同时像股票
     * （有名称/代码，且有市值或数量+现价）才认定，避免误认流水/自选列表。
     */
    static List<AccountSnapshot> parseAccounts(List<Object> roots, double fallbackTotal) {
        List<AccountSnapshot> accounts = new ArrayList<>();
        java.util.Set<String> seenArrays = new java.util.HashSet<>();
        for (Object root : roots) {
            findPositionArrays(root, null, accounts, seenArrays, 0);
        }
        if (accounts.isEmpty()) return accounts;
        // 单账户且总额与汇总不一致时以汇总为准（汇总通常含现金）
        if (accounts.size() == 1) {
            AccountSnapshot a = accounts.get(0);
            if (a.totalAsset <= 0) a.totalAsset = fallbackTotal;
            if (a.name == null || a.name.isEmpty()) a.name = "证券账户";
            if (a.key == null || a.key.isEmpty()) a.key = "default";
        }
        for (int i = 0; i < accounts.size(); i++) {
            AccountSnapshot a = accounts.get(i);
            if (a.key == null || a.key.isEmpty()) {
                a.key = a.name != null && !a.name.isEmpty() ? a.name : "account-" + i;
            }
            if (a.name == null || a.name.isEmpty()) a.name = "证券账户" + (i + 1);
            if (a.totalAsset <= 0) {
                double sum = a.cash != null ? a.cash : 0;
                for (Position pos : a.positions) {
                    if (pos.marketValue != null) sum += pos.marketValue;
                }
                a.totalAsset = sum;
            }
            // 按市值降序
            a.positions.sort((x, y) -> Double.compare(
                    y.marketValue != null ? y.marketValue : 0,
                    x.marketValue != null ? x.marketValue : 0));
        }
        return accounts;
    }

    private static void findPositionArrays(Object node, JSONObject parent,
                                           List<AccountSnapshot> accounts,
                                           java.util.Set<String> seenArrays, int depth) {
        if (node == null || depth > 8) return;
        if (node instanceof JSONArray) {
            JSONArray arr = (JSONArray) node;
            List<Position> positions = new ArrayList<>();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject item = arr.optJSONObject(i);
                if (item == null) continue;
                Position pos = parsePosition(item);
                if (pos != null) positions.add(pos);
            }
            if (!positions.isEmpty() && positions.size() >= Math.max(1, arr.length() / 2)) {
                String fingerprint = positions.size() + ":"
                        + (positions.get(0).code != null ? positions.get(0).code : positions.get(0).name);
                if (seenArrays.add(fingerprint)) {
                    AccountSnapshot account = new AccountSnapshot();
                    account.positions = positions;
                    if (parent != null) {
                        account.name = stringByKeys(parent, ACCOUNT_NAME_KEYS);
                        account.key = stringByKeys(parent, ACCOUNT_ID_KEYS);
                        Double t = directValue(parent, TOTAL_KEYS);
                        if (t != null) account.totalAsset = t;
                        account.cash = directValue(parent, CASH_KEYS);
                        account.todayProfit = directValue(parent, TODAY_PROFIT_KEYS);
                    }
                    accounts.add(account);
                }
                return;
            }
            for (int i = 0; i < arr.length(); i++) {
                findPositionArrays(arr.opt(i), parent, accounts, seenArrays, depth + 1);
            }
        } else if (node instanceof JSONObject) {
            JSONObject obj = (JSONObject) node;
            Iterator<String> it = obj.keys();
            while (it.hasNext()) {
                Object v = obj.opt(it.next());
                if (v instanceof JSONArray || v instanceof JSONObject) {
                    findPositionArrays(v, obj, accounts, seenArrays, depth + 1);
                } else if (v instanceof String) {
                    String t = ((String) v).trim();
                    if (t.startsWith("{") || t.startsWith("[")) {
                        try {
                            findPositionArrays(
                                    t.startsWith("{") ? new JSONObject(t) : new JSONArray(t),
                                    obj, accounts, seenArrays, depth + 1);
                        } catch (Exception ignored) {}
                    }
                }
            }
        }
    }

    private static Position parsePosition(JSONObject item) {
        String name = stringByKeys(item, POS_NAME_KEYS);
        String code = stringByKeys(item, POS_CODE_KEYS);
        Double mv = directValue(item, POS_MV_KEYS);
        Double qty = directValue(item, POS_QTY_KEYS);
        Double price = directValue(item, POS_PRICE_KEYS);
        if (mv == null && qty != null && price != null) mv = qty * price;
        boolean looksLikeStock = (name != null || code != null)
                && (mv != null || (qty != null && price != null));
        if (!looksLikeStock) return null;
        Position pos = new Position();
        pos.name = name;
        pos.code = code;
        pos.quantity = qty;
        pos.price = price;
        pos.marketValue = mv;
        pos.todayProfit = directValue(item, TODAY_PROFIT_KEYS);
        pos.todayPct = directValue(item, TODAY_PCT_KEYS);
        if (pos.todayPct == null) {
            pos.todayPct = directValue(item, new String[]{
                    "changerate", "riserate", "changepercent", "涨跌幅", "涨幅"});
        }
        pos.profit = directValue(item, POS_PROFIT_KEYS);
        pos.costPrice = directValue(item, POS_COST_KEYS);
        return pos;
    }

    private static String stringByKeys(JSONObject obj, String[] keys) {
        Iterator<String> it = obj.keys();
        while (it.hasNext()) {
            String k = it.next();
            if (keyMatches(k, keys)) {
                Object v = obj.opt(k);
                if (v != null && v != JSONObject.NULL) {
                    String str = String.valueOf(v).trim();
                    if (!str.isEmpty()) return str;
                }
            }
        }
        return null;
    }

    private static Double directValue(JSONObject obj, String[] keys) {
        Iterator<String> it = obj.keys();
        while (it.hasNext()) {
            String k = it.next();
            if (keyMatches(k, keys)) {
                Double d = toDouble(obj.opt(k));
                if (d != null) return d;
            }
        }
        return null;
    }

    private static Double regexTotal(List<String> texts) {
        return regexByLabel(texts, new String[]{
                "账户总资产", "总资产", "资产总值", "账户资产", "净资产", "总市值", "持仓市值"});
    }

    /** 纯文本/markdown 表格兜底：标签后第一个数字（支持万/亿、千分位、负数）。 */
    private static Double regexByLabel(List<String> texts, String[] labels) {
        for (String label : labels) {
            Pattern pattern = Pattern.compile(
                    Pattern.quote(label) + "[^0-9\\-\\+]{0,16}([\\-\\+]?[0-9][0-9,]*\\.?[0-9]*)\\s*(亿|万)?");
            for (String text : texts) {
                Matcher m = pattern.matcher(text);
                if (m.find()) {
                    Double d = parseNumberWithUnit(m.group(1), m.group(2));
                    if (d != null && d != 0) return d;
                }
            }
        }
        return null;
    }

    private static Double parseNumberWithUnit(String num, String unit) {
        if (num == null) return null;
        try {
            double v = Double.parseDouble(num.replace(",", ""));
            if ("万".equals(unit)) v *= 10_000;
            if ("亿".equals(unit)) v *= 100_000_000;
            return v;
        } catch (Exception ignored) {
            return null;
        }
    }

    private static Double toDouble(Object v) {
        if (v instanceof Number) return ((Number) v).doubleValue();
        if (v instanceof String) {
            String t = ((String) v).trim()
                    .replace(",", "").replace("¥", "").replace("￥", "")
                    .replace("元", "").replace("%", "").trim();
            boolean negativeParen = t.startsWith("(") && t.endsWith(")");
            if (negativeParen) t = "-" + t.substring(1, t.length() - 1);
            String unit = null;
            if (t.endsWith("万")) { unit = "万"; t = t.substring(0, t.length() - 1); }
            if (t.endsWith("亿")) { unit = "亿"; t = t.substring(0, t.length() - 1); }
            return parseNumberWithUnit(t.trim(), unit);
        }
        return null;
    }

    // ---------- HTTP ----------

    private static final class HttpResult {
        String body;
        String sessionId;
    }

    private static HttpResult httpPost(String url, String body, String contentType,
                                       String bearer, String sessionId) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setRequestMethod("POST");
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(30000);
        conn.setDoOutput(true);
        conn.setRequestProperty("Content-Type", contentType);
        conn.setRequestProperty("Accept", "application/json, text/event-stream");
        if (bearer != null) conn.setRequestProperty("Authorization", "Bearer " + bearer);
        if (sessionId != null) conn.setRequestProperty("Mcp-Session-Id", sessionId);
        try (OutputStream os = conn.getOutputStream()) {
            os.write(body.getBytes(StandardCharsets.UTF_8));
        }
        int code = conn.getResponseCode();
        InputStream in = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
        String text = readAll(in);
        if (code >= 400) {
            throw new Exception("HTTP " + code + (text.isEmpty() ? "" : "：" + abbreviate(text)));
        }
        HttpResult r = new HttpResult();
        r.body = text;
        r.sessionId = conn.getHeaderField("Mcp-Session-Id");
        return r;
    }

    private static JSONObject postJson(String url, String json, String bearer, String sessionId)
            throws Exception {
        return new JSONObject(httpPost(url, json, "application/json", bearer, sessionId).body);
    }

    private static JSONObject postForm(String url, String form) throws Exception {
        return new JSONObject(httpPost(url, form, "application/x-www-form-urlencoded", null, null).body);
    }

    private static String readAll(InputStream in) throws Exception {
        if (in == null) return "";
        StringBuilder sb = new StringBuilder();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) sb.append(line).append('\n');
        }
        return sb.toString();
    }

    // ---------- 工具 ----------

    private static void setError(Context ctx, String error) {
        prefs(ctx).edit().putString(K_LAST_ERROR, error).apply();
    }

    private static String msg(Exception e) {
        return e.getMessage() != null ? e.getMessage() : e.toString();
    }

    private static String abbreviate(String s) {
        return abbreviate(s, 200);
    }

    private static String abbreviate(String s, int max) {
        if (s == null) return "";
        String t = s.trim();
        return t.length() > max ? t.substring(0, max) : t;
    }

    private static String enc(String s) throws Exception {
        return URLEncoder.encode(s, "UTF-8");
    }

    private static String randomUrlSafe(int bytes) {
        byte[] buf = new byte[bytes];
        new SecureRandom().nextBytes(buf);
        return base64Url(buf);
    }

    private static String base64Url(byte[] data) {
        return Base64.encodeToString(data, Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
    }
}
