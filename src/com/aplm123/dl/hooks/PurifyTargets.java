package com.aplm123.dl.hooks;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * 净化项定义（v1.61）。
 *
 * ═══ 这份表的来源 ═══
 * 不是猜的。是从 `com.tiktok.unlocker` 的 `t2.java`（16870 行的主 hook 类）
 * 里**逐个抄出来**的 —— 它的 `PurifyItem(key, label, resNames, descHints, textHints)`
 * 构造表里写着每个净化项对应的**真实混淆资源 ID**。
 *
 * 反编译依据（unlocker v1.1.8）：
 *   static {
 *     listH = H(
 *       new w2("purify_topbar", "顶部栏（LIVE/发布/搜索）", H("uh2","hvg"), ...),
 *       new w2("purify_logo",   "顶部 Logo",              G("t7q"), ...),
 *       ... );
 *   }
 * 其中 `H(...)` / `G(...)` 就是资源 ID 名单（t7q 这种是 R8 混淆后的 id 名）。
 *
 * ⚠️ **这些混淆名是宿主版本相关的**。TikTok 每次升级都可能重新分配，
 * 所以运行时用 `Resources.getIdentifier(name, "id", pkg)` 解析 ——
 * 解析不到（返回 0）就**跳过该项**，不会误伤别的视图。这是安全的失败方式。
 *
 * ═══ 三种匹配方式（与 unlocker 一致）═══
 *   1. **resNames**   —— 按资源 ID 精确匹配（最准）
 *   2. **descHints**  —— 按 contentDescription 子串匹配（无稳定 ID 时用）
 *   3. **textHints**  —— 按 TextView 文本子串匹配（如「查看翻译」）
 *
 * 命中后把该 View 设为 GONE，并**向上冒泡到"只有一个子 View"的包裹层** ——
 * 因为要隐藏的往往是一个图标，而它的父容器虽然只有一个孩子却占着位置，
 * 不一起藏掉会留下空白（这段逻辑 unlocker 的 `m()` 里有，已照抄）。
 */
public final class PurifyTargets {

    /** 一个净化项。 */
    public static final class Item {
        public final String key;              // Settings 里的开关键
        public final String label;            // 界面显示名
        public final List<String> resNames;   // 资源 ID 名（R8 混淆后的）
        public final List<String> descHints;  // contentDescription 子串
        public final List<String> textHints;  // 文本子串

        Item(String key, String label, List<String> resNames,
             List<String> descHints, List<String> textHints) {
            this.key = key; this.label = label; this.resNames = resNames;
            this.descHints = descHints; this.textHints = textHints;
        }
    }

    private PurifyTargets() {}

    private static List<String> L(String... s) { return Arrays.asList(s); }
    private static List<String> E() { return Collections.emptyList(); }

    /**
     * 全部净化项。资源 ID 抄自 unlocker v1.1.8 的 t2.java 静态表。
     *
     * 我把 unlocker 的 11 项 + toki 的部分对应项合并到这里，
     * 键名用我们自己的（Settings 里的常量），但**资源 ID 保持原样**。
     */
    public static final List<Item> ALL = Arrays.asList(
            new Item(Settings.K_PURIFY_LOGO, "顶部 Logo",
                    L("t7q"), E(), E()),

            new Item(Settings.K_HIDE_TOP_NAV, "顶部栏（LIVE/发布/搜索）",
                    L("uh2", "hvg"), E(), E()),

            new Item("purify_channel", "频道栏（社区/关注）",
                    L("uhc"), E(), E()),

            new Item(Settings.K_PURIFY_SIDEBTN, "右侧功能按钮",
                    L("user_avatar", "g2j", "eli", "i12", "ipa", "lbo"),
                    L("点赞视频", "阅读或添加评论", "分享视频"), E()),

            new Item(Settings.K_HIDE_BOTTOM_NAV, "底部导航栏",
                    L("oem", "ofk"), E(), E()),

            new Item(Settings.K_PURIFY_PAYWALL, "广告/付费墙",
                    L("video_hot_swap_paywall_view", "video_hot_swap_overlay_view"),
                    E(), E()),

            new Item("purify_location", "位置标签/探索这里",
                    L("s2h", "s20", "f35"), E(), E()),

            new Item("purify_author", "作者发布内容",
                    L("ujh"), E(), E()),

            new Item(Settings.K_HIDE_DESC, "视频描述文案",
                    L("desc", "fwi"), E(), E()),

            new Item(Settings.K_PURIFY_MUSIC, "音乐版权提示",
                    L("videomusiccoverblock", "pew", "peg"), E(), L("音乐：")),

            new Item(Settings.K_PURIFY_TRANSLATE, "查看翻译横幅",
                    L("esl"), E(), L("查看翻译"))
    );

    /** 按 key 找项；找不到返回 null。 */
    public static Item byKey(String key) {
        for (Item it : ALL) {
            if (it.key.equals(key)) return it;
        }
        return null;
    }
}
