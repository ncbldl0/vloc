package com.ncbldl.vloc;

import android.location.GpsStatus;
import android.location.LocationManager;
import android.location.OnNmeaMessageListener;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Map;
import java.util.WeakHashMap;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * NMEA 监听包装：App 注册的 OnNmeaMessageListener / GpsStatus.NmeaListener 会被代理，
 * 回调里的 $GxGGA / $GxRMC / $GxGLL 经纬度先改写再交给原监听器。
 */
final class NmeaHook {
    private static final Map<Object, Object> PROXIES = new WeakHashMap<Object, Object>();
    private static final Map<Object, Object> REVERSE = new WeakHashMap<Object, Object>();

    private NmeaHook() {
    }

    static void install(final ClassLoader cl, final Config cfg) {
        XC_MethodHook addHook = new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                for (int i = 0; i < param.args.length; i++) {
                    Object a = param.args[i];
                    if (a == null) continue;
                    Object p = wrap(a, cfg);
                    if (p != null) param.args[i] = p;
                }
            }
        };
        XC_MethodHook removeHook = new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                for (int i = 0; i < param.args.length; i++) {
                    Object p = REVERSE.get(param.args[i]);
                    if (p != null) param.args[i] = p;
                }
            }
        };
        try {
            XposedBridge.hookAllMethods(LocationManager.class, "addNmeaListener", addHook);
            XposedBridge.hookAllMethods(LocationManager.class, "removeNmeaListener", removeHook);
        } catch (Throwable t) {
            XposedBridge.log("[vloc] NMEA listener hook 失败: " + t);
        }
    }

    /** 只包装两种 NMEA 监听接口，其它对象原样返回 null 表示不处理 */
    private static Object wrap(final Object listener, final Config cfg) {
        try {
            if (listener instanceof OnNmeaMessageListener) {
                synchronized (PROXIES) {
                    Object old = PROXIES.get(listener);
                    if (old != null) return old;
                }
                Object proxy = Proxy.newProxyInstance(listener.getClass().getClassLoader(),
                        new Class[]{OnNmeaMessageListener.class}, new InvocationHandler() {
                            @Override
                            public Object invoke(Object p, Method m, Object[] args) throws Throwable {
                                if (args != null) {
                                    for (int i = 0; i < args.length; i++) {
                                        if (args[i] instanceof String) {
                                            args[i] = rewrite((String) args[i], cfg);
                                        }
                                    }
                                }
                                try {
                                    return m.invoke(listener, args);
                                } catch (java.lang.reflect.InvocationTargetException e) {
                                    throw e.getCause() == null ? e : e.getCause();
                                }
                            }
                        });
                synchronized (PROXIES) {
                    PROXIES.put(listener, proxy);
                    REVERSE.put(proxy, listener);
                }
                return proxy;
            }
            if (listener instanceof GpsStatus.NmeaListener) {
                synchronized (PROXIES) {
                    Object old = PROXIES.get(listener);
                    if (old != null) return old;
                }
                Object proxy = Proxy.newProxyInstance(listener.getClass().getClassLoader(),
                        new Class[]{GpsStatus.NmeaListener.class}, new InvocationHandler() {
                            @Override
                            public Object invoke(Object p, Method m, Object[] args) throws Throwable {
                                if (args != null) {
                                    for (int i = 0; i < args.length; i++) {
                                        if (args[i] instanceof String) {
                                            args[i] = rewrite((String) args[i], cfg);
                                        }
                                    }
                                }
                                try {
                                    return m.invoke(listener, args);
                                } catch (java.lang.reflect.InvocationTargetException e) {
                                    throw e.getCause() == null ? e : e.getCause();
                                }
                            }
                        });
                synchronized (PROXIES) {
                    PROXIES.put(listener, proxy);
                    REVERSE.put(proxy, listener);
                }
                return proxy;
            }
        } catch (Throwable t) {
            XposedBridge.log("[vloc] NMEA 包装失败: " + t);
        }
        return null;
    }

    private static String rewrite(String sentence, Config cfg) {
        try {
            double[] w = CoordUtil.gcj02ToWgs84(cfg.lat, cfg.lng);
            return NmeaRewriter.rewrite(sentence, w[0], w[1]);
        } catch (Throwable t) {
            return sentence;
        }
    }
}
