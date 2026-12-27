package com.ncbldl.vloc;

import android.location.Location;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Collections;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * 定位 SDK 层 hook（按两条链路分别处理）：
 *
 * 钉钉：高德 SDK（AMapLocationClient / AMapLocation）→ 钉钉门面 LocationProxy.onLocationChanged
 *       → DtLocation.fromAMapLocation / fromLocation → LocationService 回调 DtLocationCallback.onGetLocation
 * 企业微信：腾讯定位 SDK（com.tencent.map.geolocation.sapp.* 或标准包）TencentLocationManager /
 *       TencentLocationListener / TencentLocation（TencentLocationImpl 实现）
 *       企业微信是「壳 + 动态容器」结构，SDK 类可能在另一个 ClassLoader 里，所以装了 ClassLoader 懒触发。
 */
final class SdkHook {
    private static final Map<Object, Object> LISTENER_PROXIES =
            Collections.synchronizedMap(new WeakHashMap<Object, Object>());
    private static final Set<String> HOOKED_IMPL = Collections.synchronizedSet(new HashSet<String>());
    private static final ThreadLocal<Boolean> INSTALLING = new ThreadLocal<Boolean>();

    private static volatile boolean tencentInstalled = false;
    private static volatile boolean lazyArmed = false;
    private static volatile Config sCfg;

    private static final String[] TENCENT_MANAGERS = {
            "com.tencent.map.geolocation.sapp.TencentLocationManager",
            "com.tencent.map.geolocation.TencentLocationManager"
    };
    private static final String[] TENCENT_LISTENERS = {
            "com.tencent.map.geolocation.sapp.TencentLocationListener",
            "com.tencent.map.geolocation.TencentLocationListener"
    };
    private static final String[] TENCENT_LOCATIONS = {
            "com.tencent.map.geolocation.sapp.TencentLocation",
            "com.tencent.map.geolocation.TencentLocation"
    };
    private static final String[] TENCENT_IMPLS = {
            "com.tencent.map.geolocation.sapp.TencentLocation_sapp",
            "com.tencent.map.geolocation.sapp.TencentLocation",
            "com.tencent.map.geolocation.sapp.internal.TencentLocationImpl",
            "com.tencent.map.geolocation.sapp.TencentLocationImpl",
            "com.tencent.map.geolocation.internal.TencentLocationImpl",
            "com.tencent.map.geolocation.TencentLocationImpl",
            "com.tencent.tencentmap.mapsdk.map.model.TencentLocationImpl"
    };

    private SdkHook() {
    }

    static void install(ClassLoader cl, Config cfg) {
        sCfg = cfg;
        installAmap(cl, cfg);
        installDingTalk(cl, cfg);
        installTencent(cl, cfg);
        armLazyTrigger();
    }

    // ================================================================ 高德（钉钉）

