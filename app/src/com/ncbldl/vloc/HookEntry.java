package com.ncbldl.vloc;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * LSPosed 入口：企业微信 / 钉钉 / 微信等（后者未验证，需在作用域里手动勾选）。
 * 配置读取顺序：目标 App 私有目录里的缓存文件 → ContentProvider → XSharedPreferences。
 * 同时注册 com.ncbldl.vloc.CONFIG 广播：模块 App 点「保存配置」时会广播过来，
 * 收到后写缓存文件并原地更新配置对象（hook 闭包持有同一个对象，坐标立即生效）。
 */
public final class HookEntry implements IXposedHookLoadPackage {
    public static final String PKG_WEWORK = "com.tencent.wework";
    public static final String PKG_DINGTALK = "com.alibaba.android.rimet";
    /** 微信（未验证，需在 LSPosed 作用域里勾选） */
    public static final String PKG_WECHAT = "com.tencent.mm";
    public static final String ACTION_CONFIG = "com.ncbldl.vloc.CONFIG";

    private static boolean installed = false;
    private static Config sCfg;
    private static ClassLoader sCl;
    private static Context sAppCtx;
    private static String sPkg;

    @Override
    public void handleLoadPackage(final XC_LoadPackage.LoadPackageParam lpparam) throws Throwable {
        String pkg = lpparam.packageName;
        // 跳过系统进程和模块自己；其余包（企业微信 / 钉钉 / 微信 / 用户手动勾进作用域的应用）
        // 都走同一套流程，最终是否生效由配置里的 hookWeWork / hookDingTalk / hookOthers 决定
        if (pkg == null || "android".equals(pkg) || "com.ncbldl.vloc".equals(pkg)) {
            return;
        }
        try {
            XposedHelpers.findAndHookMethod("android.app.Application", lpparam.classLoader,
                    "attach", Context.class, new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            if (sAppCtx != null) return;
                            try {
                                Context ctx = (Context) param.args[0];
                                if (ctx == null) return;
                                sAppCtx = ctx;
                                sCl = lpparam.classLoader;
                                sPkg = lpparam.packageName;

                                Config cfg = Config.loadFromCache(ctx);
                                if (cfg == null) cfg = Config.loadFromHook(ctx);
                                sCfg = cfg;

                                registerConfigReceiver(ctx);
                                requestFreshConfig(ctx);

                                if (cfg.enabled && scopeAllowed(cfg)) {
                                    installed = true;
                                    install(lpparam.classLoader, lpparam.processName, cfg);
                                } else if (!cfg.enabled) {
                                    XposedBridge.log("[vloc] 读取到配置但未启用，等待配置广播");
                                } else {
                                    XposedBridge.log("[vloc] 该应用未在生效应用里勾选");
                                }
                            } catch (Throwable t) {
                                XposedBridge.log("[vloc] 注入失败: " + t);
                            }
                        }
                    });
        } catch (Throwable t) {
            XposedBridge.log("[vloc] hook Application.attach 失败: " + t);
        }
    }

    private static boolean scopeAllowed(Config cfg) {
        if (PKG_WEWORK.equals(sPkg)) return cfg.hookWeWork;
        if (PKG_DINGTALK.equals(sPkg)) return cfg.hookDingTalk;
        // 微信及其他手动勾选作用域的应用，统一由 hookOthers 控制
        return cfg.hookOthers;
    }

    /** 监听模块 App 发来的配置广播（跨进程，不依赖包可见性） */
    private static void registerConfigReceiver(Context ctx) {
        try {
            BroadcastReceiver receiver = new BroadcastReceiver() {
                @Override
                public void onReceive(Context context, Intent intent) {
                    try {
                        if (intent == null || intent.getExtras() == null) return;
                        Config nc = Config.fromBundle(intent.getExtras());
                        if (sCfg == null) sCfg = nc;
                        else sCfg.copyFrom(nc);
                        Config.saveCache(context, sCfg);
                        XposedBridge.log("[vloc] 收到配置广播 enabled=" + sCfg.enabled
                                + " lat=" + sCfg.lat + " lng=" + sCfg.lng);
                        if (sCfg.enabled && !installed && scopeAllowed(sCfg) && sCl != null) {
                            installed = true;
                            install(sCl, sPkg, sCfg);
                        }
                    } catch (Throwable t) {
                        XposedBridge.log("[vloc] 处理配置广播失败: " + t);
                    }
                }
            };
            IntentFilter filter = new IntentFilter(ACTION_CONFIG);
            if (Build.VERSION.SDK_INT >= 33) {
                ctx.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED);
            } else {
                ctx.registerReceiver(receiver, filter);
            }
        } catch (Throwable t) {
            XposedBridge.log("[vloc] 注册配置广播失败: " + t);
        }
    }

    /**
     * 向模块 App 请求最新配置：目标进程刚启动时缓存可能还是旧的
     * （企业微信没在跑时点的保存不会广播到它），模块 App 收到 PULL 后会立刻把最新配置广播回来。
     */
    private static void requestFreshConfig(Context ctx) {
        try {
            Intent i = new Intent("com.ncbldl.vloc.PULL");
            i.setPackage("com.ncbldl.vloc");
            i.putExtra("pkg", ctx.getPackageName());
            ctx.sendBroadcast(i);
            XposedBridge.log("[vloc] 已向模块请求最新配置");
        } catch (Throwable t) {
            XposedBridge.log("[vloc] 请求最新配置失败: " + t);
        }
    }

    /** 依次安装各层 hook，单个失败不影响其他层 */
    private static void install(ClassLoader cl, String processName, Config cfg) {
        XposedBridge.log("[vloc] 注入进程 " + processName + " lat=" + cfg.lat + " lng=" + cfg.lng
                + " acc=" + cfg.accuracy);

        try {
            LocationHook.install(cl, cfg);
        } catch (Throwable t) {
            XposedBridge.log("[vloc] LocationHook 失败: " + t);
        }
        try {
            SdkHook.install(cl, cfg);
        } catch (Throwable t) {
            XposedBridge.log("[vloc] SdkHook 失败: " + t);
        }
        try {
            TelephonyHook.install(cl);
        } catch (Throwable t) {
            XposedBridge.log("[vloc] TelephonyHook 失败: " + t);
        }
        if (cfg.hideDetect) {
            try {
                DetectHook.install(cl);
            } catch (Throwable t) {
                XposedBridge.log("[vloc] DetectHook 失败: " + t);
            }
        }
        try {
            WifiHook.install(cl, cfg);
        } catch (Throwable t) {
            XposedBridge.log("[vloc] WifiHook 失败: " + t);
        }
        XposedBridge.log("[vloc] hook 安装完成");
    }
}
