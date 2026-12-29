package com.aplm123.dl2.core;

import android.content.Context;
import android.content.pm.ApplicationInfo;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * 在宿主 APK 的 dex 里，按「方法体里的字符串常量」找回类名和方法名。
 * 混淆后的类名每版都变，日志串和协议字段名不变。
 */
public final class DexFind {

    public static final class Hit {
        public final String className;
        public final String method;
        public final int params;

        Hit(String className, String method, int params) {
            this.className = className;
            this.method = method;
            this.params = params;
        }
    }

    private DexFind() {}

    /** 基座包和分包。TikTok / X 的类经常在 split 里。 */
    public static List<String> hostApks(Context ctx) {
        List<String> out = new ArrayList<String>();
        if (ctx == null) return out;
        try {
            ApplicationInfo ai = ctx.getApplicationInfo();
            if (ai == null) return out;
            if (ai.sourceDir != null) out.add(ai.sourceDir);
            if (ai.splitSourceDirs != null) {
                for (String s : ai.splitSourceDirs) {
                    if (s != null) out.add(s);
                }
            }
        } catch (Throwable ignored) { }
        return out;
    }

    public static List<Hit> methods(String apk, String literal) {
        return methods(apk, literal, null, 8);
    }

    /** methodName 非空时只收这个方法名。limit 是最多几条。 */
    public static List<Hit> methods(String apk, String literal, String methodName, int limit) {
        if (apk == null || literal == null || literal.length() == 0) return Collections.emptyList();
        if (limit < 1) limit = 1;
        List<Hit> out = new ArrayList<Hit>();
        ZipFile zip = null;
        try {
            zip = new ZipFile(apk);
            java.util.Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry e = entries.nextElement();
                String name = e.getName();
                if (name == null || !name.endsWith(".dex") || name.contains("/")) continue;
                byte[] dex = read(zip.getInputStream(e));
                if (indexOf(dex, literal.getBytes("UTF-8")) < 0) continue;
                scan(dex, literal, out, methodName, limit);
                if (out.size() >= limit) break;
            }
        } catch (Throwable t) {
            L.w("dex", "扫描失败 " + literal, t);
        } finally {
            if (zip != null) try { zip.close(); } catch (Throwable ignored) { }
        }
        return out;
    }

    private static byte[] read(InputStream in) throws java.io.IOException {
        try {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            return bos.toByteArray();
        } finally {
            try { in.close(); } catch (Throwable ignored) { }
        }
    }

    private static void scan(byte[] b, String literal, List<Hit> out, String methodName, int limit) {
        if (b.length < 112 || b[0] != 'd') return;
        int stringIds = u32(b, 56);
        int stringOff = u32(b, 60);
        String[] strings = new String[stringIds];
        int target = -1;
        for (int i = 0; i < stringIds; i++) {
            int p = u32(b, stringOff + i * 4);
            int[] np = uleb(b, p);
            strings[i] = mutf(b, np[1]);
            if (target < 0 && literal.equals(strings[i])) target = i;
        }
        if (target < 0) return;
        int typeIds = u32(b, 64);
        int typeOff = u32(b, 68);
        String[] types = new String[typeIds];
        for (int i = 0; i < typeIds; i++) types[i] = strings[u32(b, typeOff + i * 4)];
        int protoIds = u32(b, 72);
        int protoOff = u32(b, 76);
        int[] paramCount = new int[protoIds];
        for (int i = 0; i < protoIds; i++) {
            int list = u32(b, protoOff + i * 12 + 8);
            paramCount[i] = list == 0 ? 0 : u32(b, list);
        }
        int methodIds = u32(b, 88);
        int methodOff = u32(b, 92);
        int[] mClass = new int[methodIds];
        int[] mProto = new int[methodIds];
        int[] mName = new int[methodIds];
        for (int i = 0; i < methodIds; i++) {
            int o = methodOff + i * 8;
            mClass[i] = u16(b, o);
            mProto[i] = u16(b, o + 2);
            mName[i] = u32(b, o + 4);
        }
        int classIds = u32(b, 96);
        int classOff = u32(b, 100);
        for (int i = 0; i < classIds && out.size() < limit; i++) {
            int data = u32(b, classOff + i * 32 + 24);
            if (data == 0) continue;
            String cls = dot(types[u32(b, classOff + i * 32)]);
            int[] st = uleb(b, data);
            int sf = st[0];
            st = uleb(b, st[1]);
            int inf = st[0];
            st = uleb(b, st[1]);
            int dm = st[0];
            st = uleb(b, st[1]);
            int vm = st[0];
            int p = st[1];
            for (int k = 0; k < sf + inf; k++) {
                p = uleb(b, p)[1];
                p = uleb(b, p)[1];
            }
            int midx = 0;
            for (int pass = 0; pass < 2; pass++) {
                int cnt = pass == 0 ? dm : vm;
                midx = 0;
                for (int k = 0; k < cnt; k++) {
                    int[] d = uleb(b, p); p = d[1]; midx += d[0];
                    p = uleb(b, p)[1];
                    int[] c = uleb(b, p); p = c[1];
                    if (midx >= methodIds) continue;
                    if (usesString(b, c[0], target) && out.size() < limit) {
                        String mn = strings[mName[midx]];
                        if (methodName != null && !methodName.equals(mn)) continue;
                        out.add(new Hit(cls, mn, paramCount[mProto[midx]]));
                    }
                }
            }
        }
    }

    private static boolean usesString(byte[] b, int codeOff, int target) {
        if (codeOff <= 0 || codeOff + 16 > b.length) return false;
        int n = u32(b, codeOff + 12);
        int ins = codeOff + 16;
        int i = 0;
        int guard = 0;
        while (i < n && guard++ < 100000) {
            if (ins + (i + 1) * 2 > b.length) return false;
            int op = u16(b, ins + i * 2) & 0xff;
            if (op == 0x1a) {
                if (u16(b, ins + (i + 1) * 2) == target) return true;
                i += 2;
            } else if (op == 0x1b) {
                if (ins + (i + 3) * 2 > b.length) return false;
                if (u32(b, ins + (i + 1) * 2) == target) return true;
                i += 3;
            } else {
                i += width(op);
            }
        }
        return false;
    }

    private static String dot(String desc) {
        if (desc == null) return "";
        String s = desc;
        if (s.startsWith("L") && s.endsWith(";")) s = s.substring(1, s.length() - 1);
        return s.replace('/', '.');
    }

    private static String mutf(byte[] b, int p) {
        int end = p;
        while (end < b.length && b[end] != 0) end++;
        try {
            return new String(b, p, end - p, "UTF-8");
        } catch (Throwable t) {
            return "";
        }
    }

    private static int indexOf(byte[] data, byte[] needle) {
        if (needle.length == 0 || data.length < needle.length) return -1;
        outer:
        for (int i = 0; i <= data.length - needle.length; i++) {
            for (int j = 0; j < needle.length; j++) {
                if (data[i + j] != needle[j]) continue outer;
            }
            return i;
        }
        return -1;
    }

    private static int u32(byte[] b, int o) {
        return (b[o] & 0xff) | ((b[o + 1] & 0xff) << 8)
                | ((b[o + 2] & 0xff) << 16) | ((b[o + 3] & 0xff) << 24);
    }

    private static int u16(byte[] b, int o) {
        return (b[o] & 0xff) | ((b[o + 1] & 0xff) << 8);
    }

    /** @return [value, nextOffset] */
    private static int[] uleb(byte[] b, int o) {
        int r = 0;
        int s = 0;
        while (o < b.length) {
            int x = b[o++] & 0xff;
            r |= (x & 0x7f) << s;
            if ((x & 0x80) == 0) break;
            s += 7;
        }
        return new int[]{ r, o };
    }

    private static int width(int op) {
        switch (op) {
            case 0x00: case 0x01: case 0x04: case 0x07:
            case 0x0a: case 0x0b: case 0x0c: case 0x0d: case 0x0e: case 0x0f:
            case 0x10: case 0x11: case 0x12: case 0x1f: case 0x28:
            case 0x7b: case 0x7c: case 0x7d: case 0x7e: case 0x7f:
            case 0x80: case 0x81: case 0x82: case 0x83: case 0x84: case 0x85:
            case 0x86: case 0x87: case 0x88: case 0x89: case 0x8a: case 0x8b:
            case 0x8c: case 0x8d: case 0x8e: case 0x8f:
            case 0xb0: case 0xb1: case 0xb2: case 0xb3: case 0xb4: case 0xb5:
            case 0xb6: case 0xb7: case 0xb8: case 0xb9: case 0xba: case 0xbb:
            case 0xbc: case 0xbd: case 0xbe: case 0xbf:
            case 0xc0: case 0xc1: case 0xc2: case 0xc3: case 0xc4: case 0xc5:
            case 0xc6: case 0xc7: case 0xc8: case 0xc9: case 0xca: case 0xcb:
            case 0xcc: case 0xcd: case 0xce: case 0xcf:
                return 1;
            case 0x03: case 0x06: case 0x09: case 0x14: case 0x17:
            case 0x1b:
            case 0x24: case 0x25: case 0x26: case 0x2a: case 0x2b: case 0x2c:
                return 3;
            case 0x18:
                return 5;
            case 0x6e: case 0x6f: case 0x70: case 0x71: case 0x72:
            case 0x74: case 0x75: case 0x76: case 0x77: case 0x78:
            case 0xe3: case 0xfc: case 0xfd:
                return 3;
            case 0xfa: case 0xfb:
                return 4;
            default:
                return 2;
        }
    }
}
