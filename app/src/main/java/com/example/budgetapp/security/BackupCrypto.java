package com.example.budgetapp.security;

import java.io.BufferedInputStream;
import java.io.EOFException;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Arrays;

import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.CipherInputStream;
import javax.crypto.CipherOutputStream;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * 备份文件口令加密：对整个备份 ZIP 字节流做 AES-256-GCM 加密，
 * 密钥由用户口令经 PBKDF2-HMAC-SHA256 派生，随机盐 + 随机 IV，
 * 文件头带魔数与版本标识，导入时可自动识别。
 *
 * 文件格式（大端）：
 *   magic "TALLYENC" (8B) | version (1B, =1) | iterations (4B)
 *   | saltLen (1B) | salt | ivLen (1B) | iv | AES-GCM 密文（含 16B tag）
 *
 * 解密先完整落到临时文件并校验 GCM tag，校验通过后才交给恢复流程，
 * 避免口令错误/文件损坏时半途恢复污染现有数据。
 */
public final class BackupCrypto {
    private static final byte[] MAGIC = "TALLYENC".getBytes(StandardCharsets.US_ASCII);
    private static final int VERSION = 1;
    private static final int PBKDF2_ITERATIONS = 310_000;
    private static final int SALT_BYTES = 16;
    private static final int IV_BYTES = 12;
    private static final int KEY_BITS = 256;
    private static final int TAG_BITS = 128;
    private static final int MAX_HEADER_FIELD = 64;

    private BackupCrypto() {}

    /** 备份已加密但口令缺失或错误，需要上层弹窗向用户索取口令后重试。 */
    public static final class BackupPasswordException extends Exception {
        /** true=已尝试的口令不正确；false=尚无可用口令。 */
        public final boolean wrongPassword;

        public BackupPasswordException(boolean wrongPassword) {
            super(wrongPassword
                    ? "备份口令不正确，无法解密该备份"
                    : "该备份已加密，需要输入备份口令");
            this.wrongPassword = wrongPassword;
        }
    }

    private static SecretKeySpec deriveKey(String passphrase, byte[] salt, int iterations)
            throws Exception {
        PBEKeySpec spec = new PBEKeySpec(
                passphrase.toCharArray(), salt, iterations, KEY_BITS);
        try {
            byte[] keyBytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                    .generateSecret(spec).getEncoded();
            return new SecretKeySpec(keyBytes, "AES");
        } finally {
            spec.clearPassword();
        }
    }

    /**
     * 写入加密文件头并返回加密输出流；调用方把 ZIP 写进返回的流，
     * 关闭该流即完成加密（tag 随之写出），底层流由调用方负责关闭顺序：
     * 先关返回流，再关底层流。
     */
    public static OutputStream encryptStream(OutputStream rawOut, String passphrase)
            throws Exception {
        SecureRandom random = new SecureRandom();
        byte[] salt = new byte[SALT_BYTES];
        byte[] iv = new byte[IV_BYTES];
        random.nextBytes(salt);
        random.nextBytes(iv);

        rawOut.write(MAGIC);
        rawOut.write(VERSION);
        writeInt(rawOut, PBKDF2_ITERATIONS);
        rawOut.write(salt.length);
        rawOut.write(salt);
        rawOut.write(iv.length);
        rawOut.write(iv);
        rawOut.flush();

        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE,
                deriveKey(passphrase, salt, PBKDF2_ITERATIONS),
                new GCMParameterSpec(TAG_BITS, iv));
        return new CipherOutputStream(rawOut, cipher);
    }

    /** 窥探流头是否为加密备份；不消费数据（依赖 mark/reset）。 */
    public static boolean isEncrypted(BufferedInputStream in) throws IOException {
        in.mark(MAGIC.length + 1);
        byte[] head = new byte[MAGIC.length];
        int read = 0;
        while (read < head.length) {
            int n = in.read(head, read, head.length - read);
            if (n == -1) break;
            read += n;
        }
        in.reset();
        return read == MAGIC.length && Arrays.equals(head, MAGIC);
    }

    /**
     * 解密整个流到临时文件并校验完整性。
     *
     * @throws BackupPasswordException 口令为空或不正确
     * @throws IOException             文件损坏/截断等其他错误
     */
    public static void decryptToFile(InputStream rawIn, String passphrase, File outFile)
            throws Exception {
        if (passphrase == null || passphrase.isEmpty()) {
            throw new BackupPasswordException(false);
        }
        byte[] magic = readFully(rawIn, MAGIC.length);
        if (!Arrays.equals(magic, MAGIC)) {
            throw new IOException("不是加密备份文件（文件头不匹配）");
        }
        int version = rawIn.read();
        if (version != VERSION) {
            throw new IOException("不支持的加密备份版本: " + version);
        }
        int iterations = readInt(rawIn);
        if (iterations <= 0 || iterations > 5_000_000) {
            throw new IOException("加密备份参数异常");
        }
        byte[] salt = readHeaderField(rawIn);
        byte[] iv = readHeaderField(rawIn);

        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE,
                deriveKey(passphrase, salt, iterations),
                new GCMParameterSpec(TAG_BITS, iv));

        try (CipherInputStream cin = new CipherInputStream(rawIn, cipher);
             FileOutputStream fos = new FileOutputStream(outFile)) {
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = cin.read(buf)) != -1) {
                fos.write(buf, 0, n);
            }
            fos.flush();
        } catch (IOException e) {
            // CipherInputStream 把 AEADBadTagException 包在 IOException 的 cause 里
            Throwable cause = e.getCause();
            if (cause instanceof AEADBadTagException) {
                throw new BackupPasswordException(true);
            }
            throw e;
        }
    }

    private static byte[] readHeaderField(InputStream in) throws IOException {
        int len = in.read();
        if (len <= 0 || len > MAX_HEADER_FIELD) {
            throw new IOException("加密备份文件头损坏");
        }
        return readFully(in, len);
    }

    private static byte[] readFully(InputStream in, int len) throws IOException {
        byte[] buf = new byte[len];
        int read = 0;
        while (read < len) {
            int n = in.read(buf, read, len - read);
            if (n == -1) throw new EOFException("加密备份文件不完整");
            read += n;
        }
        return buf;
    }

    private static void writeInt(OutputStream out, int v) throws IOException {
        out.write((v >>> 24) & 0xFF);
        out.write((v >>> 16) & 0xFF);
        out.write((v >>> 8) & 0xFF);
        out.write(v & 0xFF);
    }

    private static int readInt(InputStream in) throws IOException {
        byte[] b = readFully(in, 4);
        return ((b[0] & 0xFF) << 24) | ((b[1] & 0xFF) << 16)
                | ((b[2] & 0xFF) << 8) | (b[3] & 0xFF);
    }
}
