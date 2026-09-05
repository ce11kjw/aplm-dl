package com.aplm123.dl.ui.dyyds;

/**
 * 轻量只读快照。
 *
 * 结构对齐 Dyyds 的内部类 MainActivity$ᲇᛵᛲᛸ：
 *   超类 Object，实例字段 2，direct 1，virtual 5
 * 它被 MainActivity 的 Lyyds/ᲈᛸᛲᲇ; 字段持有，从签名看是「名称 + 计数」这类快照。
 */
public final class Holder {
    private final String name;
    private final int count;

    public Holder(String name, int count) {
        this.name = name;
        this.count = count;
    }

    public String name() { return name == null ? "-" : name; }
    public int count() { return count; }
    public boolean valid() { return name != null && count > 0; }
    public String label() { return name() + "  ·  " + count + " 项"; }

    @Override public String toString() { return label(); }
}
