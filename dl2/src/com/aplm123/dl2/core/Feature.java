package com.aplm123.dl2.core;

/**
 * ★★★ v2 核心抽象：每个功能自治。
 *
 * ===== 为什么要有它 =====
 * v1 的致命问题：AwemeHook 一坏，水印/信息卡/下载全崩。
 * 调研结论（hik0w/TiktokPatchXposed 的 README 原话）：
 *   「每个功能独立启动：**一个没找到，其他照常工作**」
 *
 * ===== 契约 =====
 * - install() 绝不允许抛异常（内部自己 try/catch）
 * - 找不到符号时把状态置为 NOT_FOUND，而不是崩溃或静默无事
 * - status() 必须反映**当前这次运行**的真实情况，供 UI 显示
 */
public interface Feature {

    /** 稳定标识，用于配置存储和日志分通道。 */
    String id();

    /** 界面上显示的名字。 */
    String title();

    /** 当前状态。 */
    State state();

    /**
     * 安装 hook。实现方必须自己捕获所有异常。
     * @return 是否至少有一个 hook 成功装上
     */
    boolean install(ClassLoader cl);

    /** 一句话说明当前状态的原因，给用户看。 */
    String statusText();

    enum State {
        /** 还没安装 */
        IDLE,
        /** 正常工作 */
        OK,
        /** 部分可用（比如 3/5 个符号找到了） */
        PARTIAL,
        /** 符号没找到，功能不生效 */
        NOT_FOUND,
        /** 安装时出错了 */
        FAILED,
        /** 用户关掉了 */
        DISABLED
    }
}
