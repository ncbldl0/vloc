package com.ncbldl.vloc;

import android.location.GpsStatus;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.SystemClock;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * 框架层定位 hook（覆盖企业微信 / 钉钉两条定位链路）：
 * - 所有 Location 对象的 getter 返回假坐标（Parcel 反序列化直接写字段，只有 getter hook 才盖得住）
 * - 构造器与 setter 把字段本身也写成假坐标；getLastKnownLocation / getLastLocation / getCurrentLocation
 *   / requestLocationUpdates / requestSingleUpdate 主动回调假坐标（首帧就是目标点）
 * - LocationListenerTransport 回调参数原位改写（Location / List<Location>）
 * - GPS 状态、卫星数伪造；NMEA 语句改写；拒绝 GNSS 原始测量 / 导航电文注册
 */
final class LocationHook {
    private static final String LOC = "android.location.Location";
    private static final String LM = "android.location.LocationManager";

    /** 防止 applyFake 调用 setter 时再次进入 hook 造成递归 */
    private static final ThreadLocal<Boolean> APPLYING = new ThreadLocal<Boolean>();

    private LocationHook() {
    }

    static void install(final ClassLoader cl, final Config cfg) {
        // ---------- Location 构造器 ----------
        hookCtor(cl, cfg, "<init>", new Class[]{String.class});
        hookCtor(cl, cfg, "<init>", new Class[]{Location.class});

        // ---------- setter：字段本身也改成假值 ----------
        hookSetter(cl, cfg, "setLatitude", double.class);
        hookSetter(cl, cfg, "setLongitude", double.class);
        hookSetter(cl, cfg, "setAltitude", double.class);
        hookSetter(cl, cfg, "setAccuracy", float.class);
        hookSetter(cl, cfg, "setSpeed", float.class);
        hookSetter(cl, cfg, "setBearing", float.class);
        hookSetter(cl, cfg, "setTime", long.class);
        hookSetter(cl, cfg, "setElapsedRealtimeNanos", long.class);

        // ---------- getter：最终出口 ----------
        hookGetter(cl, "getLatitude", new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) { param.setResult(cfg.lat); }
        });
        hookGetter(cl, "getLongitude", new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) { param.setResult(cfg.lng); }
        });
        hookGetter(cl, "getAccuracy", new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) { param.setResult(cfg.accuracy); }
        });
        hookGetter(cl, "getAltitude", new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) { param.setResult(cfg.altitude); }
        });
        hookGetter(cl, "getSpeed", new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) { param.setResult(0f); }
        });
        hookGetter(cl, "getBearing", new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) { param.setResult(0f); }
        });
        hookGetter(cl, "getTime", new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) { param.setResult(System.currentTimeMillis()); }
        });
        hookGetter(cl, "getElapsedRealtimeNanos", new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) { param.setResult(SystemClock.elapsedRealtimeNanos()); }
        });
        hookGetter(cl, "getProvider", new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) { param.setResult("gps"); }
        });
        hookGetter(cl, "isFromMockProvider", new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) { param.setResult(false); }
        });
        hookGetter(cl, "isMock", new XC_MethodHook() { // API 31+
            @Override protected void afterHookedMethod(MethodHookParam param) { param.setResult(false); }
        });
        hookGetter(cl, "hasAccuracy", new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) { param.setResult(true); }
        });
        hookGetter(cl, "hasAltitude", new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) { param.setResult(true); }
        });
        hookGetter(cl, "hasSpeed", new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) { param.setResult(false); }
        });
        hookGetter(cl, "hasBearing", new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) { param.setResult(false); }
        });

        // ---------- LocationManager ----------
        tryHook(LM, cl, "isProviderEnabled", new Class[]{String.class}, new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                String p = param.args.length > 0 ? String.valueOf(param.args[0]) : "";
                if ("mock".equals(p)) {
                    param.setResult(false); // 有 mock provider 本身就是检测点
                } else if ("gps".equals(p) || "network".equals(p) || "fused".equals(p) || "passive".equals(p)) {
                    param.setResult(true);
                }
            }
        });
        tryHook(LM, cl, "isLocationEnabled", new Class[0], new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) { param.setResult(true); }
        });
        tryHook(LM, cl, "getLastKnownLocation", new Class[]{String.class}, new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                Object r = param.getResult();
                if (r instanceof Location) {
                    applyFake((Location) r, cfg);
                } else {
                    param.setResult(newFakeLocation(cfg));
                }
            }
        });
        // hidden API: LocationManager.getLastLocation()（部分 ROM 有）
        tryHook(LM, cl, "getLastLocation", new Class[0], new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) { param.setResult(newFakeLocation(cfg)); }
        });
        // API 30+: getCurrentLocation(provider, cancellationSignal, executor, consumer)
        try {
            XposedBridge.hookAllMethods(LocationManager.class, "getCurrentLocation", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    Location fake = newFakeLocation(cfg);
                    boolean delivered = false;
                    for (Object a : param.args) {
                        if (a instanceof java.util.function.Consumer) {
                            try {
                                ((java.util.function.Consumer) a).accept(fake);
                                delivered = true;
                            } catch (Throwable ignored) {
                            }
                        } else if (a instanceof LocationListener) {
                            try {
                                ((LocationListener) a).onLocationChanged(fake);
                                delivered = true;
                            } catch (Throwable ignored) {
                            }
                        }
                    }
                    if (delivered) param.setResult(null);
                }
            });
        } catch (Throwable t) {
            XposedBridge.log("[vloc] hook getCurrentLocation 跳过: " + t);
        }
        // requestLocationUpdates / requestSingleUpdate：拿到监听器立刻喂一发假坐标
        XC_MethodHook feedListener = new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                for (Object a : param.args) {
                    if (a instanceof LocationListener) {
                        try {
                            ((LocationListener) a).onLocationChanged(newFakeLocation(cfg));
                        } catch (Throwable ignored) {
                        }
                        return;
                    }
                }
            }
        };
        try {
            XposedBridge.hookAllMethods(LocationManager.class, "requestLocationUpdates", feedListener);
            XposedBridge.hookAllMethods(LocationManager.class, "requestSingleUpdate", feedListener);
        } catch (Throwable t) {
            XposedBridge.log("[vloc] hook requestLocationUpdates 跳过: " + t);
        }

        XC_MethodHook ensureGps = new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) { ensureGpsInList(param); }
        };
        tryHook(LM, cl, "getProviders", new Class[]{boolean.class}, ensureGps);
        tryHook(LM, cl, "getProviders", new Class[]{android.location.Criteria.class, boolean.class}, ensureGps);
        tryHook(LM, cl, "getAllProviders", new Class[0], ensureGps);
        tryHook(LM, cl, "getBestProvider", new Class[]{android.location.Criteria.class, boolean.class}, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) { param.setResult("gps"); }
        });

        // ---------- GPS 状态：卫星数伪造 ----------
        tryHook(LM, cl, "getGpsStatus", new Class[]{GpsStatus.class}, new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                Object r = param.getResult();
                if (r instanceof GpsStatus) {
                    patchGpsStatus((GpsStatus) r);
                    param.setResult(r);
                }
            }
        });
        tryHook(LM, cl, "addGpsStatusListener", new Class[]{GpsStatus.Listener.class}, new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                if (param.args.length < 1 || param.args[0] == null) return;
                try {
                    XposedHelpers.callMethod(param.args[0], "onGpsStatusChanged", 1); // STARTED
                    XposedHelpers.callMethod(param.args[0], "onGpsStatusChanged", 3); // FIRST_FIX
                } catch (Throwable ignored) {
                }
            }
        });

        // ---------- 拒绝 GNSS 原始测量 / 导航电文（会暴露卫星数据对不上） ----------
        XC_MethodHook refuse = new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) { param.setResult(false); }
        };
        try {
            XposedBridge.hookAllMethods(LocationManager.class, "registerGnssMeasurementsCallback", refuse);
            XposedBridge.hookAllMethods(LocationManager.class, "registerGnssNavigationMessageCallback", refuse);
        } catch (Throwable t) {
            XposedBridge.log("[vloc] hook GNSS 回调跳过: " + t);
        }

        // ---------- 回调传输层：Location / List<Location> 原位改写 ----------
        String[] transports = {
                "android.location.LocationManager$LocationListenerTransport",
                "android.location.LocationManager$ListenerTransport"
        };
        for (String name : transports) {
            Class<?> cls = XposedHelpers.findClassIfExists(name, cl);
            if (cls == null) continue;
            try {
                XposedBridge.hookAllMethods(cls, "onLocationChanged", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.args == null) return;
                        for (Object a : param.args) {
                            if (a instanceof Location) {
                                applyFake((Location) a, cfg);
                            } else if (a instanceof List) {
                                for (Object o : (List<?>) a) {
                                    if (o instanceof Location) applyFake((Location) o, cfg);
                                }
                            }
                        }
                    }
                });
            } catch (Throwable t) {
                XposedBridge.log("[vloc] hook " + name + " 跳过: " + t);
            }
        }

        // ---------- NMEA 改写 ----------
        NmeaHook.install(cl, cfg);
    }

    /** 生成一个新的假 Location（provider=gps） */
    static Location newFakeLocation(Config cfg) {
        Location l = new Location("gps");
        l.setLatitude(cfg.lat);
        l.setLongitude(cfg.lng);
        l.setAccuracy(cfg.accuracy);
        l.setAltitude(cfg.altitude);
        l.setSpeed(0f);
        l.setBearing(0f);
        l.setTime(System.currentTimeMillis());
        l.setElapsedRealtimeNanos(SystemClock.elapsedRealtimeNanos());
        try {
            XposedHelpers.callMethod(l, "setMock", false);
        } catch (Throwable ignored) {
        }
        return l;
    }

    private static void hookCtor(ClassLoader cl, final Config cfg, String name, Class<?>[] types) {
        tryHook(LOC, cl, name, types, new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                if (param.thisObject instanceof Location) {
                    applyFake((Location) param.thisObject, cfg);
                }
            }
        });
    }

    private static void hookSetter(ClassLoader cl, final Config cfg, String name, final Class<?> type) {
        tryHook(LOC, cl, name, new Class[]{type}, new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                if (Boolean.TRUE.equals(APPLYING.get())) return;
                if (param.thisObject instanceof Location) {
                    applyFake((Location) param.thisObject, cfg);
                }
            }
        });
    }

    private static void hookGetter(ClassLoader cl, String name, XC_MethodHook cb) {
        tryHook(LOC, cl, name, new Class[0], cb);
    }

    /**
     * 把假坐标写进 Location 的字段（走公开 setter，期间用 APPLYING 阻断递归 hook）。
     * 时间字段用当前时间，避免 App 认为定位过期。
     */
    static void applyFake(Location loc, Config cfg) {
        if (loc == null || Boolean.TRUE.equals(APPLYING.get())) return;
        APPLYING.set(Boolean.TRUE);
        try {
            loc.setLatitude(cfg.lat);
            loc.setLongitude(cfg.lng);
            loc.setAccuracy(cfg.accuracy);
            loc.setAltitude(cfg.altitude);
            loc.setSpeed(0f);
            loc.setBearing(0f);
            loc.setTime(System.currentTimeMillis());
            loc.setElapsedRealtimeNanos(SystemClock.elapsedRealtimeNanos());
            try {
                XposedHelpers.callMethod(loc, "setMock", false);
            } catch (Throwable ignored) {
            }
        } catch (Throwable t) {
            XposedBridge.log("[vloc] applyFake 异常: " + t);
        } finally {
            APPLYING.remove();
        }
    }

    /** 保证 getProviders 返回的列表里有 gps，同时去掉 mock */
    @SuppressWarnings("unchecked")
    private static void ensureGpsInList(XC_MethodHook.MethodHookParam param) {
        Object r = param.getResult();
        if (!(r instanceof List)) return;
        List<String> list = (List<String>) r;
        try {
            list.remove("mock");
            if (!list.contains("gps")) list.add("gps");
        } catch (Throwable t) {
            List<String> copy = new ArrayList<String>(list);
            copy.remove("mock");
            if (!copy.contains("gps")) copy.add("gps");
            param.setResult(copy);
        }
    }

    /** 反射调用 GpsStatus.setStatus 写入假卫星数据 */
    private static void patchGpsStatus(GpsStatus gss) {
        try {
            Method setStatus = null;
            for (Method m : GpsStatus.class.getDeclaredMethods()) {
                if (m.getName().equals("setStatus") && m.getParameterTypes().length > 1) {
                    setStatus = m;
                    break;
                }
            }
            if (setStatus == null) return;
            setStatus.setAccessible(true);
            int count = 6;
            int[] prns = {1, 2, 3, 4, 5, 6};
            float[] snrs = {28, 31, 33, 30, 27, 29};
            float[] elevations = {45, 38, 60, 22, 55, 31};
            float[] azimuths = {10, 80, 150, 220, 290, 340};
            int mask = 0x3F;
            setStatus.invoke(gss, count, prns, snrs, elevations, azimuths, mask, mask, mask);
        } catch (Throwable ignored) {
        }
    }

    /** 带日志的 findAndHookMethod 包装，找不到方法不抛异常 */
    static void tryHook(String className, ClassLoader cl, String method, Class<?>[] types, XC_MethodHook cb) {
        Object[] args = new Object[types.length + 1];
        System.arraycopy(types, 0, args, 0, types.length);
        args[types.length] = cb;
        try {
            XposedHelpers.findAndHookMethod(className, cl, method, args);
        } catch (Throwable t) {
            XposedBridge.log("[vloc] hook " + className + "." + method + " 跳过: " + t);
        }
    }
}
