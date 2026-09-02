import com.aplm123.dl.util.MotionPhoto;
import java.io.ByteArrayOutputStream;
import java.lang.reflect.Method;

/** MotionPhoto 字节拼接自检：跑 `java MotionPhotoTest`，断言失败即抛。 */
public class MotionPhotoTest {

    static byte[] jpegWithApp0() {
        // FFD8 + APP0(len=16,JFIF) + DQT(FFDB,len=4) + EOI
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.write(0xFF); o.write(0xD8);
        o.write(0xFF); o.write(0xE0); o.write(0x00); o.write(0x10);
        for (int i = 0; i < 14; i++) o.write(0x41);
        o.write(0xFF); o.write(0xDB); o.write(0x00); o.write(0x04); o.write(0); o.write(0);
        o.write(0xFF); o.write(0xD9);
        return o.toByteArray();
    }

    static int indexOf(byte[] hay, byte[] needle, int from) {
        outer:
        for (int i = from; i <= hay.length - needle.length; i++) {
            for (int k = 0; k < needle.length; k++) if (hay[i + k] != needle[k]) continue outer;
            return i;
        }
        return -1;
    }

    static void check(boolean cond, String msg) {
        if (!cond) throw new AssertionError(msg);
    }

    public static void main(String[] a) throws Exception {
        byte[] jpeg = jpegWithApp0();
        byte[] mp4 = new byte[777];
        for (int i = 0; i < mp4.length; i++) mp4[i] = (byte) (i & 0xFF);

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        MotionPhoto.write(out, jpeg, mp4);
        byte[] r = out.toByteArray();

        // 1. SOI 仍在开头
        check((r[0] & 0xFF) == 0xFF && (r[1] & 0xFF) == 0xD8, "SOI 被破坏");

        // 2. 尾部 mp4 完整可用 offset 定位（相册按 总长-offset 找视频起点）
        int start = r.length - mp4.length;
        for (int i = 0; i < mp4.length; i++) {
            check(r[start + i] == mp4[i], "mp4 尾部字节错位 @" + i);
        }

        // 3. XMP 里的 offset 必须等于 mp4 长度，否则相册定位错
        String s = new String(r, "ISO-8859-1");
        check(s.contains("GCamera:MicroVideo=\"1\""), "缺 MicroVideo 标记");
        check(s.contains("GCamera:MicroVideoOffset=\"" + mp4.length + "\""), "offset 与 mp4 长度不符");

        // 4. XMP APP1 段插在 APP0 之后（p=2+2+16=20）
        int app1 = indexOf(r, new byte[]{(byte)0xFF,(byte)0xE1}, 0);
        check(app1 == 20, "APP1 插入位置错，实际=" + app1 + " 期望=20（APP0 之后）");

        // 5. 原 jpeg 全部字节仍在（只是被 XMP 段切开）
        check(r.length == jpeg.length + mp4.length + (app1 >= 0 ? seglen(r, app1) : 0),
              "总长不符：可能丢字节");

        // 6. 非标准 JPEG 不崩
        ByteArrayOutputStream o2 = new ByteArrayOutputStream();
        MotionPhoto.write(o2, new byte[]{1,2,3}, new byte[]{9});
        check(o2.size() > 4, "非标准输入处理异常");

        System.out.println("MotionPhotoTest OK  (输出 " + r.length + "B, APP1@" + app1 + ")");
    }

    static int seglen(byte[] r, int app1) {
        return 2 + (((r[app1+2] & 0xFF) << 8) | (r[app1+3] & 0xFF));
    }
}
