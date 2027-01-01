package com.example.budgetapp.security;

import android.content.Context;
import android.database.Cursor;
import android.util.Log;

import net.zetetic.database.sqlcipher.SQLiteDatabase;
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;

/**
 * Room 数据库 SQLCipher 加密的密钥与迁移管理。
 *
 * 密钥方案：随机生成 32 字节数据库口令，经 Android Keystore
 * （{@link SecurityStore} / SecurePrefsHelper）加密保管，用户无需输密码。
 * 数据库文件被拷走、备份泄露时无法读出账目；Root 且设备已解锁时
 * 攻击者仍可借 Keystore 解密，这一点无法靠本地加密根除。
 *
 * 迁移保数据：检测到明文旧库时，先 checkpoint 并留一份本地明文备份，
 * 再用 sqlcipher_export 导出到加密临时库，校验 integrity_check 与
 * user_version 后才原子换位；任一步失败都回滚为原明文库并降级明文打开，
 * 下次启动重试，绝不触发清库。加密库首次成功打开后删除明文备份，
 * 避免明文副本长期留在设备上抵消加密效果。
 */
public final class DatabaseEncryptionManager {
    private static final String TAG = "DbEncryption";
    private static final byte[] SQLITE_MAGIC =
            "SQLite format 3\0".getBytes(StandardCharsets.US_ASCII);
    private static volatile boolean libraryLoaded = false;

    private DatabaseEncryptionManager() {}

    private static void loadLibrary() {
        if (!libraryLoaded) {
            synchronized (DatabaseEncryptionManager.class) {
                if (!libraryLoaded) {
                    System.loadLibrary("sqlcipher");
                    libraryLoaded = true;
                }
            }
        }
    }

    private static File plainBackupFile(Context context, String dbName) {
        return new File(context.getDatabasePath(dbName).getParentFile(),
                dbName + ".plain.bak");
    }

