package com.aplm123.dl.ui.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.aplm123.dl.hooks.DeviceProfiles;
import com.aplm123.dl.hooks.RegionPresets;
import com.aplm123.dl.hooks.Settings;
import com.aplm123.dl.store.ConfigBus;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 首页「更多设置」——按分组折叠的开关区（★ v6.6 新增）。
 *
 * ===== 为什么必须有这一块 =====
 * `Settings.allToggles()` 里有 30 个开关（信息流净化 17、页面净化 5、地区伪装 5、
 * 界面 3），注释写得很清楚：「全部开关的键 → 中文名，供设置界面遍历生成」。
 * 但全仓库**没有任何界面调用它** —— 也就是说这 30 个功能：
 *
 *   · PurifyEngine 在读它们的值（隐藏广告 / 直播 / 点赞按钮 / 顶部导航 …）
 *   · SpoofEngine 在读它们的值（地区 / 语言 / 时区 / 设备指纹 / 位置）
 *   · UiEngine 在读它们的值（沉浸式全屏 / 跳过开屏登录 / 禁止循环播放）
 *
 * 代码全都实现好了，用户却一个都打不开 —— 只能手改 prefs 或用 adb。
 * 这比任何配色细节都严重，所以 v6.6 把它补上。
 *
 * ===== 为什么折叠 =====
 * 30 行平铺在首页会让页面长度翻三倍，而用户日常只动其中一两个。
 * 默认收起，分组头显示「已开 3/17」，一眼能看出哪组被动过。
 *
 * ===== 数据流 =====
 * 开关值存在 App 自己的 prefs（`Settings`），点一下立即
 * `ConfigBus.pushToHost()` 推给宿主进程 —— 宿主那边的 hook 下一帧就能读到。
 * 不推的话，App 里拨的开关宿主永远看不见（两个进程两份 prefs，见 ConfigBus 类头）。
 *
 * ===== 生效时机（别在界面上骗用户）=====
 * 净化类在宿主 onGlobalLayout 每帧读开关，改了下一帧就生效；
 * 伪装/界面类在取值或 onResume 时读，也是即时的。
 * 但 hook 的**安装**发生在宿主进程启动时，个别入口（如首次安装净化 hook）
 * 需要重开 TikTok 才挂上，所以卡片底部留了一句提示。
 */
public final class ToggleSections {

    /**
     * 分组显示顺序。与 {@link Settings#allToggles()} 里的分组名逐字对应；
     * 那边新增分组而这里没跟上时，会自动追加到末尾（不丢功能）。
     */
    private static final String[] ORDER = {"信息流净化", "页面净化", "地区伪装", "界面"};

    private final Context ctx;
    private final LinearLayout root;
    private final List<Group> groups = new ArrayList<>();

    /** 「地区伪装」组顶部的两个取值行（不是开关，是选值）。 */
    private TextView regionValue;
    private TextView deviceValue;

    public ToggleSections(Context ctx) {
        this.ctx = ctx;

        root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);

        // 分组标题 + 一句口径说明。标题与宿主设置面板的 groupLabel 同参数
        //（11sp / 0.08 字距 / 左 4dp），两处摆在一起才像同一套设计。
        TextView title = text("更多设置", 11, Palette.TEXT_DIM, false);
        title.setLetterSpacing(0.08f);
        title.setPadding(dp(4), dp(14), dp(4), dp(6));
        root.addView(title);

        TextView sub = text("以下开关直接作用于宿主，改动会同步过去", 11, Palette.TEXT_DIM, false);
        sub.setPadding(dp(4), 0, dp(4), dp(8));
        root.addView(sub);

