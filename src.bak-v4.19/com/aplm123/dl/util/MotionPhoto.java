package com.aplm123.dl.util;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;

/**
 * Android Motion Photo 合成：JPEG 尾部追加 MP4，并在 JPEG 里写 XMP 标记，
 * 让系统相册把它识别为「实况」而不是普通照片。
 *
 * 小米/OPPO/Google Photos 都读 GCamera:MicroVideo 这套字段：
 *   MicroVideo=1, MicroVideoOffset=<mp4 字节数>
 * 相册按「文件总长 - offset」定位视频起点。
 */
public final class MotionPhoto {
    private MotionPhoto() {}

    private static final byte[] XMP_ID = "http://ns.adobe.com/xap/1.0/\0".getBytes();

    /** JPEG 字节 + MP4 字节 → 写出一个 Motion Photo。 */
    public static void write(OutputStream out, byte[] jpeg, byte[] mp4) throws IOException {
        byte[] xmp = buildXmpSegment(mp4.length);
        int insertAt = xmpInsertPos(jpeg);
        out.write(jpeg, 0, insertAt);
        out.write(xmp);
        out.write(jpeg, insertAt, jpeg.length - insertAt);
        out.write(mp4);
        out.flush();
    }

    /**
     * XMP 段要插在 SOI(FFD8) 之后、且在已有 APPn 段之后，
     * 否则部分相册解析器会忽略它。返回可插入的字节偏移。
     */
    private static int xmpInsertPos(byte[] j) {
        if (j.length < 4 || (j[0] & 0xFF) != 0xFF || (j[1] & 0xFF) != 0xD8) {
            return Math.min(2, j.length); // 不是标准 JPEG，尽力而为
        }
        int p = 2;
        while (p + 4 <= j.length) {
            if ((j[p] & 0xFF) != 0xFF) break;
            int marker = j[p + 1] & 0xFF;
            // 只跳过 APP0..APP15，遇到 SOF/DQT/SOS 等就停在这里插
            if (marker < 0xE0 || marker > 0xEF) break;
            int len = ((j[p + 2] & 0xFF) << 8) | (j[p + 3] & 0xFF);
            if (len < 2) break;
            p += 2 + len;
        }
        return Math.min(p, j.length);
    }

    /** 组一个 APP1 段，载荷是带 MicroVideo 字段的 XMP。 */
    private static byte[] buildXmpSegment(int mp4Len) throws IOException {
        String xmp =
            "<?xpacket begin=\"\" id=\"W5M0MpCehiHzreSzNTczkc9d\"?>"
          + "<x:xmpmeta xmlns:x=\"adobe:ns:meta/\">"
          + "<rdf:RDF xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\">"
          + "<rdf:Description rdf:about=\"\""
          + " xmlns:GCamera=\"http://ns.google.com/photos/1.0/camera/\""
          + " GCamera:MicroVideo=\"1\""
          + " GCamera:MicroVideoVersion=\"1\""
          + " GCamera:MicroVideoOffset=\"" + mp4Len + "\""
          + " GCamera:MicroVideoPresentationTimestampUs=\"0\"/>"
          + "</rdf:RDF></x:xmpmeta>"
          + "<?xpacket end=\"w\"?>";
        byte[] payload = xmp.getBytes("UTF-8");
        int segLen = 2 + XMP_ID.length + payload.length; // 长度字段自身算 2 字节
        if (segLen > 0xFFFF) throw new IOException("XMP segment too large: " + segLen);

        ByteArrayOutputStream seg = new ByteArrayOutputStream(2 + segLen);
        seg.write(0xFF);
        seg.write(0xE1); // APP1
        seg.write((segLen >> 8) & 0xFF);
        seg.write(segLen & 0xFF);
        seg.write(XMP_ID);
        seg.write(payload);
        return seg.toByteArray();
    }
}
