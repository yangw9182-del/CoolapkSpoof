package com.coolapk.spoof;

import org.mindrot.jbcrypt.BCrypt;

import java.security.MessageDigest;
import java.util.Base64;

final class V3Token {
    private static final String ALPH = "./ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";

    private static String md5hex(String s) {
        try {
            return md5hexB(s.getBytes("UTF-8"));
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static String md5hexB(byte[] b) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            byte[] d = md.digest(b);
            StringBuilder sb = new StringBuilder();
            for (byte x : d) sb.append(String.format("%02x", x & 0xff));
            return sb.toString();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static String b64(byte[] b, boolean pad) {
        String s = Base64.getEncoder().encodeToString(b);
        if (!pad) s = s.replace("=", "");
        return s;
    }

    /** returns {token, timestamp} */
    static synchronized Object[] getToken(String device, int appCode) {
        // cache per unique (device, appCode) for ~50 seconds to keep CPU low
        long now = System.currentTimeMillis() / 1000L;
        if (cacheToken != null && now - cacheTs < 50 && cacheApp == appCode && cacheDev.equals(device)) {
            return new Object[]{cacheToken, cacheTs};
        }
        int baseTs = (int) now;
        for (int off = 0; off < 16; off++) {
            int t = baseTs + off;
            try {
                Object[] r = gen(device, appCode, t);
                if (r != null) {
                    cacheToken = (String) r[0];
                    cacheTs = t;
                    cacheApp = appCode;
                    cacheDev = device;
                    return r;
                }
            } catch (Exception ignored) {
            }
        }
        return null;
    }

    private static volatile String cacheToken;
    private static volatile int cacheTs;
    private static volatile int cacheApp;
    private static volatile String cacheDev = "";

    public static Object[] gen(String device, int appCode, int t) throws Exception {
        int start = ((t + appCode) % 100) * 4 + 0x80;
        byte[] win = new byte[0x80];
        for (int i = 0; i < 0x80; i++) win[i] = (byte) AuthBlob.STREAM[start + i];
        byte[] frag = Base64.getDecoder().decode(new String(win, "US-ASCII"));
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
        bos.write("com.coolapk.market&".getBytes("UTF-8"));
        bos.write(frag);
        bos.write(("&" + md5hex(device) + "&" + t + "&" + appCode).getBytes("UTF-8"));
        byte[] payloadB = bos.toByteArray();
        String password = md5hex(Base64.getEncoder().encodeToString(payloadB));
        String payloadMd5 = md5hexB(payloadB);
        String seed = b64((Integer.toHexString(t) + "/" + payloadMd5).getBytes("UTF-8"), true);
        String salt = seed.replace('+', '.').substring(0, 22);
        char last = salt.charAt(21);
        int idx = ALPH.indexOf(last);
        if (idx < 0) return null;
        salt = salt.substring(0, 21) + ALPH.charAt(idx & 0x30);
        String hash = BCrypt.hashpw(password, "$2a$04$" + salt);
        if (hash.startsWith("$2a$") || hash.startsWith("$2b$")) hash = "$2y$" + hash.substring(4);
        String token = "v3" + b64(hash.getBytes("UTF-8"), false);
        return new Object[]{token, t};
    }
}
