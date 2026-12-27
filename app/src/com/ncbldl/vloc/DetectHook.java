package com.ncbldl.vloc;

import android.app.ActivityManager;
import android.content.ContentResolver;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Debug;
import android.provider.Settings;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * 检测对抗（按公开的钉钉 / 企业微信风控点逐项处理）：
 * 1) Settings.Global/Secure/System：mock_location、adb_enabled、development_settings_enabled、developer_options_enabled… → 0
 * 2) AppOpsManager 查 android:mock_location → MODE_ERRORED
 * 3) SystemProperties：ro.debuggable / ro.allow.mock.location / ro.secure / init.svc.adbd / sys.usb.* … → 干净值
 * 4) Build.TAGS / Build.TYPE → release-keys / user；Debug.isDebuggerConnected → false
 * 5) File.exists 等过滤 su / Magisk / Xposed 路径
 * 6) Class.forName / ClassLoader.loadClass 过滤 Xposed / LSPosed 类名
 * 7) PackageManager 隐藏 LSPosed 管理器、Magisk 等包；ActivityManager 运行进程列表过滤
 * 8) Runtime.exec / ProcessBuilder 里查 su 的命令 → IOException
 */
final class DetectHook {
    private static final String OP_MOCK = "android:mock_location";
    private static final int MODE_ERRORED = 2;

    /** Settings.Global / Secure / System 里要压成 0 的键 */
    private static final Set<String> BAD_SETTINGS = new HashSet<String>(Arrays.asList(
            "mock_location", "adb_enabled", "adb_enabled_transit", "adb_wifi_enabled",
            "development_settings_enabled", "development_settings_enabled_transit",
            "developer_options_enabled"));

    /** 路径里出现这些片段就当成敏感文件 */
    private static final String[] BAD_PATH_PARTS = {
            "magisk", "xposed", "lsposed", "superuser", "supersu", "kernelsu",
            "zygisk", "shamiko", "riru", "apatch", "kernelpatch", "/data/adb"
    };

    /** 被隐藏的包名 */
    private static final String[] BAD_PACKAGES = {
            "org.lsposed.manager", "io.github.lsposed.manager", "de.robv.android.xposed.installer",
            "com.topjohnwu.magisk", "me.weishu.kernelsu", "me.weishu.kernelsu.next",
            "com.kingroot.kinguser", "com.kingouser.com", "eu.chainfire.supersu",
            "com.noshufou.android.su", "com.noshufou.android.su.elite", "com.saurik.substrate",
            "com.ncbldl.vloc", "io.github.vvb2060.mahoshojo", "com.rifsxd.ksunext",
            "com.dergoogler.mmrl"
    };

    /** 类名前缀黑名单 */
    private static final String[] BAD_CLASS_PREFIX = {
            "de.robv.android.xposed.", "io.github.lsposed.", "org.lsposed.", "io.github.libxposed."
    };

    private DetectHook() {
    }

    static void install(final ClassLoader cl) {
        installSettingsHook(cl);
        installAppOpsHook(cl);
        installSystemPropertiesHook(cl);
        installBuildHook();
        installDebugHook(cl);
        installFileHook(cl);
        installClassHook(cl);
        installPackageHook(cl);
        installRuntimeHook();
        installActivityManagerHook(cl);
    }

