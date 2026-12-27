package com.ncbldl.vloc;

import java.util.ArrayList;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/**
 * 基站信息处理：返回 null / 空列表，让定位 SDK 回退到（已被我们改过的）系统 Location。
 * 公开的企微/钉钉模块都会把 getCellLocation、getAllCellInfo 之类掐掉，避免「基站位置与 GPS 对不上」。
 */
final class TelephonyHook {
    private TelephonyHook() {
    }

    static void install(ClassLoader cl) {
        LocationHook.tryHook("android.telephony.TelephonyManager", cl, "getCellLocation", new Class[0],
                new XC_MethodHook() {
                    @Override protected void afterHookedMethod(MethodHookParam param) { param.setResult(null); }
                });
        LocationHook.tryHook("android.telephony.TelephonyManager", cl, "getAllCellInfo", new Class[0],
                new XC_MethodHook() {
                    @Override protected void afterHookedMethod(MethodHookParam param) {
                        param.setResult(new ArrayList<Object>());
                    }
                });
        LocationHook.tryHook("android.telephony.TelephonyManager", cl, "getNeighboringCellInfo", new Class[0],
                new XC_MethodHook() {
                    @Override protected void afterHookedMethod(MethodHookParam param) {
                        param.setResult(new ArrayList<Object>());
                    }
                });
        // PhoneStateListener 的基站回调也掐掉
        try {
            Class<?> psl = Class.forName("android.telephony.PhoneStateListener");
            LocationHook.tryHook("android.telephony.PhoneStateListener", cl, "onCellInfoChanged",
                    new Class[]{java.util.List.class}, new XC_MethodHook() {
                        @Override protected void beforeHookedMethod(MethodHookParam param) { param.setResult(null); }
                    });
            LocationHook.tryHook("android.telephony.PhoneStateListener", cl, "onCellLocationChanged",
                    new Class[]{Class.forName("android.telephony.CellLocation")}, new XC_MethodHook() {
                        @Override protected void beforeHookedMethod(MethodHookParam param) { param.setResult(null); }
                    });
        } catch (Throwable t) {
            XposedBridge.log("[vloc] PhoneStateListener hook 跳过: " + t);
        }
    }
}
