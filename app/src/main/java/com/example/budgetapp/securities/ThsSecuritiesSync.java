package com.example.budgetapp.securities;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.util.Base64;

import com.example.budgetapp.database.AppDatabase;
import com.example.budgetapp.database.AssetAccount;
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
 * 同步通过极简 JSON-RPC over HTTP 调用 MCP：initialize → tools/list → tools/call，
 * 按工具名/描述启发式挑选账户总览类工具，再从返回 JSON 中解析总资产与今日涨跌。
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
                p.edit().remove(K_EXPIRY).remove(K_LAST_ERROR).apply();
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

    private static Snapshot syncInternal(Context ctx) throws Exception {
        String access = validAccessToken(ctx);
        McpSession session = new McpSession(access);
        session.initialize();
        JSONArray tools = session.listTools();
        List<JSONObject> candidates = pickCandidateTools(tools);
        if (candidates.isEmpty()) throw new Exception("MCP 未返回可用的账户类工具");
        Exception last = null;
        for (JSONObject tool : candidates) {
            try {
                JSONObject args = defaultArgs(tool);
                JSONObject result = session.callTool(tool.optString("name"), args);
                Snapshot snap = parseSnapshot(result);
                if (snap != null) {
                    writeToBoundAsset(ctx, snap);
                    return snap;
                }
            } catch (Exception e) {
                last = e;
            }
        }
        throw new Exception("未能从同花顺 MCP 解析出总资产"
                + (last != null ? "：" + msg(last) : "，请确认已在投资账本同步券商账户"));
    }

    private static void writeToBoundAsset(Context ctx, Snapshot snap) {
        AppDatabase db = AppDatabase.getDatabase(ctx);
        int boundId = boundAssetId(ctx);
        AssetAccount target = null;
        List<AssetAccount> all = db.assetAccountDao().getAllAssetsSync();
        if (all != null) {
            for (AssetAccount a : all) {
                if (a.id == boundId) { target = a; break; }
            }
        }
        if (target == null) {
            target = new AssetAccount("证券账户", snap.totalAsset, 0);
            target.assetCategory = "";
            db.assetAccountDao().insert(target);
            AssetAccount inserted = db.assetAccountDao().getAssetByNameAndType("证券账户", 0);
            if (inserted != null) target.id = inserted.id;
            setBoundAssetId(ctx, target.id);
        } else {
            target.amount = snap.totalAsset;
            target.updateTime = System.currentTimeMillis();
            db.assetAccountDao().update(target);
        }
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

    private static List<JSONObject> pickCandidateTools(JSONArray tools) {
        String[] keywords = {"account", "asset", "holding", "position", "balance",
                "portfolio", "ledger", "summary", "账户", "资产", "持仓", "账本", "总览"};
        List<JSONObject> scored = new ArrayList<>();
        List<Integer> scores = new ArrayList<>();
        for (int i = 0; i < tools.length(); i++) {
            JSONObject t = tools.optJSONObject(i);
            if (t == null) continue;
            String hay = (t.optString("name") + " " + t.optString("description"))
                    .toLowerCase(Locale.ROOT);
            int score = 0;
            for (String k : keywords) if (hay.contains(k)) score++;
            if (hay.contains("trade") || hay.contains("流水") || hay.contains("quote")
                    || hay.contains("行情") || hay.contains("watchlist") || hay.contains("自选")) {
                score -= 2;
            }
            if (score > 0) { scored.add(t); scores.add(score); }
        }
        // 按分数降序（工具数很少，简单冒泡）
        for (int i = 0; i < scored.size(); i++) {
            for (int j = i + 1; j < scored.size(); j++) {
                if (scores.get(j) > scores.get(i)) {
                    JSONObject tt = scored.get(i); scored.set(i, scored.get(j)); scored.set(j, tt);
                    int ts = scores.get(i); scores.set(i, scores.get(j)); scores.set(j, ts);
                }
            }
        }
        return scored;
    }

    /** 只填 schema 里带默认值的参数，其余留空让服务端返回全部账户。 */
    private static JSONObject defaultArgs(JSONObject tool) {
        JSONObject args = new JSONObject();
        try {
            JSONObject schema = tool.optJSONObject("inputSchema");
            JSONObject props = schema != null ? schema.optJSONObject("properties") : null;
            if (props != null) {
                Iterator<String> keys = props.keys();
                while (keys.hasNext()) {
                    String k = keys.next();
                    JSONObject prop = props.optJSONObject(k);
                    if (prop != null && prop.has("default")) args.put(k, prop.get("default"));
                }
            }
        } catch (Exception ignored) {}
        return args;
    }

    // ---------- 返回解析（启发式，宁缺毋滥） ----------

    static Snapshot parseSnapshot(JSONObject result) {
        // MCP content[].text 里通常是 JSON 字符串
        List<Object> roots = new ArrayList<>();
        roots.add(result);
        JSONArray content = result.optJSONArray("content");
        if (content != null) {
            for (int i = 0; i < content.length(); i++) {
                JSONObject item = content.optJSONObject(i);
                if (item == null) continue;
                String text = item.optString("text", "");
                if (!text.isEmpty()) {
                    try { roots.add(new JSONObject(text)); } catch (Exception ignored) {}
                    try { roots.add(new JSONArray(text)); } catch (Exception ignored) {}
                }
            }
        }
        if (result.has("structuredContent")) roots.add(result.opt("structuredContent"));

        Double total = null;
        Double profit = null;
        Double pct = null;
        for (Object root : roots) {
            List<Double> totals = new ArrayList<>();
            collectByKeys(root, new String[]{"totalasset", "total_asset", "zongzichan",
                    "总资产", "totalmarketvalue", "marketvalue", "shizhi", "市值",
                    "netasset", "净资产", "accountvalue", "balance", "余额"}, totals);
            if (!totals.isEmpty()) {
                double sum = 0;
                for (double v : totals) sum += v;
                if (total == null || sum > total) total = sum;
            }
            if (profit == null) {
                List<Double> ps = new ArrayList<>();
                collectByKeys(root, new String[]{"todayprofit", "today_profit", "dayprofit",
                        "jinriyingkui", "当日盈亏", "今日盈亏", "今日涨跌", "todayincome"}, ps);
                if (!ps.isEmpty()) {
                    double sum = 0;
                    for (double v : ps) sum += v;
                    profit = sum;
                }
            }
            if (pct == null) {
                List<Double> ps = new ArrayList<>();
                collectByKeys(root, new String[]{"todayprofitrate", "today_profit_rate",
                        "dayprofitrate", "当日收益率", "今日涨跌幅", "todayrate"}, ps);
                if (!ps.isEmpty()) pct = ps.get(0);
            }
        }
        if (total == null || total <= 0) return null;
        Snapshot s = new Snapshot();
        s.totalAsset = total;
        s.todayProfit = profit;
        s.todayProfitPct = pct;
        return s;
    }

    private static void collectByKeys(Object node, String[] keys, List<Double> out) {
        if (node instanceof JSONObject) {
            JSONObject obj = (JSONObject) node;
            Iterator<String> it = obj.keys();
            while (it.hasNext()) {
                String k = it.next();
                Object v = obj.opt(k);
                String lk = k.toLowerCase(Locale.ROOT).replace("-", "").replace(" ", "");
                for (String key : keys) {
                    if (lk.equals(key) || lk.contains(key)) {
                        Double d = toDouble(v);
                        if (d != null) { out.add(d); break; }
                    }
                }
                collectByKeys(v, keys, out);
            }
        } else if (node instanceof JSONArray) {
            JSONArray arr = (JSONArray) node;
            for (int i = 0; i < arr.length(); i++) collectByKeys(arr.opt(i), keys, out);
        }
    }

    private static Double toDouble(Object v) {
        if (v instanceof Number) return ((Number) v).doubleValue();
        if (v instanceof String) {
            try {
                return Double.parseDouble(((String) v).replace(",", "").replace("%", "").trim());
            } catch (Exception ignored) { return null; }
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
        String t = s.trim();
        return t.length() > 200 ? t.substring(0, 200) : t;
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