    // ---------------- Settings.Global / Secure / System ----------------
    private static void installSettingsHook(ClassLoader cl) {
        String[] classes = {
                "android.provider.Settings$Global",
                "android.provider.Settings$Secure",
                "android.provider.Settings$System"
        };
        for (String cn : classes) {
            Class<?> c = XposedHelpers.findClassIfExists(cn, cl);
            if (c == null) continue;
            for (final Method m : c.getDeclaredMethods()) {
                String mn = m.getName();
                if (!("getInt".equals(mn) || "getLong".equals(mn) || "getFloat".equals(mn) || "getString".equals(mn))) {
                    continue;
                }
                Class<?>[] ps = m.getParameterTypes();
                if (ps.length < 2 || ps[0] != ContentResolver.class || ps[1] != String.class) continue;
                try {
                    XposedBridge.hookMethod(m, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            Object key = param.args[1];
                            if (!(key instanceof String) || !BAD_SETTINGS.contains(key)) return;
                            String mn = param.method.getName();
                            if ("getInt".equals(mn)) param.setResult(0);
                            else if ("getLong".equals(mn)) param.setResult(0L);
                            else if ("getFloat".equals(mn)) param.setResult(0f);
                            else param.setResult("0");
                        }
                    });
                } catch (Throwable t) {
                    XposedBridge.log("[vloc] Settings." + mn + " hook 跳过: " + t);
                }
            }
        }
    }

    // ---------------- AppOpsManager ----------------
    private static void installAppOpsHook(ClassLoader cl) {
        String[] methods = {"checkOp", "checkOpNoThrow", "unsafeCheckOp", "noteOp", "startOp", "startOpNoThrow"};
        for (String m : methods) {
            LocationHook.tryHook("android.app.AppOpsManager", cl, m,
                    new Class[]{String.class, int.class, String.class}, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            if (param.args[0] != null && OP_MOCK.contentEquals((String) param.args[0])) {
                                param.setResult(MODE_ERRORED);
                            }
                        }
                    });
            LocationHook.tryHook("android.app.AppOpsManager", cl, m,
                    new Class[]{String.class, int.class, String.class, String.class}, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            if (param.args[0] != null && OP_MOCK.contentEquals((String) param.args[0])) {
                                param.setResult(MODE_ERRORED);
                            }
                        }
                    });
        }
    }

    // ---------------- SystemProperties ----------------
    private static void installSystemPropertiesHook(ClassLoader cl) {
        Class<?> sp = XposedHelpers.findClassIfExists("android.os.SystemProperties", cl);
        if (sp == null) return;
        XC_MethodHook hook = new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                if (param.args == null || param.args.length < 1 || !(param.args[0] instanceof String)) return;
                String v = spValueFor((String) param.args[0]);
                if (v == null) return;
                Class<?> rt = ((Method) param.method).getReturnType();
                if (rt == int.class) {
                    param.setResult(parseIntSafe(v));
                } else if (rt == long.class) {
                    param.setResult((long) parseIntSafe(v));
                } else if (rt == boolean.class) {
                    param.setResult("1".equals(v));
                } else {
                    param.setResult(v);
                }
            }
        };
        for (String name : new String[]{"get", "getInt", "getLong", "getBoolean", "read"}) {
            try {
                XposedBridge.hookAllMethods(sp, name, hook);
            } catch (Throwable ignored) {
            }
        }
    }

    private static int parseIntSafe(String s) {
        try {
            return Integer.parseInt(s);
        } catch (Throwable t) {
            return 0;
        }
    }

    /** 常见 root / 调试 / 模拟位置相关的系统属性，返回 null 表示不改 */
    private static String spValueFor(String key) {
        if (key == null) return null;
        if ("ro.debuggable".equals(key)) return "0";
        if ("ro.adb_enabled".equals(key)) return "0";
        if ("ro.allow.mock.location".equals(key)) return "0";
        if ("ro.secure".equals(key)) return "1";
        if ("ro.adb.secure".equals(key)) return "1";
        if ("init.svc.adbd".equals(key)) return "stopped";
        if ("sys.usb.state".equals(key) || "sys.usb.config".equals(key)
                || "persist.sys.usb.config".equals(key)) return "none";
        if ("ro.build.tags".equals(key)) return "release-keys";
        if ("ro.build.type".equals(key)) return "user";
        if ("ro.kernel.qemu".equals(key) || "ro.boot.qemu".equals(key)) return "0";
        if (key.contains("adb")) return "0";
        return null;
    }

    // ---------------- Build.TAGS / Build.TYPE ----------------
    private static void installBuildHook() {
        try {
            String tags = Build.TAGS;
            if (tags != null && !"release-keys".equals(tags)) {
                XposedHelpers.setStaticObjectField(Build.class, "TAGS", "release-keys");
            }
        } catch (Throwable ignored) {
        }
        try {
            String type = Build.TYPE;
            if (type != null && !"user".equals(type)) {
                XposedHelpers.setStaticObjectField(Build.class, "TYPE", "user");
            }
        } catch (Throwable ignored) {
        }
        try {
            XposedHelpers.setStaticObjectField(Build.class, "DEBUGGABLE", Boolean.FALSE);
        } catch (Throwable ignored) {
        }
    }

    // ---------------- Debug ----------------
    private static void installDebugHook(ClassLoader cl) {
        try {
            XposedHelpers.findAndHookMethod("android.os.Debug", cl, "isDebuggerConnected", new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) { param.setResult(false); }
            });
            XposedHelpers.findAndHookMethod("android.os.Debug", cl, "waitingForDebugger", new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) { param.setResult(false); }
            });
        } catch (Throwable t) {
            XposedBridge.log("[vloc] Debug hook 跳过: " + t);
        }
    }

    // ---------------- File 检测 ----------------
    private static void installFileHook(ClassLoader cl) {
        String[] methods = {"exists", "isFile", "isDirectory", "canRead", "canExecute"};
        for (String m : methods) {
            LocationHook.tryHook("java.io.File", cl, m, new Class[0], new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    try {
                        File f = (File) param.thisObject;
                        if (f != null && isBadPath(f.getAbsolutePath())) {
                            param.setResult(false);
                        }
                    } catch (Throwable ignored) {
                    }
                }
            });
        }
    }

    private static boolean isBadPath(String path) {
        if (path == null) return false;
        String p = path.toLowerCase();
        if (p.endsWith("/su") || p.endsWith("/su/")) return true;
        for (String part : BAD_PATH_PARTS) {
            if (p.contains(part)) return true;
        }
        return false;
    }

    // ---------------- Xposed 类名检测 ----------------
    private static void installClassHook(ClassLoader cl) {
        XC_MethodHook forNameHook = new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                if (param.args.length > 0 && param.args[0] instanceof String && isBadClass((String) param.args[0])) {
                    param.setThrowable(new ClassNotFoundException((String) param.args[0]));
                }
            }
        };
        // 注意：不能 hook 单参 Class.forName(String)——它依赖 Reflection.getCallerClass() 推断调用方类加载器，
        // 被 Xposed 挂钩后 caller 会变成框架类，导致按错误 ClassLoader 找类（企业微信启动时 androidx.startup 会 CNFE 闪退）。
        LocationHook.tryHook("java.lang.Class", cl, "forName",
                new Class[]{String.class, boolean.class, ClassLoader.class}, forNameHook);

        XC_MethodHook loadClassHook = new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                if (param.args.length > 0 && param.args[0] instanceof String && isBadClass((String) param.args[0])) {
                    param.setThrowable(new ClassNotFoundException((String) param.args[0]));
                }
            }
        };
        LocationHook.tryHook("java.lang.ClassLoader", cl, "loadClass", new Class[]{String.class}, loadClassHook);
        LocationHook.tryHook("java.lang.ClassLoader", cl, "loadClass",
                new Class[]{String.class, boolean.class}, loadClassHook);
    }

    private static boolean isBadClass(String name) {
        if (name == null) return false;
        for (String p : BAD_CLASS_PREFIX) {
            if (name.startsWith(p)) return true;
        }
        return false;
    }

    // ---------------- PackageManager 列表过滤 ----------------
    private static void installPackageHook(ClassLoader cl) {
        final String cls = "android.app.ApplicationPackageManager";
        if (XposedHelpers.findClassIfExists(cls, cl) == null) return;

        LocationHook.tryHook(cls, cl, "getInstalledPackages", new Class[]{int.class}, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) { filterList(param); }
        });
        LocationHook.tryHook(cls, cl, "getInstalledApplications", new Class[]{int.class}, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) { filterList(param); }
        });

        XC_MethodHook infoHook = new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                if (param.args.length > 0 && param.args[0] instanceof String && isBadPackage((String) param.args[0])) {
                    param.setThrowable(new PackageManager.NameNotFoundException((String) param.args[0]));
                }
            }
        };
        LocationHook.tryHook(cls, cl, "getPackageInfo", new Class[]{String.class, int.class}, infoHook);
        LocationHook.tryHook(cls, cl, "getApplicationInfo", new Class[]{String.class, int.class}, infoHook);
    }

    private static boolean isBadPackage(String pkg) {
        if (pkg == null) return false;
        for (String s : BAD_PACKAGES) {
            if (s.equals(pkg)) return true;
        }
        return false;
    }

    @SuppressWarnings("unchecked")
    private static void filterList(XC_MethodHook.MethodHookParam param) {
        Object r = param.getResult();
        if (!(r instanceof List)) return;
        List list = (List) r;
        List<Object> remove = new ArrayList<Object>();
        try {
            for (Object o : list) {
                String pkg = null;
                if (o instanceof PackageInfo) pkg = ((PackageInfo) o).packageName;
                else if (o instanceof ApplicationInfo) pkg = ((ApplicationInfo) o).packageName;
                if (pkg != null && isBadPackage(pkg)) remove.add(o);
            }
            if (remove.isEmpty()) return;
            try {
                list.removeAll(remove);
            } catch (Throwable t) {
                List<Object> copy = new ArrayList<Object>(list);
                copy.removeAll(remove);
                param.setResult(copy);
            }
        } catch (Throwable t) {
            XposedBridge.log("[vloc] 过滤包列表失败: " + t);
        }
    }

    // ---------------- Runtime.exec / ProcessBuilder 查 su ----------------
    private static void installRuntimeHook() {
        XC_MethodHook block = new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                try {
                    if (isSuCommand(param.args)) {
                        param.setThrowable(new IOException("Permission denied"));
                    }
                } catch (Throwable ignored) {
                }
            }
        };
        for (Method m : Runtime.class.getDeclaredMethods()) {
            if ("exec".equals(m.getName())) {
                try {
                    XposedBridge.hookMethod(m, block);
                } catch (Throwable ignored) {
                }
            }
        }
        try {
            XposedBridge.hookAllMethods(ProcessBuilder.class, "start", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    try {
                        ProcessBuilder pb = (ProcessBuilder) param.thisObject;
                        if (pb != null && containsSu(pb.command())) {
                            param.setThrowable(new IOException("Permission denied"));
                        }
                    } catch (Throwable ignored) {
                    }
                }
            });
        } catch (Throwable ignored) {
        }
    }

    private static boolean isSuCommand(Object[] args) {
        if (args == null) return false;
        for (Object a : args) {
            if (a instanceof String) {
                if (containsSu(java.util.Collections.singletonList((String) a))) return true;
            } else if (a instanceof String[]) {
                for (String s : (String[]) a) {
                    if (s != null && isSuToken(s)) return true;
                }
            } else if (a instanceof List) {
                for (Object s : (List<?>) a) {
                    if (s instanceof String && isSuToken((String) s)) return true;
                }
            }
        }
        return false;
    }

    private static boolean containsSu(List<String> cmd) {
        if (cmd == null) return false;
        for (String s : cmd) {
            if (s != null && isSuToken(s)) return true;
        }
        return false;
    }

    private static boolean isSuToken(String s) {
        String t = s.trim().toLowerCase();
        if (t.equals("su") || t.endsWith("/su")) return true;
        return t.contains("magisk") || t.contains("supersu") || t.contains("superuser");
    }

    // ---------------- ActivityManager 运行进程过滤 ----------------
    @SuppressWarnings("unchecked")
    private static void installActivityManagerHook(ClassLoader cl) {
        Class<?> am = XposedHelpers.findClassIfExists("android.app.ActivityManager", cl);
        if (am == null) return;
        try {
            XposedBridge.hookAllMethods(am, "getRunningAppProcesses", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    Object r = param.getResult();
                    if (!(r instanceof List)) return;
                    try {
                        List list = (List) r;
                        List<Object> remove = new ArrayList<Object>();
                        for (Object o : list) {
                            if (!(o instanceof ActivityManager.RunningAppProcessInfo)) continue;
                            String pn = ((ActivityManager.RunningAppProcessInfo) o).processName;
                            if (pn == null) continue;
                            String base = pn.contains(":") ? pn.substring(0, pn.indexOf(':')) : pn;
                            if (isBadPackage(base)) remove.add(o);
                        }
                        if (!remove.isEmpty()) list.removeAll(remove);
                    } catch (Throwable ignored) {
                    }
                }
            });
        } catch (Throwable t) {
            XposedBridge.log("[vloc] ActivityManager hook 跳过: " + t);
        }
    }
}
