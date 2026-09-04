// 纯 Java 自检：UrlUtil 不依赖 Android，可直接跑。
// 运行：cd /opt/aplm-dl && javac -d /tmp/uc src/com/aplm123/dl/util/UrlUtil.java tools/selfcheck/UrlCheck.java && java -cp /tmp/uc UrlCheck
import com.aplm123.dl.util.UrlUtil;

public final class UrlCheck {
    static int failed = 0;

    static void eq(String what, String actual, String expected) {
        boolean ok = expected == null ? actual == null : expected.equals(actual);
        if (!ok) { failed++; System.out.println("FAIL " + what + "\n  got: " + actual + "\n  want: " + expected); }
        else System.out.println("ok   " + what);
    }

    public static void main(String[] a) {
        // 去水印：playwm -> play，同时把 ratio 提到 1080p
        eq("playwm 路径替换",
           UrlUtil.dewatermark("https://api.douyin.com/aweme/v1/playwm/?video_id=v123&ratio=540p"),
           "https://api.douyin.com/aweme/v1/play/?video_id=v123&ratio=1080p");

        // URL 编码形态
        eq("编码形态替换",
           UrlUtil.dewatermark("https://x/?u=%2Fplaywm%2F&ratio=720p"),
           "https://x/?u=%2Fplay%2F&ratio=1080p");

        // 本来无水印：原样返回，不动 ratio
        eq("无水印不改动",
           UrlUtil.dewatermark("https://api.douyin.com/aweme/v1/play/?video_id=v1&ratio=540p"),
           "https://api.douyin.com/aweme/v1/play/?video_id=v1&ratio=540p");

        // 已经 1080p，不重复改写
        eq("已是1080p",
           UrlUtil.dewatermark("https://a/playwm/?ratio=1080p"),
           "https://a/play/?ratio=1080p");

        // ratio 在末尾（无 &）
        eq("ratio在末尾",
           UrlUtil.dewatermark("https://a/playwm/?video_id=v9&ratio=540p"),
           "https://a/play/?video_id=v9&ratio=1080p");

        // 边界
        eq("null", UrlUtil.dewatermark(null), null);
        eq("空串", UrlUtil.dewatermark(""), "");

        // videoIdFrom
        eq("取 video_id（有&）", UrlUtil.videoIdFrom("https://a/play/?video_id=vABC&ratio=1080p"), "vABC");
        eq("取 video_id（结尾）", UrlUtil.videoIdFrom("https://a/play/?video_id=vTAIL"), "vTAIL");
        eq("无 video_id", UrlUtil.videoIdFrom("https://a/play/?x=1"), null);
        eq("videoIdFrom null", UrlUtil.videoIdFrom(null), null);

        if (failed > 0) { System.out.println("\n" + failed + " 项失败"); System.exit(1); }
        System.out.println("\n全部通过");
    }
}
