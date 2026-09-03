import com.aplm123.dl.util.Refl;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Refl 反射取值自检。AwemeModel 依赖 android.* 无法在 JVM 跑，
 * 所以测它下面那层 Refl —— 字段候选名、继承链、urlList 取值都在这。
 */
public class AwemeModelTest {

    // 模拟抖音的 UrlModel
    static class UrlModel {
        List<String> urlList;
        UrlModel(String... u) { urlList = Arrays.asList(u); }
    }
    // snake_case 变体
    static class UrlModelSnake {
        List<String> url_list;
        UrlModelSnake(String... u) { url_list = Arrays.asList(u); }
    }
    static class VideoBase {
        UrlModel playAddr;            // 继承链上的字段
    }
    static class Video extends VideoBase {
        UrlModel playAddrH264;
    }
    static class Aweme {
        String awemeId = "7123456789";
        Video video = new Video();
    }
    static class AwemeSnake {
        String aweme_id = "7000000001";
    }

    static void check(boolean c, String msg) { if (!c) throw new AssertionError(msg); }

    public static void main(String[] a) {
        // 1. camelCase 字段
        Aweme aw = new Aweme();
        check("7123456789".equals(Refl.string(aw, "awemeId", "aweme_id")), "camelCase 取不到");

        // 2. snake_case 候选名回落
        check("7000000001".equals(Refl.string(new AwemeSnake(), "awemeId", "aweme_id")),
              "snake_case 候选名没生效");

        // 3. 继承链上的字段（dou-plus 只查当前类会漏这个）
        aw.video.playAddr = new UrlModel("https://a.mp4");
        Object pa = Refl.field(aw.video, "playAddr", "play_addr");
        check(pa != null, "父类字段没找到 —— 继承链遍历失效");
        check("https://a.mp4".equals(Refl.firstString(Refl.field(pa, "urlList", "url_list"))),
              "urlList 取值错");

        // 4. urlList 跳过空串取首个有效地址（抖音多 CDN 候选）
        UrlModel multi = new UrlModel("", "", "https://cdn2.mp4", "https://cdn3.mp4");
        check("https://cdn2.mp4".equals(Refl.firstString(multi.urlList)), "没跳过空串");

        // 5. snake_case 的 url_list
        check("https://s.mp4".equals(
                Refl.firstString(Refl.field(new UrlModelSnake("https://s.mp4"), "urlList", "url_list"))),
              "url_list 变体取不到");

        // 6. 字段不存在返回 null 而非抛异常
        check(Refl.field(aw, "nonexistent") == null, "缺失字段应返回 null");
        check(Refl.string(null, "any") == null, "null 入参应返回 null");
        check(Refl.list(aw, "video") == null, "非 List 字段不应当作 List 返回");
        check(Refl.firstString(Collections.emptyList()) == null, "空 List 应返回 null");

        System.out.println("AwemeModelTest OK");
    }
}