    private static boolean isPlaintextDatabase(File dbFile) {
        if (dbFile == null || !dbFile.exists() || dbFile.length() < SQLITE_MAGIC.length) {
            return false;
        }
        try (FileInputStream fis = new FileInputStream(dbFile)) {
            byte[] head = new byte[SQLITE_MAGIC.length];
            int read = 0;
            while (read < head.length) {
                int n = fis.read(head, read, head.length - read);
                if (n == -1) break;
                read += n;
            }
            if (read < head.length) return false;
            for (int i = 0; i < head.length; i++) {
                if (head[i] != SQLITE_MAGIC[i]) return false;
            }
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "读取数据库文件头失败", t);
            return false;
        }
    }

    /**
     * 在 Room builder 之前调用：完成必要的明文→加密迁移，
     * 返回 SQLCipher 的 SupportOpenHelperFactory。
     *
     * @return factory；迁移失败降级明文打开时返回 null（数据不丢，下次重试）
     * @throws IllegalStateException 加密库已存在但口令缺失/解密失败，
     *         此时绝不能生成新口令或重建空库，必须停下来保护数据
     */
    public static synchronized SupportOpenHelperFactory prepareFactory(
            Context context, String dbName) {
        Context appCtx = context.getApplicationContext();
        loadLibrary();
        File dbFile = appCtx.getDatabasePath(dbName);
        boolean exists = dbFile.exists() && dbFile.length() > 0;
        boolean plaintext = exists && isPlaintextDatabase(dbFile);

        SecurityStore.DbPassphraseResult stored =
                SecurityStore.readDbPassphrase(appCtx, dbName);
        String passphrase = stored.passphrase;

        if (exists && !plaintext) {
            // 已是加密库：口令必须可用，否则宁可报错也不能动数据
            if (stored.decryptFailed || passphrase == null || passphrase.isEmpty()) {
                throw new IllegalStateException(
                        "数据库已加密但密钥暂时不可用，请重启应用或检查系统锁屏/Keystore 状态；"
                                + "为保护数据已中止打开，未做任何修改");
            }
            return new SupportOpenHelperFactory(passphrase.getBytes(StandardCharsets.UTF_8));
        }

        if (passphrase == null || passphrase.isEmpty()) {
            if (stored.decryptFailed) {
                // 有密文但解不开：生成新口令会覆盖旧密文，若旧库其实已加密将永久锁死
                if (plaintext) {
                    Log.w(TAG, "数据库口令解密失败且库为明文，降级明文打开，下次重试");
                    SecurityStore.setDbEncryptionFailed(appCtx, true);
                    return null;
                }
                throw new IllegalStateException(
                        "数据库密钥解密失败，为保护数据已中止打开，未做任何修改");
            }
            passphrase = SecurityStore.generateAndStoreDbPassphrase(appCtx, dbName);
        }

        if (!exists) {
            // 全新安装：Room 将直接创建加密库
            SecurityStore.setDbEncryptionFailed(appCtx, false);
            return new SupportOpenHelperFactory(passphrase.getBytes(StandardCharsets.UTF_8));
        }

        // 明文旧库 → 加密迁移
        try {
            migratePlaintextToEncrypted(appCtx, dbFile, dbName, passphrase);
            SecurityStore.setDbEncryptionFailed(appCtx, false);
            Log.i(TAG, "数据库已迁移为 SQLCipher 加密: " + dbName);
            return new SupportOpenHelperFactory(passphrase.getBytes(StandardCharsets.UTF_8));
        } catch (Throwable t) {
            Log.e(TAG, "数据库加密迁移失败，回滚明文打开（数据未丢，下次启动重试）", t);
            rollbackToPlaintext(appCtx, dbFile, dbName);
            SecurityStore.setDbEncryptionFailed(appCtx, true);
            return null;
        }
    }

    /**
     * 加密库经 Room 成功打开后调用：删除迁移时留下的明文备份，
     * 避免明文副本长期存在。若进程在删除前被杀，下次成功打开时会再删。
     */
    public static void confirmOpenAndCleanup(Context context, String dbName) {
        File bak = plainBackupFile(context.getApplicationContext(), dbName);
        if (bak.exists()) {
            //noinspection ResultOfMethodCallIgnored
            bak.delete();
            deleteSidecars(bak);
            Log.i(TAG, "已删除迁移明文备份: " + bak.getName());
        }
    }

    /** Room 打开加密库失败时回滚到明文备份（若存在），返回是否已回滚。 */
    public static synchronized boolean rollbackToPlaintextIfBackupExists(
            Context context, String dbName) {
        Context appCtx = context.getApplicationContext();
        File bak = plainBackupFile(appCtx, dbName);
        if (!bak.exists()) return false;
        File dbFile = appCtx.getDatabasePath(dbName);
        rollbackToPlaintext(appCtx, dbFile, dbName);
        SecurityStore.setDbEncryptionFailed(appCtx, true);
        return true;
    }

    private static void migratePlaintextToEncrypted(
            Context context, File dbFile, String dbName, String passphrase) throws Exception {
        // 1) checkpoint WAL，确保主文件包含全部已提交数据
        checkpointPlaintext(dbFile);

        // 2) 留一份本地明文备份（迁移成功且 Room 打开确认后删除）
        File bak = plainBackupFile(context, dbName);
        copyFile(dbFile, bak);

        // 3) 先建加密临时空库，再 ATTACH 明文库 sqlcipher_export 进来
        //    （空口令打开即明文模式，KEY '' 表示 attached 库不加密）
        File tmp = new File(dbFile.getParentFile(), dbName + ".enc.tmp");
        deleteWithSidecars(tmp);
        int userVersion;
        SQLiteDatabase plain = SQLiteDatabase.openOrCreateDatabase(
                dbFile, "", null, null, null);
        try {
            userVersion = queryInt(plain, "PRAGMA user_version");
        } finally {
            plain.close();
        }
        SQLiteDatabase.openOrCreateDatabase(tmp, passphrase, null, null, null).close();
        SQLiteDatabase enc = SQLiteDatabase.openOrCreateDatabase(
                tmp, passphrase, null, null, null);
        try {
            enc.execSQL("ATTACH DATABASE ? AS plaintext KEY ''",
                    new Object[]{dbFile.getAbsolutePath()});
            try {
                Cursor c = enc.rawQuery("SELECT sqlcipher_export('main', 'plaintext')", null);
                try {
                    c.moveToFirst();
                } finally {
                    c.close();
                }
                // sqlcipher_export 不复制 user_version，手动同步，Room 靠它判断迁移
                enc.execSQL("PRAGMA user_version = " + userVersion);
            } finally {
                enc.execSQL("DETACH DATABASE plaintext");
            }
        } finally {
            enc.close();
        }

        // 4) 校验加密库可打开、完整性 OK、版本一致
        verifyEncrypted(tmp, passphrase, userVersion);

        // 5) 原子换位：清 sidecar 后临时库改名为正式库
        deleteSidecars(dbFile);
        if (!tmp.renameTo(dbFile)) {
            copyFile(tmp, dbFile);
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
        }
        deleteSidecars(tmp);
    }

    private static void checkpointPlaintext(File dbFile) {
        android.database.sqlite.SQLiteDatabase db = null;
        try {
            db = android.database.sqlite.SQLiteDatabase.openDatabase(
                    dbFile.getAbsolutePath(), null,
                    android.database.sqlite.SQLiteDatabase.OPEN_READWRITE);
            Cursor c = db.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null);
            if (c != null) {
                c.moveToFirst();
                c.close();
            }
        } catch (Throwable t) {
            Log.w(TAG, "WAL checkpoint 失败（继续迁移，备份含主文件）", t);
        } finally {
            if (db != null) db.close();
        }
    }

    private static void verifyEncrypted(File tmp, String passphrase, int expectedVersion)
            throws Exception {
        SQLiteDatabase enc = SQLiteDatabase.openOrCreateDatabase(
                tmp, passphrase, null, null, null);
        try {
            String integrity = queryString(enc, "PRAGMA integrity_check");
            if (!"ok".equalsIgnoreCase(integrity)) {
                throw new IllegalStateException("加密库完整性校验失败: " + integrity);
            }
            int version = queryInt(enc, "PRAGMA user_version");
            if (version != expectedVersion) {
                throw new IllegalStateException(
                        "加密库 user_version 不一致: " + version + " != " + expectedVersion);
            }
            // Room 身份表必须存在，否则 Room 会判定库损坏
            int identity = queryInt(enc,
                    "SELECT COUNT(*) FROM sqlite_master WHERE type='table' AND name='room_master_table'");
            if (identity <= 0 && expectedVersion > 0) {
                throw new IllegalStateException("加密库缺少 room_master_table，迁移中止");
            }
        } finally {
            enc.close();
        }
    }

    private static void rollbackToPlaintext(Context context, File dbFile, String dbName) {
        try {
            File bak = plainBackupFile(context, dbName);
            File tmp = new File(dbFile.getParentFile(), dbName + ".enc.tmp");
            deleteWithSidecars(tmp);
            if (bak.exists() && bak.length() > 0) {
                deleteSidecars(dbFile);
                copyFile(bak, dbFile);
                // 保留 .plain.bak 以便排查；下次迁移成功打开后会清理
                Log.w(TAG, "已回滚到明文数据库备份");
            }
        } catch (Throwable t) {
            Log.e(TAG, "回滚明文数据库失败", t);
        }
    }

    private static int queryInt(SQLiteDatabase db, String sql) {
        Cursor c = db.rawQuery(sql, null);
        try {
            return c.moveToFirst() ? c.getInt(0) : 0;
        } finally {
            c.close();
        }
    }

    private static String queryString(SQLiteDatabase db, String sql) {
        Cursor c = db.rawQuery(sql, null);
        try {
            return c.moveToFirst() ? c.getString(0) : "";
        } finally {
            c.close();
        }
    }

    private static void copyFile(File src, File dst) throws Exception {
        File parent = dst.getParentFile();
        if (parent != null && !parent.exists()) {
            //noinspection ResultOfMethodCallIgnored
            parent.mkdirs();
        }
        try (FileInputStream fis = new FileInputStream(src);
             FileOutputStream fos = new FileOutputStream(dst)) {
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = fis.read(buf)) != -1) {
                fos.write(buf, 0, n);
            }
            fos.flush();
            fos.getFD().sync();
        }
    }

    private static void deleteSidecars(File dbFile) {
        //noinspection ResultOfMethodCallIgnored
        new File(dbFile.getAbsolutePath() + "-wal").delete();
        //noinspection ResultOfMethodCallIgnored
        new File(dbFile.getAbsolutePath() + "-shm").delete();
        //noinspection ResultOfMethodCallIgnored
        new File(dbFile.getAbsolutePath() + "-journal").delete();
    }

    private static void deleteWithSidecars(File dbFile) {
        deleteSidecars(dbFile);
        //noinspection ResultOfMethodCallIgnored
        dbFile.delete();
    }
}