        buildGroups();
        // 先按当前配置刷一遍：组件自身就是完整的，不依赖调用方记得刷新
        refresh();
    }

    public View root() { return root; }

    /** 从 Settings 重读全部开关态。切换后、页面回前台时调用。 */
    public void refresh() {
        for (Group g : groups) {
            int on = 0;
            for (int i = 0; i < g.keys.size(); i++) {
                boolean v = false;
                try { v = Settings.bool(ctx, g.keys.get(i)); } catch (Throwable ignored) { }
                g.pills.get(i).setChecked(v);
                // 自绘胶囊没有无障碍语义，TalkBack 读不出"开/关"。
                // 把状态写进行本身的 contentDescription，整行才是一个可朗读的开关。
                g.lines.get(i).setContentDescription(
                        g.names.get(i) + (v ? "，已开启" : "，已关闭"));
                if (v) on++;
            }
            g.count.setText(on + " / " + g.keys.size());
            // 开着的组用主色计数，收起状态下也能看出"这组被动过"
            g.count.setTextColor(on > 0 ? Palette.ACCENT : Palette.TEXT_DIM);
        }
        if (regionValue != null) regionValue.setText(regionLabel());
        if (deviceValue != null) deviceValue.setText(deviceLabel());
    }

    // ───────────────────────── 构建 ─────────────────────────

    private void buildGroups() {
        // 按分组归拢。用 LinkedHashMap 保留 allToggles() 的原始顺序作为组内顺序。
        Map<String, List<String[]>> byGroup = new LinkedHashMap<>();
        String[][] all;
        try {
            all = Settings.allToggles();
        } catch (Throwable t) {
            all = new String[0][];
        }
        for (String[] row : all) {
            if (row == null || row.length < 3) continue;
            List<String[]> list = byGroup.get(row[1]);
            if (list == null) {
                list = new ArrayList<>();
                byGroup.put(row[1], list);
            }
            list.add(row);
        }
        if (byGroup.isEmpty()) return;

        // 先按 ORDER 排，再补 ORDER 里没列到的（新增分组不至于消失）
        List<String> order = new ArrayList<>();
        for (String name : ORDER) if (byGroup.containsKey(name)) order.add(name);
        for (String name : byGroup.keySet()) if (!order.contains(name)) order.add(name);

        for (String name : order) {
            Group g = new Group(name, byGroup.get(name));
            groups.add(g);
            root.addView(g.card, cardLp());
            // 地区伪装组除了 5 个开关，还需要"伪装成哪个国家/哪台机器"的取值入口，
            // 否则开关打开后只能永远是默认的 US + Pixel 8 Pro。
            if ("地区伪装".equals(name)) attachPickers(g);
        }
    }

    /** 一个折叠分组。头行常驻，内容默认收起。 */
    private final class Group {

        /** 必须是 CustomCardView（CardView 派生），不是 LinearLayout —— 里面再套一层竖向容器。 */
        final CustomCardView card;
        final LinearLayout body;
        final TextView count;
        final TextView arrow;
        final List<String> keys = new ArrayList<>();
        final List<String> names = new ArrayList<>();
        final List<View> lines = new ArrayList<>();
        final List<Pill> pills = new ArrayList<>();

        boolean open;

        Group(String name, List<String[]> rows) {
            card = new CustomCardView(ctx);
            card.setRadius(dpf(16));
            // 与首页另外两张卡同参数：不叠加 CardView 的隐形内边距
            card.setPreventCornerOverlap(false);
            card.setUseCompatPadding(false);

            LinearLayout col = new LinearLayout(ctx);
            col.setOrientation(LinearLayout.VERTICAL);
            int pad = dp(14);
            col.setPadding(pad, pad, pad, pad);

            // ---- 头行 ----
            LinearLayout head = new LinearLayout(ctx);
            head.setOrientation(LinearLayout.HORIZONTAL);
            head.setGravity(Gravity.CENTER_VERTICAL);

            TextView label = text(name, 14, Palette.TEXT_MAIN, false);
            head.addView(label, new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            count = text("", 11, Palette.TEXT_DIM, false);
            head.addView(count);

            arrow = text("▸", 12, Palette.TEXT_DIM, false);
            LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            alp.leftMargin = dp(8);
            head.addView(arrow, alp);

            head.setPadding(0, dp(2), 0, dp(2));
            head.setClickable(true);
            touchable(head);
            head.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { toggle(); }
            });
            col.addView(head, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

            // ---- 内容 ----
            body = new LinearLayout(ctx);
            body.setOrientation(LinearLayout.VERTICAL);
            body.setVisibility(View.GONE);

            for (String[] row : rows) {
                final String key = row[0];
                keys.add(key);
                names.add(row[2]);

                LinearLayout line = new LinearLayout(ctx);
                line.setOrientation(LinearLayout.HORIZONTAL);
                line.setGravity(Gravity.CENTER_VERTICAL);
                line.setPadding(0, dp(9), 0, dp(9));

                line.addView(text(row[2], 13, Palette.TEXT_SUB, false),
                        new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

                final Pill pill = new Pill(ctx);
                pills.add(pill);
                lines.add(line);
                line.addView(pill);

                line.setClickable(true);
                touchable(line);
                line.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        boolean next = false;
                        try { next = Settings.toggle(ctx, key); } catch (Throwable ignored) { }
                        pill.setChecked(next);
                        // 关键：不推的话宿主进程读不到（两个进程两份 prefs）
                        ConfigBus.pushToHost(ctx);
                        refresh();
                    }
                });
                body.addView(line, new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT));
            }

            // 生效时机：核过三个引擎的实现，都是**实时读开关**，不需要重启宿主 ——
            //   PurifyEngine 在 onGlobalLayout 每一帧读（下一帧布局生效）
            //   UiEngine 在 Activity.onResume 读（下一次进页面生效）
            //   SpoofEngine 在每次取值时读（即时）
            // install 阶段不按开关做任何提前返回，所以不存在"开关关着装了 hook 就再也进不来"。
            // 这句必须写准：写"需重启"会让用户以为改了没生效。
            TextView tip = text("即时生效：净化项在下一帧布局应用，全屏类下次进页面生效",
                    10, Palette.TEXT_DIM, false);
            tip.setPadding(0, dp(6), 0, 0);
            body.addView(tip);

            col.addView(body, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

            card.addView(col);
        }

        void toggle() {
            open = !open;
            arrow.setText(open ? "▾" : "▸");
            if (open) {
                body.setVisibility(View.VISIBLE);
                // 与项目其它浮层同一套进场语言：从下移 + 微缩放进场，不做硬跳
                GlassKit.enter(body, 0, 6f);
            } else {
                body.setVisibility(View.GONE);
            }
        }
    }

    // ───────────────────── 伪装取值（地区 / 机型）─────────────────────

    /**
     * 在「地区伪装」组顶部插两行取值行：伪装地区、伪装机型。
     *
     * 为什么不用开关表达：地区是 30 选 1、机型是 8 选 1，布尔开关装不下。
     * 而这两组预设（RegionPresets / DeviceProfiles）早就写好了，
     * 此前**没有任何界面能把它们选出来** —— 引擎只能吃默认值，
     * 于是"地区伪装"永远是美国、"设备指纹伪装"永远是 Pixel 8 Pro。
     */
    private void attachPickers(Group g) {
        LinearLayout head = new LinearLayout(ctx);
        head.setOrientation(LinearLayout.VERTICAL);

        ValueRow r1 = valueRow("伪装地区", regionLabel(), new Runnable() {
            @Override public void run() { pickRegion(); }
        });
        regionValue = r1.value;
        head.addView(r1.row, fill());
        head.addView(hair());

        ValueRow r2 = valueRow("伪装机型", deviceLabel(), new Runnable() {
            @Override public void run() { pickDevice(); }
        });
        deviceValue = r2.value;
        head.addView(r2.row, fill());
        head.addView(hair());

        // 插到最前：开关回答"开不开"，取值行回答"伪装成什么"，
        // 先明确后者更符合阅读顺序（不然开了开关才发现不知道伪成了哪国）。
        g.body.addView(head, 0);
    }

    private void pickRegion() {
        List<String[]> items = new ArrayList<>();
        for (Map.Entry<String, RegionPresets.Preset> e : RegionPresets.all().entrySet()) {
            RegionPresets.Preset p = e.getValue();
            if (p == null) continue;
            // detail 显示时区：比只露国家码信息量大，也顺带证明这组字段是自洽的
            items.add(new String[]{p.code, p.label, p.timezone});
        }
        OptionPicker.show(ctx, "伪装地区",
                "选一个国家：语言与时区一起对齐，位置模拟用该国的代表城市",
                items, currentRegionCode(), new OptionPicker.OnPick() {
                    @Override public void picked(String code) { applyRegion(code); }
                });
    }

    private void pickDevice() {
        List<String[]> items = new ArrayList<>();
        for (Map.Entry<String, DeviceProfiles.Profile> e : DeviceProfiles.all().entrySet()) {
            DeviceProfiles.Profile p = e.getValue();
            if (p == null) continue;
            items.add(new String[]{p.key, p.label,
                    p.release == null ? "" : "Android " + p.release});
        }
        OptionPicker.show(ctx, "伪装机型",
                "整组 Build 字段取自预设，选完立即推给宿主",
                items, currentDeviceKey(), new OptionPicker.OnPick() {
                    @Override public void picked(String key) { applyDevice(key); }
                });
    }

    /**
     * 落盘一个地区预设。
     *
     * ⚠️ 只写**真会被读**的字段：
     *   K_REGION / K_LANGUAGE → SpoofEngine.spoofedLocale() 拼 Locale
     *   K_TIMEZONE            → SpoofEngine 时区拦截
     *   K_GPS_LAT / K_GPS_LON → GpsSpoof 的 baseLat/baseLon 优先取它
     * 预设里的 carrier / mcc / mnc **当前没有任何代码读取**
     * （SIM 运营商伪装尚未实现），写进去只会让人以为已经伪了，故不写。
     */
    private void applyRegion(String code) {
        RegionPresets.Preset p = RegionPresets.get(code);
        if (p == null) return;
        try {
            Settings.putStr(ctx, Settings.K_REGION, p.code);
            Settings.putStr(ctx, Settings.K_LANGUAGE, p.language);
            Settings.putStr(ctx, Settings.K_TIMEZONE, p.timezone);
            // 预设坐标是 double，配置里存 float —— 6 位小数足够，float 精度约 7 位
            Settings.putF(ctx, Settings.K_GPS_LAT, (float) p.lat);
            Settings.putF(ctx, Settings.K_GPS_LON, (float) p.lon);
            // 选了国家就是要伪装成这个国家：这三个开关一并打开。
            // 只写值不开开关，用户会以为"选了没反应"，比不选更困惑。
            // 位置模拟不自动开：它会改变宿主里的定位行为，应由用户自己决定。
            Settings.setBool(ctx, Settings.K_REGION_SPOOF, true);
            Settings.setBool(ctx, Settings.K_LANGUAGE_SPOOF, true);
            Settings.setBool(ctx, Settings.K_TIMEZONE_SPOOF, true);
        } catch (Throwable ignored) { }
        ConfigBus.pushToHost(ctx);
        refresh();
    }

    private void applyDevice(String key) {
        if (DeviceProfiles.get(key) == null) return;
        try {
            Settings.putStr(ctx, Settings.K_DEVICE_PROFILE, key);
            Settings.setBool(ctx, Settings.K_DEVICE_SPOOF, true);
        } catch (Throwable ignored) { }
        ConfigBus.pushToHost(ctx);
        refresh();
    }

    private String currentRegionCode() {
        return Settings.str(ctx, Settings.K_REGION, "US");
    }

    private String currentDeviceKey() {
        return Settings.str(ctx, Settings.K_DEVICE_PROFILE, "pixel_8_pro");
    }

    private String regionLabel() {
        String code = currentRegionCode();
        RegionPresets.Preset p = RegionPresets.get(code);
        return p == null ? code : p.label + "  " + p.code;
    }

    private String deviceLabel() {
        String key = currentDeviceKey();
        DeviceProfiles.Profile p = DeviceProfiles.get(key);
        return p == null ? key : p.label;
    }

    /** 一行「标签 + 当前值 + ›」的取值入口（点击弹选择器）。 */
    private ValueRow valueRow(String label, String value, final Runnable onClick) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(9), 0, dp(9));

        row.addView(text(label, 13, Palette.TEXT_SUB, false),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView v = text(value, 12, Palette.ACCENT, false);
        row.addView(v);

        TextView chevron = text("›", 14, Palette.TEXT_DIM, false);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        clp.leftMargin = dp(6);
        row.addView(chevron, clp);

        row.setClickable(true);
        touchable(row);
        row.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { onClick.run(); }
        });

        ValueRow out = new ValueRow();
        out.row = row;
        out.value = v;
        return out;
    }

    /** valueRow 的返回值：行本身 + 里面那个值 TextView（refresh 时要改它）。 */
    private static final class ValueRow {
        View row;
        TextView value;
    }

    private View hair() {
        View v = new View(ctx);
        v.setBackground(MainActivity.rounded(Palette.DIVIDER, dpf(1), null, 0));
        v.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Math.max(1, dp(0.6f))));
        return v;
    }

    private LinearLayout.LayoutParams fill() {
        return new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
    }

    // ───────────────────────── 组件 ─────────────────────────

    /**
     * 自绘胶囊开关：不依赖宿主/系统主题，颜色完全由 Palette 决定。
     *
     * 尺寸取 52×32dp —— 刻意与首页开关卡里那个原生 Switch 的占位一致。
     * 同一页上并排放着两种开关时，只要外形尺寸对得上，读起来就是同一套控件；
     * 差个 6dp 就会像"这里少画了一块"。
     */
    private static final class Pill extends View {
        private boolean on;

        Pill(Context c) {
            super(c);
            setLayoutParams(new LinearLayout.LayoutParams(dpOf(c, 52), dpOf(c, 32)));
        }

        void setChecked(boolean v) { on = v; invalidate(); }

        @Override protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight(), r = h / 2f;
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setColor(on ? Palette.ACCENT : Palette.TRACK);
            canvas.drawRoundRect(0, 0, w, h, r, r, p);

            // 滑块永远白 —— ColorOS / 原生都遵守这条，与主题无关
            p.setColor(0xffffffff);
            float kr = r - dpOf(getContext(), 3);
            float cx = on ? (w - r) : r;
            canvas.drawCircle(cx, h / 2f, kr, p);
        }
    }

    private TextView text(String s, float sizeSp, int color, boolean bold) {
        TextView t = new TextView(ctx);
        t.setText(s == null ? "" : s);
        t.setTextSize(sizeSp);
        t.setTextColor(color);
        if (bold) t.setTypeface(t.getTypeface(), android.graphics.Typeface.BOLD);
        t.setGravity(Gravity.CENTER_VERTICAL);
        return t;
    }

    /** 按下反馈：缩到 0.97。与 GlassKit.press 同一套参数，只是省得每处写监听。 */
    private void touchable(View v) {
        if (v == null) return;
        v.setClickable(true);
        v.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View view, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        GlassKit.press(view, true);
                        break;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        GlassKit.press(view, false);
                        break;
                    default:
                        break;
                }
                return false;
            }
        });
    }

    private LinearLayout.LayoutParams cardLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(12);
        return lp;
    }

    private int dp(float v) {
        return (int) (v * ctx.getResources().getDisplayMetrics().density + 0.5f);
    }

    private float dpf(float v) {
        return v * ctx.getResources().getDisplayMetrics().density;
    }

    private static int dpOf(Context c, float v) {
        return (int) (v * c.getResources().getDisplayMetrics().density + 0.5f);
    }
}