    private static void installAmap(ClassLoader cl, final Config cfg) {
        final String cls = "com.amap.api.location.AMapLocation";
        if (find(cls, cl) == null) {
            XposedBridge.log("[vloc] 未找到 " + cls + "，跳过高德 SDK hook");
            return;
        }
        LocationHook.tryHook(cls, cl, "getLatitude", new Class[0], afterDouble(cfg.lat));
        LocationHook.tryHook(cls, cl, "getLongitude", new Class[0], afterDouble(cfg.lng));
        LocationHook.tryHook(cls, cl, "getAccuracy", new Class[0], afterFloat(cfg.accuracy));
        LocationHook.tryHook(cls, cl, "getAltitude", new Class[0], afterDouble(cfg.altitude));
        LocationHook.tryHook(cls, cl, "getSpeed", new Class[0], afterFloat(0f));
        LocationHook.tryHook(cls, cl, "getBearing", new Class[0], afterFloat(0f));
        LocationHook.tryHook(cls, cl, "getTime", new Class[0], new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) { param.setResult(System.currentTimeMillis()); }
        });
        LocationHook.tryHook(cls, cl, "getProvider", new Class[0], new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) { param.setResult("gps"); }
        });
        LocationHook.tryHook(cls, cl, "getErrorCode", new Class[0], new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) { param.setResult(0); }
        });
        LocationHook.tryHook(cls, cl, "getErrorInfo", new Class[0], new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) { param.setResult("success"); }
        });
        LocationHook.tryHook(cls, cl, "getLocationType", new Class[0], new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) { param.setResult(1); } // AMapLocation.LOCATION_TYPE_GPS
        });
        LocationHook.tryHook(cls, cl, "getSatellites", new Class[0], new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) { param.setResult(8); }
        });
        LocationHook.tryHook(cls, cl, "isMock", new Class[0], new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) { param.setResult(false); }
        });
        LocationHook.tryHook(cls, cl, "setMock", new Class[]{boolean.class}, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) { param.args[0] = false; }
        });

        final Class<?> client = find("com.amap.api.location.AMapLocationClient", cl);
        if (client != null) {
            try {
                XposedBridge.hookAllMethods(client, "getLastKnownLocation", new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam param) { param.setResult(null); }
                });
            } catch (Throwable t) {
                XposedBridge.log("[vloc] AMapLocationClient.getLastKnownLocation 跳过: " + t);
            }
            final Class<?> amapItf = find("com.amap.api.location.AMapLocationListener", cl);
            if (amapItf != null && amapItf.isInterface()) {
                try {
                    XposedBridge.hookAllMethods(client, "setLocationListener", new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            for (int i = 0; i < param.args.length; i++) {
                                Object a = param.args[i];
                                if (a != null && amapItf.isInstance(a)) {
                                    param.args[i] = wrapListener(a, amapItf, cfg);
                                }
                            }
                        }
                    });
                } catch (Throwable t) {
                    XposedBridge.log("[vloc] AMapLocationClient.setLocationListener 跳过: " + t);
                }
            }
        }
    }

    // ================================================================ 钉钉

    private static void installDingTalk(ClassLoader cl, final Config cfg) {
        // 1) 钉钉定位门面：LocationProxy.onLocationChanged(AMapLocation)
        Class<?> lp = find("com.alibaba.android.dingtalkbase.amap.LocationProxy", cl);
        if (lp != null) {
            try {
                XposedBridge.hookAllMethods(lp, "onLocationChanged", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.args != null && param.args.length > 0) patchLocationObject(param.args[0], cfg);
                    }
                });
            } catch (Throwable t) {
                XposedBridge.log("[vloc] LocationProxy hook 跳过: " + t);
            }
        }

        // 2) 钉钉定位模型：DtLocation.fromAMapLocation / fromLocation + mock 标记
        Class<?> dt = find("com.alibaba.android.rimet.model.DtLocation", cl);
        if (dt != null) {
            XC_MethodHook factoryHook = new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    patchLocationObject(param.getResult(), cfg);
                }
            };
            try {
                XposedBridge.hookAllMethods(dt, "fromAMapLocation", factoryHook);
                XposedBridge.hookAllMethods(dt, "fromLocation", factoryHook);
            } catch (Throwable t) {
                XposedBridge.log("[vloc] DtLocation 工厂 hook 跳过: " + t);
            }
            for (String m : new String[]{"isFromMock", "isFromMockProvider", "isMock"}) {
                try {
                    XposedBridge.hookAllMethods(dt, m, new XC_MethodHook() {
                        @Override protected void afterHookedMethod(MethodHookParam param) { param.setResult(false); }
                    });
                } catch (Throwable ignored) {
                }
            }
        }

        // 3) 钉钉 LocationService 的 DtLocationCallback.onGetLocation 回调（版本混淆，动态发现）
        Class<?> svc = find("com.alibaba.android.rimet.LocationService", cl);
        if (svc != null) {
            for (Method m : svc.getDeclaredMethods()) {
                final Class<?> cbItf = findCallbackInterface(m);
                if (cbItf == null) continue;
                try {
                    XposedBridge.hookMethod(m, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            for (int i = 0; i < param.args.length; i++) {
                                Object a = param.args[i];
                                if (a != null && cbItf.isInstance(a)) {
                                    param.args[i] = wrapListener(a, cbItf, cfg);
                                }
                            }
                        }
                    });
                } catch (Throwable t) {
                    XposedBridge.log("[vloc] LocationService." + m.getName() + " hook 跳过: " + t);
                }
            }
        }
    }

    /** 参数里凡是「接口且带 onGetLocation 方法」的，就是钉钉定位回调 */
    private static Class<?> findCallbackInterface(Method m) {
        for (Class<?> p : m.getParameterTypes()) {
            if (!p.isInterface()) continue;
            for (Method pm : p.getMethods()) {
                if ("onGetLocation".equals(pm.getName())) return p;
            }
        }
        return null;
    }

    // ================================================================ 腾讯定位（企业微信）

    private static void installTencent(final ClassLoader cl, final Config cfg) {
        if (Boolean.TRUE.equals(INSTALLING.get())) return;
        INSTALLING.set(Boolean.TRUE);
        try {
            int implCount = 0;
            int mgrCount = 0;
            // 实现类 getter
            for (String name : TENCENT_IMPLS) {
                Class<?> impl = find(name, cl);
                if (impl == null) continue;
                if (HOOKED_IMPL.add(impl.getName() + "@" + System.identityHashCode(cl))) {
                    hookTencentImpl(impl, cfg);
                    implCount++;
                }
            }
            // Manager 边界：注册监听器 / 返回值（只有 manager 装上才算完整）
            for (String name : TENCENT_MANAGERS) {
                Class<?> mgr = find(name, cl);
                if (mgr == null) continue;
                mgrCount += hookTencentManager(mgr, cfg);
            }
            if (mgrCount > 0) tencentInstalled = true;
            if (implCount + mgrCount > 0) {
                XposedBridge.log("[vloc] 腾讯定位 hook: impl=" + implCount + " mgrMethods=" + mgrCount
                        + " loader=" + cl);
            }
        } catch (Throwable t) {
            XposedBridge.log("[vloc] installTencent 异常: " + t);
        } finally {
            INSTALLING.remove();
        }
    }


    /** 运行期遇到未知的 TencentLocation 实现类（混淆/动态容器里的），把它的 getter 挂上 */
    static void ensureLocationImplHooked(Class<?> c, Config cfg) {
        if (c == null) return;
        String key = c.getName() + "@" + System.identityHashCode(c.getClassLoader());
        if (!HOOKED_IMPL.add(key)) return;
        try {
            boolean looksLikeLocation = false;
            for (Method m : c.getMethods()) {
                if ("getLatitude".equals(m.getName()) && m.getParameterTypes().length == 0) {
                    looksLikeLocation = true;
                    break;
                }
            }
            if (!looksLikeLocation) return;
            hookTencentImpl(c, cfg);
            XposedBridge.log("[vloc] 运行期发现定位实现类并已 hook: " + c.getName());
        } catch (Throwable t) {
            XposedBridge.log("[vloc] 运行期 hook 定位实现类失败: " + t);
        }
    }

    private static void hookTencentImpl(Class<?> impl, final Config cfg) {
        hookAll(impl, "getLatitude", afterDouble(cfg.lat));
        hookAll(impl, "getLongitude", afterDouble(cfg.lng));
        hookAll(impl, "getAccuracy", afterFloat(cfg.accuracy));
        hookAll(impl, "getAltitude", afterDouble(cfg.altitude));
        hookAll(impl, "getSpeed", afterFloat(0f));
        hookAll(impl, "getBearing", afterFloat(0f));
        hookAll(impl, "getProvider", new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) { param.setResult("gps"); }
        });
        hookAll(impl, "getTime", new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) { param.setResult(System.currentTimeMillis()); }
        });
        hookAll(impl, "isMock", new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) { param.setResult(false); }
        });
        // 逆地理地址也改掉（企业微信打卡页「当前定位」显示的就是这些）
        hookConst(impl, "getProvince", "云南省");
        hookConst(impl, "getCity", "昆明市");
        hookConst(impl, "getDistrict", "呈贡区");
        hookConst(impl, "getStreet", "谊康北路");
        hookConst(impl, "getTownship", "乌龙街道");
        hookConst(impl, "getStreetNumber", "618号");
        hookConst(impl, "getAddress", "云南省昆明市呈贡区谊康北路618号");
        hookConst(impl, "getName", "谊康北路");
        XposedBridge.log("[vloc] 腾讯定位实现类已 hook: " + impl.getName());
    }

    private static int hookTencentManager(Class<?> mgr, final Config cfg) {
        Class<?> listenerItf = null;
        for (String n : TENCENT_LISTENERS) {
            listenerItf = find(n, mgr.getClassLoader());
            if (listenerItf != null) break;
        }
        final Class<?> itf = listenerItf;
        int count = 0;
        for (final Method m : mgr.getDeclaredMethods()) {
            boolean takesListener = false;
            if (itf != null) {
                for (Class<?> p : m.getParameterTypes()) {
                    if (p == itf) { takesListener = true; break; }
                }
            }
            String mn = m.getName();
            boolean returnsLocation = (mn.startsWith("getLast") || mn.startsWith("getCurrent"))
                    && m.getReturnType().getName().contains("TencentLocation");
            if (!takesListener && !returnsLocation) continue;
            try {
                XposedBridge.hookMethod(m, new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (itf == null) return;
                        for (int i = 0; i < param.args.length; i++) {
                            Object a = param.args[i];
                            if (a != null && itf.isInstance(a)) {
                                param.args[i] = wrapListener(a, itf, cfg);
                            }
                        }
                    }

                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        Object r = param.getResult();
                        if (r != null && r.getClass().getName().contains("TencentLocation")) {
                            ensureLocationImplHooked(r.getClass(), cfg);
                            patchLocationObject(r, cfg);
                        }
                        // 注册完成后主动用缓存位置回调一次，首帧就是目标点
                        if (itf != null && takesListener(m)) {
                            tryPushCached(param, itf, cfg);
                        }
                    }

                    private boolean takesListener(Method mm) {
                        for (Class<?> p : mm.getParameterTypes()) if (p == itf) return true;
                        return false;
                    }
                });
                count++;
            } catch (Throwable t) {
                XposedBridge.log("[vloc] 腾讯定位 " + mn + " hook 跳过: " + t);
            }
        }
        return count;
    }

    /** 用 SDK 缓存的位置立刻回调一次监听器（改写后） */
    private static void tryPushCached(XC_MethodHook.MethodHookParam param, Class<?> itf, Config cfg) {
        try {
            Object listener = null;
            for (Object a : param.args) {
                if (a != null && itf.isInstance(a)) { listener = a; break; }
            }
            if (listener == null) return;
            Object cached = null;
            for (String g : new String[]{"getLastKnownLocation", "getLastLocation"}) {
                try {
                    cached = XposedHelpers.callMethod(param.thisObject, g);
                    if (cached != null) break;
                } catch (Throwable ignored) {
                }
            }
            if (cached == null) return;
            ensureLocationImplHooked(cached.getClass(), cfg);
            patchLocationObject(cached, cfg);
            for (Method lm : itf.getMethods()) {
                if ("onLocationChanged".equals(lm.getName()) && lm.getParameterTypes().length >= 1) {
                    Object[] args = new Object[lm.getParameterTypes().length];
                    args[0] = cached;
                    for (int i = 1; i < args.length; i++) args[i] = defaultVal(lm.getParameterTypes()[i]);
                    lm.invoke(listener, args);
                    break;
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static Object defaultVal(Class<?> t) {
        if (t == int.class) return 0;
        if (t == long.class) return 0L;
        if (t == boolean.class) return false;
        if (t == float.class) return 0f;
        if (t == double.class) return 0d;
        return null;
    }

    /** 企业微信壳+动态容器：SDK 类可能后面才被别的 ClassLoader 加载，懒触发补装 */
    private static void armLazyTrigger() {
        if (lazyArmed) return;
        lazyArmed = true;
        try {
            XposedBridge.hookAllMethods(ClassLoader.class, "loadClass", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (tencentInstalled || Boolean.TRUE.equals(INSTALLING.get())) return;
                    if (param.args == null || param.args.length < 1 || !(param.args[0] instanceof String)) return;
                    String name = (String) param.args[0];
                    if (!name.startsWith("com.tencent.map.geolocation")) return;
                    Object r = param.getResult();
                    ClassLoader loaders = r instanceof Class ? ((Class<?>) r).getClassLoader() : null;
                    Config cfg = sCfg;
                    if (cfg != null && loaders != null) installTencent(loaders, cfg);
                }
            });
        } catch (Throwable t) {
            XposedBridge.log("[vloc] 腾讯 SDK 懒触发失败: " + t);
        }
    }

    // ================================================================ 通用工具

    /** 动态代理包一层监听器：回调里把定位对象改写后再交给原监听器 */
    private static Object wrapListener(final Object real, Class<?> itf, final Config cfg) {
        if (real == null || Proxy.isProxyClass(real.getClass())) return real;
        synchronized (LISTENER_PROXIES) {
            Object old = LISTENER_PROXIES.get(real);
            if (old != null) return old;
        }
        try {
            Object proxy = Proxy.newProxyInstance(itf.getClassLoader(), new Class<?>[]{itf},
                    new InvocationHandler() {
                        @Override
                        public Object invoke(Object p, Method m, Object[] args) throws Throwable {
                            if (args != null) {
                                for (int i = 0; i < args.length; i++) {
                                    Object a = args[i];
                                    if (a == null) continue;
                                    if (a instanceof Number || a instanceof String) continue;
                                    String cn = a.getClass().getName();
                                    if (cn.contains("Location") && !cn.contains("Request")
                                            && !cn.contains("Listener") && !cn.contains("Option")
                                            && !cn.contains("Client")) {
                                        ensureLocationImplHooked(a.getClass(), cfg);
                                        patchLocationObject(a, cfg);
                                    }
                                }
                            }
                            try {
                                return m.invoke(real, args);
                            } catch (InvocationTargetException e) {
                                throw e.getCause() == null ? e : e.getCause();
                            }
                        }
                    });
            synchronized (LISTENER_PROXIES) {
                LISTENER_PROXIES.put(real, proxy);
            }
            return proxy;
        } catch (Throwable t) {
            XposedBridge.log("[vloc] 监听器代理失败: " + t);
            return real;
        }
    }

    /**
     * 把任意「定位对象」的坐标改掉：
     * - android.location.Location 走 applyFake
     * - 其它（AMapLocation / DtLocation / TencentLocation 实现）先试 setLatitude/setLongitude 与 setAccuracy/setProvider，
     *   失败再按常见字段名直接写字段。
     */
    static void patchLocationObject(Object loc, Config cfg) {
        if (loc == null) return;
        if (loc instanceof Location) {
            LocationHook.applyFake((Location) loc, cfg);
            return;
        }
        boolean latOk = false;
        boolean lngOk = false;
        try {
            XposedHelpers.callMethod(loc, "setLatitude", cfg.lat);
            latOk = true;
        } catch (Throwable ignored) {
        }
        try {
            XposedHelpers.callMethod(loc, "setLongitude", cfg.lng);
            lngOk = true;
        } catch (Throwable ignored) {
        }
        if (!latOk) writeField(loc, cfg.lat, true);
        if (!lngOk) writeField(loc, cfg.lng, false);
        try { XposedHelpers.callMethod(loc, "setAccuracy", cfg.accuracy); } catch (Throwable ignored) {}
        try { XposedHelpers.callMethod(loc, "setProvider", "gps"); } catch (Throwable ignored) {}
        try { XposedHelpers.callMethod(loc, "setMock", false); } catch (Throwable ignored) {}
        try { XposedHelpers.callMethod(loc, "setFromMock", false); } catch (Throwable ignored) {}
    }

    private static void writeField(Object obj, double value, boolean latitude) {
        String[] names = latitude
                ? new String[]{"latitude", "mLatitude", "lat", "a", "c", "f", "h"}
                : new String[]{"longitude", "mLongitude", "lng", "lon", "b", "d", "g", "i"};
        Class<?> c = obj.getClass();
        while (c != null && c != Object.class) {
            for (String n : names) {
                try {
                    Field f = c.getDeclaredField(n);
                    f.setAccessible(true);
                    if (f.getType() == double.class) {
                        f.setDouble(obj, value);
                        return;
                    }
                    if (f.getType() == float.class) {
                        f.setFloat(obj, (float) value);
                        return;
                    }
                } catch (Throwable ignored) {
                }
            }
            c = c.getSuperclass();
        }
    }

    private static void hookAll(Class<?> c, String method, XC_MethodHook cb) {
        try {
            XposedBridge.hookAllMethods(c, method, cb);
        } catch (Throwable ignored) {
        }
    }

    private static Class<?> find(String name, ClassLoader cl) {
        return XposedHelpers.findClassIfExists(name, cl);
    }

    private static void hookConst(Class<?> c, String method, final String value) {
        hookAll(c, method, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) { p.setResult(value); }
        });
    }

    private static XC_MethodHook afterDouble(final double v) {
        return new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) { p.setResult(v); }
        };
    }

    private static XC_MethodHook afterFloat(final float v) {
        return new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) { p.setResult(v); }
        };
    }
}
