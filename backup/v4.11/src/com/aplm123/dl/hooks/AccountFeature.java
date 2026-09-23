package com.aplm123.dl.hooks;

import com.aplm123.dl.util.Refl;
import java.lang.reflect.Method;

import de.robv.android.xposed.XposedBridge;

/**
 * AccountFeature —— 当前登录账号信息（v4.11 新功能）
 *
 * ===== 反编译依据（46.8.3 <=> 47.0.15 双版本核对，签名完全一致）=====
 *
 *   com.ss.android.ugc.aweme.IAccountUserService
 *     getCurUser()      : com.ss.android.ugc.aweme.profile.model.User
 *     getCurUserId()    : String
 *     getCurSecUserId() : String
 *     getNickName()     : String
 *     getAvatarUrl()    : String
 *     isLogin()         : boolean
 *
 * 时机铁律：handleLoadPackage 阶段禁止调用宿主业务方法 ——
 * 会在 attachBaseContext 期间触发 ExceptionInInitializerError
 * -> NoClassDefFoundError: com.bytedance.keva.KevaImpl -> 宿主闪退。
 * 所以 install() 只标记，真正的读取延迟到 Application.onCreate 之后。
 */
public final class AccountFeature {

    private static final String TAG = "aplm-dl/acct";
    private static final String IFACE = "com.ss.android.ugc.aweme.IAccountUserService";

    private static final String[] SVC_MGR = {
            "com.ss.android.ugc.aweme.services.ServiceManager",
            "com.ss.android.ugc.aweme.framework.services.ServiceManager",
            "com.ss.android.ugc.aweme.utils.ServiceManager",
    };

    public static volatile String uid = "-";
    public static volatile String secUid = "-";
    public static volatile String nickname = "-";
    public static volatile String avatar = "-";
    public static volatile boolean login = false;
    public static volatile String state = "未初始化";
    public static volatile String avatarFrom = "-";

    private AccountFeature() {}

    public static void install(ClassLoader cl) {
        state = "已安装（待刷新）";
        XposedBridge.log(TAG + ": installed, defer read");
    }

    /** 真正读取账号信息。必须在 Application.onCreate 之后调用。 */
    public static void refresh(ClassLoader cl) {
        try {
            Object svc = findService(cl);
            if (svc == null) {
                state = "未找到服务实例";
                return;
            }
            login = booleanOf(svc, "isLogin");
            uid = str(svc, "getCurUserId");
            secUid = str(svc, "getCurSecUserId");
            nickname = str(svc, "getNickName");

            Object user = call(svc, "getCurUser");
            if (user != null) {
                String n = Refl.string(user, "nickname", "nickName");
                if (n != null && !n.isEmpty()) nickname = n;
                avatar = UserModel.avatarUrl(user);
                if (avatar != null) avatarFrom = "getCurUser().avatarLarger";
            }
            if (avatar == null || avatar.isEmpty()) {
                String a = str(svc, "getAvatarUrl");
                if (a != null && !a.isEmpty()) { avatar = a; avatarFrom = "getAvatarUrl()"; }
            }
            state = login ? "已登录" : "未登录";
            XposedBridge.log(TAG + ": uid=" + uid + " nick=" + nickname + " login=" + login);
        } catch (Throwable t) {
            state = "读取失败 " + t.getClass().getSimpleName();
            XposedBridge.log(TAG + ": refresh failed " + t);
        }
    }

    private static Object findService(ClassLoader cl) {
        for (String mgr : SVC_MGR) {
            Object o = viaServiceManager(cl, mgr);
            if (o != null) return o;
        }
        return null;
    }

    private static Object viaServiceManager(ClassLoader cl, String mgrName) {
        try {
            Class<?> mgr = Class.forName(mgrName, false, cl);
            Class<?> iface = Class.forName(IFACE, false, cl);
            for (String mname : new String[]{"get", "inst", "getInstance"}) {
                try {
                    Method m = mgr.getDeclaredMethod(mname);
                    m.setAccessible(true);
                    Object inst = m.invoke(null);
                    if (inst == null) continue;
                    for (String sname : new String[]{"getService", "get"}) {
                        try {
                            Method sm = inst.getClass().getMethod(sname, Class.class);
                            Object svc = sm.invoke(inst, iface);
                            if (svc != null) return svc;
                        } catch (Throwable ignored) { }
                    }
                } catch (NoSuchMethodException ignored) { }
            }
        } catch (Throwable ignored) { }
        return null;
    }

    private static Object call(Object target, String name) {
        if (target == null) return null;
        for (Class<?> c = target.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            try {
                Method m = c.getDeclaredMethod(name);
                m.setAccessible(true);
                return m.invoke(target);
            } catch (NoSuchMethodException ignored) {
            } catch (Throwable t) {
                return null;
            }
        }
        return null;
    }

    private static String str(Object target, String name) {
        Object v = call(target, name);
        return (v instanceof String) ? (String) v : null;
    }

    private static boolean booleanOf(Object target, String name) {
        Object v = call(target, name);
        return (v instanceof Boolean) && (Boolean) v;
    }

    public static String dump() {
        return "账号 " + state + " | uid=" + uid + " nick=" + nickname
                + " login=" + login + " 头像源=" + avatarFrom;
    }
}
