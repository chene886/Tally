package com.example.budgetapp.security;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;

import com.example.budgetapp.util.SecurePrefsHelper;

import java.security.SecureRandom;

/**
 * 本机安全凭据保管：备份口令与数据库加密口令统一存放在独立的
 * {@code tally_security_prefs} 中，值经 {@link SecurePrefsHelper}
 * （Android Keystore AES-256-GCM）加密，绝不明文落盘。
 *
 * 该偏好文件被 BackupManager 排除在备份之外（见 isExcludedPrefName），
 * 且其中所有值均为 ENC_V1: 密文，序列化时也会被跳过，双重保险，
 * 避免口令随备份包外泄或跨设备恢复时被覆盖清零。
 */
public final class SecurityStore {
    public static final String PREFS_NAME = "tally_security_prefs";
    private static final String KEY_BACKUP_PASSPHRASE = "backup_passphrase";
    private static final String KEY_DB_PASSPHRASE_PREFIX = "db_passphrase_";
    private static final String KEY_DB_ENCRYPTION_FAILED = "db_encryption_failed";

    private SecurityStore() {}

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    // ------------------------------------------------------------------
    // 备份口令
    // ------------------------------------------------------------------

    /** 返回已设置的备份口令；未设置或解密临时失败时返回空串。 */
    public static String getBackupPassphrase(Context context) {
        SecurePrefsHelper.SecretReadResult r =
                SecurePrefsHelper.readSecret(prefs(context), KEY_BACKUP_PASSPHRASE);
        return r.decryptFailed ? "" : r.value;
    }

    public static boolean hasBackupPassphrase(Context context) {
        String raw = prefs(context).getString(KEY_BACKUP_PASSPHRASE, "");
        return raw != null && !raw.isEmpty();
    }

    /** 设置/修改备份口令；传空串表示清除（之后导出恢复明文备份）。 */
    public static void setBackupPassphrase(Context context, String passphrase) {
        SharedPreferences.Editor editor = prefs(context).edit();
        if (passphrase == null || passphrase.isEmpty()) {
            editor.remove(KEY_BACKUP_PASSPHRASE);
        } else {
            SecurePrefsHelper.putSecret(editor, KEY_BACKUP_PASSPHRASE, passphrase);
        }
        editor.commit();
    }

    // ------------------------------------------------------------------
    // 数据库加密口令
    // ------------------------------------------------------------------

    public static final class DbPassphraseResult {
        public final String passphrase;
        /** 已存密文但本次解密失败（Keystore 临时抖动），调用方不得生成新口令覆盖。 */
        public final boolean decryptFailed;

        DbPassphraseResult(String passphrase, boolean decryptFailed) {
            this.passphrase = passphrase;
            this.decryptFailed = decryptFailed;
        }
    }

    /** 读取已存数据库口令；从未生成过时 passphrase 为空串。 */
    public static DbPassphraseResult readDbPassphrase(Context context, String dbName) {
        SecurePrefsHelper.SecretReadResult r = SecurePrefsHelper.readSecret(
                prefs(context), KEY_DB_PASSPHRASE_PREFIX + dbName);
        return new DbPassphraseResult(r.value, r.decryptFailed);
    }

    /**
     * 生成并持久化随机数据库口令（32 字节 SecureRandom，Base64）。
     * 仅在确认尚无已存口令时调用；写入后回读校验，确保密文真的落盘，
     * 否则抛异常阻止继续加密，避免「库已加密但口令没存住」的数据锁死。
     */
    public static String generateAndStoreDbPassphrase(Context context, String dbName) {
        byte[] raw = new byte[32];
        new SecureRandom().nextBytes(raw);
        String passphrase = Base64.encodeToString(raw, Base64.NO_WRAP);
        SharedPreferences p = prefs(context);
        SharedPreferences.Editor editor = p.edit();
        SecurePrefsHelper.putSecret(editor, KEY_DB_PASSPHRASE_PREFIX + dbName, passphrase);
        if (!editor.commit()) {
            throw new IllegalStateException("数据库加密口令保存失败，已中止加密以保护数据");
        }
        String stored = p.getString(KEY_DB_PASSPHRASE_PREFIX + dbName, "");
        if (!SecurePrefsHelper.isEncryptedValue(stored)) {
            // SecurePrefsHelper 在 Keystore 不可用时会回退明文；数据库口令绝不允许明文落盘
            p.edit().remove(KEY_DB_PASSPHRASE_PREFIX + dbName).commit();
            throw new IllegalStateException("Keystore 不可用，数据库加密口令无法安全保存，已中止加密");
        }
        DbPassphraseResult back = readDbPassphrase(context, dbName);
        if (back.decryptFailed || !passphrase.equals(back.passphrase)) {
            throw new IllegalStateException("数据库加密口令回读校验失败，已中止加密以保护数据");
        }
        return passphrase;
    }

    public static void setDbEncryptionFailed(Context context, boolean failed) {
        prefs(context).edit().putBoolean(KEY_DB_ENCRYPTION_FAILED, failed).apply();
    }

    public static boolean isDbEncryptionFailed(Context context) {
        return prefs(context).getBoolean(KEY_DB_ENCRYPTION_FAILED, false);
    }
}
