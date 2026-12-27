package com.ncbldl.vloc;

import android.net.wifi.ScanResult;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.SystemClock;

import java.util.ArrayList;
import java.util.List;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * WiFi / 指纹处理（参考 NoCell 的思路）：
 * - 没开「伪造办公 WiFi」时：清空 getScanResults、把 SSID/BSSID/MAC 抹成占位值，
 *   防止企业微信/钉钉拿 WiFi 指纹 + 基站反查真实位置覆盖假坐标；
 * - 开了「伪造办公 WiFi」时：返回填的 SSID/BSSID，并伪造一条对应的扫描结果（附近 WiFi 考勤用）。
 */
final class WifiHook {
    private WifiHook() {
    }

    static void install(ClassLoader cl, final Config cfg) {
        final boolean fake = cfg.fakeWifi && (cfg.wifiSsid != null && cfg.wifiSsid.trim().length() > 0);
        final String ssid = quote(cfg.wifiSsid);
        final String plainSsid = cfg.wifiSsid == null ? "" : cfg.wifiSsid.trim().replace("\"", "");
        final String bssid = cfg.wifiBssid == null ? "" : cfg.wifiBssid.trim();

        LocationHook.tryHook("android.net.wifi.WifiInfo", cl, "getSSID", new Class[0], new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) {
                param.setResult(fake ? ssid : "<unknown ssid>");
            }
        });
        LocationHook.tryHook("android.net.wifi.WifiInfo", cl, "getBSSID", new Class[0], new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) {
                param.setResult(fake && bssid.length() > 0 ? bssid : "02:00:00:00:00:00");
            }
        });
        LocationHook.tryHook("android.net.wifi.WifiInfo", cl, "getHiddenSSID", new Class[0], new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) { param.setResult(false); }
        });
        LocationHook.tryHook("android.net.wifi.WifiInfo", cl, "getMacAddress", new Class[0], new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) { param.setResult("02:00:00:00:00:00"); }
        });

        if (!fake) {
            LocationHook.tryHook("android.net.wifi.WifiManager", cl, "getScanResults", new Class[0], new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    param.setResult(new ArrayList<ScanResult>());
                }
            });
            return;
        }

        LocationHook.tryHook("android.net.wifi.WifiManager", cl, "isWifiEnabled", new Class[0], new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) { param.setResult(true); }
        });
        LocationHook.tryHook("android.net.wifi.WifiManager", cl, "getWifiState", new Class[0], new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) {
                param.setResult(WifiManager.WIFI_STATE_ENABLED);
            }
        });
        // 附近 WiFi 列表：只放一条伪造的办公 AP
        LocationHook.tryHook("android.net.wifi.WifiManager", cl, "getScanResults", new Class[0], new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                if (plainSsid.length() == 0 || bssid.length() == 0) return;
                List<ScanResult> fakeList = new ArrayList<ScanResult>();
                try {
                    ScanResult sr = (ScanResult) XposedHelpers.newInstance(ScanResult.class, new Object[0]);
                    sr.SSID = plainSsid;
                    sr.BSSID = bssid;
                    sr.capabilities = "[WPA2-PSK-CCMP][ESS]";
                    sr.frequency = 2437;
                    sr.level = -52;
                    sr.timestamp = SystemClock.elapsedRealtime() * 1000L;
                    fakeList.add(sr);
                    param.setResult(fakeList);
                } catch (Throwable t) {
                    XposedBridge.log("[vloc] 伪造 ScanResult 失败: " + t);
                }
            }
        });
        // 没连 WiFi 时 getConnectionInfo() 可能返回 null，造一个假 WifiInfo
        LocationHook.tryHook("android.net.wifi.WifiManager", cl, "getConnectionInfo", new Class[0],
                new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (param.getResult() != null) return;
                        try {
                            Object info = XposedHelpers.newInstance(WifiInfo.class, new Object[0]);
                            XposedHelpers.setObjectField(info, "mSSID", ssid);
                            XposedHelpers.setObjectField(info, "mBSSID", bssid);
                            param.setResult(info);
                        } catch (Throwable t) {
                            XposedBridge.log("[vloc] 创建假 WifiInfo 失败: " + t);
                        }
                    }
                });
    }

    /** SSID 按 Android 约定带双引号，如 "\"Office-WiFi\"" */
    private static String quote(String s) {
        if (s == null) return "\"\"";
        s = s.trim();
        if (s.startsWith("\"") && s.endsWith("\"") && s.length() >= 2) return s;
        return "\"" + s + "\"";
    }
}
