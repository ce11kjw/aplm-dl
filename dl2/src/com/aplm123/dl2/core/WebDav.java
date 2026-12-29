package com.aplm123.dl2.core;

import android.util.Base64;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/** 只做配置文件的上传和下载。地址末尾没有文件名时，固定写成 aplm-dl.properties。 */
public final class WebDav {

    private static final String FILE = "aplm-dl.properties";

    private WebDav() {}

    public static String fileUrl(String raw) {
        String url = raw == null ? "" : raw.trim();
        if (url.length() == 0) throw new IllegalArgumentException("先填地址");
        if (!url.startsWith("http://") && !url.startsWith("https://")) url = "https://" + url;
        while (url.endsWith("/")) url = url.substring(0, url.length() - 1);
        if (!url.endsWith(".properties")) url = url + "/" + FILE;
        return url;
    }

    public static void upload(String raw, String user, String pass, byte[] body) throws Exception {
        String url = fileUrl(raw);
        int code = send("PUT", url, user, pass, body);
        if (code == 404 || code == 409) {
            send("MKCOL", parent(url), user, pass, null);
            code = send("PUT", url, user, pass, body);
        }
        if (code / 100 != 2) throw new java.io.IOException("上传失败 HTTP " + code);
    }

    public static byte[] download(String raw, String user, String pass) throws Exception {
        String url = fileUrl(raw);
        HttpURLConnection c = open("GET", url, user, pass);
        int code = c.getResponseCode();
        if (code / 100 != 2) throw new java.io.IOException("下载失败 HTTP " + code);
        InputStream in = c.getInputStream();
        try {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                bos.write(buf, 0, n);
                if (bos.size() > 1024 * 1024) throw new java.io.IOException("文件过大");
            }
            return bos.toByteArray();
        } finally {
            try { in.close(); } catch (Throwable ignored) { }
            c.disconnect();
        }
    }

    private static int send(String method, String url, String user, String pass, byte[] body) throws Exception {
        HttpURLConnection c = open(method, url, user, pass);
        try {
            if (body != null) {
                c.setDoOutput(true);
                c.setFixedLengthStreamingMode(body.length);
                OutputStream out = c.getOutputStream();
                try {
                    out.write(body);
                } finally {
                    try { out.close(); } catch (Throwable ignored) { }
                }
            }
            return c.getResponseCode();
        } finally {
            c.disconnect();
        }
    }

    private static HttpURLConnection open(String method, String url, String user, String pass) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(20000);
        c.setRequestMethod(method);
        c.setInstanceFollowRedirects(false);
        if (user != null && user.length() > 0) {
            String token = user + ":" + (pass == null ? "" : pass);
            String basic = Base64.encodeToString(token.getBytes("UTF-8"), Base64.NO_WRAP);
            c.setRequestProperty("Authorization", "Basic " + basic);
        }
        return c;
    }

    private static String parent(String fileUrl) {
        int slash = fileUrl.lastIndexOf('/');
        int scheme = fileUrl.indexOf("://");
        if (slash < 0 || (scheme >= 0 && slash < scheme + 3)) return fileUrl;
        return fileUrl.substring(0, slash);
    }
}
