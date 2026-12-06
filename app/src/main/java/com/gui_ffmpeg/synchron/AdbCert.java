package com.gui_ffmpeg.synchron;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.RSAPublicKeySpec;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/**
 * 自己生成 adb 用的 RSA 密钥与自签 X.509 证书。
 * 不依赖 BouncyCastle / sun-security：证书用最小 DER(ASN.1) 手写编码。
 * adb 认证只需要「RSA 私钥 + 自签证书」，证书链本身不被校验。
 */
final class AdbCert {

    private AdbCert() {
    }

    /** 生成的密钥与证书 */
    static final class Material {
        PrivateKey privateKey;
        PublicKey publicKey;
        X509Certificate certificate;
        byte[] pkcs8;
        byte[] certDer;
        byte[] publicKeyBlob;
    }

    /** 生成新的 2048 位 RSA 密钥 + 自签证书（SHA256withRSA） */
    static Material generate(String cn) throws Exception {
        java.security.KeyPairGenerator kpg = java.security.KeyPairGenerator.getInstance("RSA");
        kpg.initialize(2048, new SecureRandom());
        KeyPair kp = kpg.generateKeyPair();

        Material m = new Material();
        m.privateKey = kp.getPrivate();
        m.publicKey = kp.getPublic();
        m.pkcs8 = m.privateKey.getEncoded();
        m.certDer = buildSelfSignedCertificate(kp, cn);
        CertificateFactory cf = CertificateFactory.getInstance("X.509");
        m.certificate = (X509Certificate) cf.generateCertificate(new ByteArrayInputStream(m.certDer));
        m.publicKeyBlob = m.certificate.getPublicKey().getEncoded();
        return m;
    }

    /** 从已保存的 PVK/DER 恢复 */
    static Material restore(byte[] pkcs8, byte[] certDer, byte[] pubBlob) throws Exception {
        Material m = new Material();
        KeyFactory kf = KeyFactory.getInstance("RSA");
        m.privateKey = kf.generatePrivate(new PKCS8EncodedKeySpec(pkcs8));
        CertificateFactory cf = CertificateFactory.getInstance("X.509");
        m.certificate = (X509Certificate) cf.generateCertificate(new ByteArrayInputStream(certDer));
        m.publicKey = m.certificate.getPublicKey();
        m.pkcs8 = pkcs8;
        m.certDer = certDer;
        m.publicKeyBlob = pubBlob;
        return m;
    }

    /* ---------- 最小 DER 编码 ---------- */

    private static byte[] tlv(int tag, byte[] value) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(tag);
        int len = value.length;
        if (len < 0x80) {
            out.write(len);
        } else if (len <= 0xFF) {
            out.write(0x81);
            out.write(len);
        } else if (len <= 0xFFFF) {
            out.write(0x82);
            out.write((len >> 8) & 0xFF);
            out.write(len & 0xFF);
        } else {
            out.write(0x83);
            out.write((len >> 16) & 0xFF);
            out.write((len >> 8) & 0xFF);
            out.write(len & 0xFF);
        }
        out.write(value, 0, value.length);
        return out.toByteArray();
    }

    private static byte[] seq(byte[]... items) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] it : items) {
            out.write(it, 0, it.length);
        }
        return tlv(0x30, out.toByteArray());
    }

    private static byte[] set(byte[]... items) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] it : items) {
            out.write(it, 0, it.length);
        }
        return tlv(0x31, out.toByteArray());
    }

    private static byte[] intBytes(BigInteger v) {
        return tlv(0x02, v.toByteArray());
    }

    private static byte[] oid(String dotted) {
        String[] parts = dotted.split("\\.");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(Integer.parseInt(parts[0]) * 40 + Integer.parseInt(parts[1]));
        for (int i = 2; i < parts.length; i++) {
            long v = Long.parseLong(parts[i]);
            int shift = 0;
            while (v > 0x7FL) {
                v >>= 7;
                shift += 7;
            }
            // 反向写多字节 base128
            java.util.ArrayList<Integer> buf = new java.util.ArrayList<Integer>();
            long val = Long.parseLong(parts[i]);
            buf.add((int) (val & 0x7F));
            val >>= 7;
            while (val > 0) {
                buf.add((int) ((val & 0x7F) | 0x80));
                val >>= 7;
            }
            for (int k = buf.size() - 1; k >= 0; k--) {
                out.write(buf.get(k));
            }
        }
        return tlv(0x06, out.toByteArray());
    }

    private static byte[] utcTime(Date d) {
        SimpleDateFormat f = new SimpleDateFormat("yyMMddHHmmss'Z'", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        return tlv(0x17, f.format(d).getBytes(java.nio.charset.StandardCharsets.US_ASCII));
    }

    private static byte[] utf8(String s) {
        byte[] b = s.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        return tlv(0x0C, b);
    }

    /** 构造自签证书：tbsCertificate + AlgorithmIdentifier + 签名值 */
    private static byte[] buildSelfSignedCertificate(KeyPair kp, String cn) throws Exception {
        byte[] serial = intBytes(new BigInteger(64, new SecureRandom()).abs().add(BigInteger.ONE));
        byte[] sigAlg = seq(oid("1.2.840.113549.1.1.11"), tlv(0x05, new byte[0])); // sha256WithRSAEncryption
        byte[] issuer = seq(set(seq(oid("2.5.4.3"), utf8(cn))));                      // CN=...
        long now = System.currentTimeMillis();
        byte[] validity = seq(utcTime(new Date(now - 86400000L)),
                utcTime(new Date(now + 10L * 365 * 86400000L)));
        byte[] subject = issuer;
        byte[] subjectPublicKeyInfo = kp.getPublic().getEncoded();
        byte[] version = tlv(0xA0, intBytes(BigInteger.valueOf(2))); // v3

        byte[] tbs = seq(version, serial, sigAlg, issuer, validity, subject, subjectPublicKeyInfo);
        Signature signer = Signature.getInstance("SHA256withRSA");
        signer.initSign(kp.getPrivate());
        signer.update(tbs);
        byte[] sig = signer.sign();

        byte[] bitString = new byte[sig.length + 1];
        bitString[0] = 0; // unused bits
        System.arraycopy(sig, 0, bitString, 1, sig.length);
        return seq(tbs, sigAlg, tlv(0x03, bitString));
    }

    /** 从证书 DER 里取出 RSA 公钥（用于与 adb 公钥 blob 对照时使用） */
    static byte[] publicKeyFromCert(byte[] certDer) throws Exception {
        CertificateFactory cf = CertificateFactory.getInstance("X.509");
        X509Certificate c = (X509Certificate) cf.generateCertificate(new ByteArrayInputStream(certDer));
        java.security.interfaces.RSAPublicKey k = (java.security.interfaces.RSAPublicKey) c.getPublicKey();
        RSAPublicKeySpec spec = new RSAPublicKeySpec(k.getModulus(), k.getPublicExponent());
        return KeyFactory.getInstance("RSA").generatePublic(spec).getEncoded();
    }
}
