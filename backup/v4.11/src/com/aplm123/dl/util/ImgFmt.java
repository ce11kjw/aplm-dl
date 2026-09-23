package com.aplm123.dl.util;

/**
 * 按魔数判媒体真实格式。
 *
 * v1.40：图集存盘原先一律叫 .jpg、MIME 填 image/jpeg，
 * 而 TikTok 图集实际给的是 HEIC / WebP —— 相册按 JPEG 解不开，报"文件损坏"。
 * 扩展名与 MIME 必须由字节决定，不能由我们假设。
 */
public final class ImgFmt {

    public static final class Fmt {
        public final String ext;
        public final String mime;
        /** 是否真 JPEG —— 只有它能当 Motion Photo 的封面。 */
        public final boolean jpeg;
        /** 是否 MP4 容器 —— 只有它能当实况的视频部分。 */
        public final boolean mp4;

        Fmt(String ext, String mime, boolean jpeg, boolean mp4) {
            this.ext = ext; this.mime = mime; this.jpeg = jpeg; this.mp4 = mp4;
        }
    }

    private static final Fmt JPEG  = new Fmt("jpg",  "image/jpeg", true,  false);
    private static final Fmt PNG   = new Fmt("png",  "image/png",  false, false);
    private static final Fmt GIF   = new Fmt("gif",  "image/gif",  false, false);
    private static final Fmt WEBP  = new Fmt("webp", "image/webp", false, false);
    private static final Fmt HEIC  = new Fmt("heic", "image/heic", false, false);
    private static final Fmt AVIF  = new Fmt("avif", "image/avif", false, false);
    private static final Fmt MP4   = new Fmt("mp4",  "video/mp4",  false, true);
    /** 认不出来时仍按图片存（扩展名给 jpg 保证相册可见），但 jpeg=false，不会被当实况封面。 */
    private static final Fmt OTHER = new Fmt("jpg",  "image/jpeg", false, false);

    private ImgFmt() {}

    public static Fmt detect(byte[] d) {
        if (d == null || d.length < 12) return OTHER;
        int b0 = d[0] & 0xff, b1 = d[1] & 0xff, b2 = d[2] & 0xff, b3 = d[3] & 0xff;

        if (b0 == 0xFF && b1 == 0xD8 && b2 == 0xFF) return JPEG;
        if (b0 == 0x89 && b1 == 0x50 && b2 == 0x4E && b3 == 0x47) return PNG;
        if (b0 == 0x47 && b1 == 0x49 && b2 == 0x46) return GIF;
        if (ascii(d, 0, 4).equals("RIFF") && ascii(d, 8, 12).equals("WEBP")) return WEBP;

        // ISO-BMFF 容器：4 字节 box 长度 + "ftyp" + 4 字节 brand
        if (ascii(d, 4, 8).equals("ftyp")) {
            String brand = ascii(d, 8, 12);
            if (brand.equals("avif") || brand.equals("avis")) return AVIF;
            if (brand.equals("heic") || brand.equals("heix") || brand.equals("heim")
                    || brand.equals("heis") || brand.equals("hevc") || brand.equals("hevx")
                    || brand.equals("mif1") || brand.equals("msf1")) return HEIC;
            if (brand.equals("isom") || brand.equals("mp41") || brand.equals("mp42")
                    || brand.equals("avc1") || brand.equals("M4V ") || brand.equals("dash")) return MP4;
            return OTHER;
        }
        return OTHER;
    }

    private static String ascii(byte[] d, int from, int to) {
        StringBuilder b = new StringBuilder(to - from);
        for (int i = from; i < to && i < d.length; i++) b.append((char) (d[i] & 0x7f));
        return b.toString();
    }
}
