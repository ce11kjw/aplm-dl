package com.aplm123.dl.ui.dyyds;

/**
 * 功能条目。对应 Dyyds MainActivity 里被 Lyyds/ᲀᛶᲇᛸ; 字段持有的类型，
 * 也是 ᲀᛶᛶᛲ(LinearLayout,String,String,I) 的返回类型（塞一行后返回句柄）。
 */
public final class FeatureCard {
    public final String id;
    public final String title;
    public final String subtitle;
    public final int accent;

    public FeatureCard(String id, String title, String subtitle, int accent) {
        this.id = id;
        this.title = title;
        this.subtitle = subtitle;
        this.accent = accent;
    }

    public String display() {
        return subtitle == null || subtitle.isEmpty() ? title : (title + " · " + subtitle);
    }
}
