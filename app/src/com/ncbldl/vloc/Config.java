package com.ncbldl.vloc;

import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import android.net.Uri;
import android.os.Bundle;

import de.robv.android.xposed.XSharedPreferences;
import de.robv.android.xposed.XposedBridge;

/**
 * 模块配置。
 * 模块 App 侧用 {@link #loadLocal(Context)} / {@link #saveLocal(Context)} 读写 SharedPreferences；
 * 被注入的进程（企业微信 / 钉钉 / 微信等）通过 ContentProvider 读取，ContentProvider 不可用时退回 XSharedPreferences。
 */
public final class Config {
    public static final String PREFS = "vloc";
    public static final String AUTHORITY = "com.ncbldl.vloc.config";

    /** 总开关 */
    public boolean enabled = false;
    /** GCJ-02 纬度 */
    public double lat = 39.908722;
    /** GCJ-02 经度 */
    public double lng = 116.397496;
    /** 定位精度（米），给个合理值 10~30 */
    public float accuracy = 12f;
    /** 海拔（米） */
    public double altitude = 43.0;
    public boolean hookWeWork = true;
    public boolean hookDingTalk = true;
    /** 其他应用（如微信，需在 LSPosed 作用域里手动勾选，未验证） */
    public boolean hookOthers = true;
    /** 是否屏蔽 Root / Xposed 检测 */
    public boolean hideDetect = true;
    /** 是否伪造 WiFi 信息（公司要求连办公 WiFi 打卡时用） */
    public boolean fakeWifi = false;
    public String wifiSsid = "";
    public String wifiBssid = "";

    public Config copy() {
        Config c = new Config();
        c.enabled = enabled;
        c.lat = lat;
        c.lng = lng;
        c.accuracy = accuracy;
        c.altitude = altitude;
        c.hookWeWork = hookWeWork;
        c.hookDingTalk = hookDingTalk;
        c.hookOthers = hookOthers;
        c.hideDetect = hideDetect;
        c.fakeWifi = fakeWifi;
        c.wifiSsid = wifiSsid;
        c.wifiBssid = wifiBssid;
        return c;
    }

    /** 打成 Bundle，供 ContentProvider.call() 跨进程传递 */
    public Bundle toBundle() {
        Bundle b = new Bundle();
        b.putBoolean("enabled", enabled);
        b.putDouble("lat", lat);
        b.putDouble("lng", lng);
        b.putFloat("accuracy", accuracy);
        b.putDouble("altitude", altitude);
        b.putBoolean("hookWeWork", hookWeWork);
        b.putBoolean("hookDingTalk", hookDingTalk);
        b.putBoolean("hookOthers", hookOthers);
        b.putBoolean("hideDetect", hideDetect);
        b.putBoolean("fakeWifi", fakeWifi);
        b.putString("wifiSsid", wifiSsid == null ? "" : wifiSsid);
        b.putString("wifiBssid", wifiBssid == null ? "" : wifiBssid);
        return b;
    }

    /** 从 Bundle 还原配置 */
    public static Config fromBundle(Bundle b) {
        Config c = new Config();
        if (b == null) return c;
        c.enabled = b.getBoolean("enabled", false);
        c.lat = b.getDouble("lat", c.lat);
        c.lng = b.getDouble("lng", c.lng);
        c.accuracy = b.getFloat("accuracy", c.accuracy);
        c.altitude = b.getDouble("altitude", c.altitude);
        c.hookWeWork = b.getBoolean("hookWeWork", true);
        c.hookDingTalk = b.getBoolean("hookDingTalk", true);
        c.hookOthers = b.getBoolean("hookOthers", true);
        c.hideDetect = b.getBoolean("hideDetect", true);
        c.fakeWifi = b.getBoolean("fakeWifi", false);
        c.wifiSsid = b.getString("wifiSsid", "");
        c.wifiBssid = b.getString("wifiBssid", "");
        return c;
    }

    /** 模块 App 自己读取配置：普通文件优先（Android 17 上 SharedPreferences 跨版本/root 写文件不可靠），再退回 SharedPreferences */
    public static Config loadLocal(Context ctx) {
        Config f = readKv(new File(ctx.getFilesDir(), UI_FILE));
        if (f != null) return f;
        SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        Config c = new Config();
        c.enabled = sp.getBoolean("enabled", false);
        c.lat = Double.longBitsToDouble(sp.getLong("lat", Double.doubleToLongBits(c.lat)));
        c.lng = Double.longBitsToDouble(sp.getLong("lng", Double.doubleToLongBits(c.lng)));
        c.accuracy = sp.getFloat("accuracy", c.accuracy);
        c.altitude = Double.longBitsToDouble(sp.getLong("altitude", Double.doubleToLongBits(c.altitude)));
        c.hookWeWork = sp.getBoolean("hookWeWork", true);
        c.hookDingTalk = sp.getBoolean("hookDingTalk", true);
        c.hookOthers = sp.getBoolean("hookOthers", true);
        c.hideDetect = sp.getBoolean("hideDetect", true);
        c.fakeWifi = sp.getBoolean("fakeWifi", false);
        c.wifiSsid = sp.getString("wifiSsid", "");
        c.wifiBssid = sp.getString("wifiBssid", "");
        return c;
    }

    /** 模块 App 保存配置：写普通文件（同步落盘），SharedPreferences 也保留一份 */
    public void saveLocal(Context ctx) {
        writeKv(new File(ctx.getFilesDir(), UI_FILE), this);
        SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        SharedPreferences.Editor e = sp.edit();
        e.putBoolean("enabled", enabled);
        e.putLong("lat", Double.doubleToLongBits(lat));
        e.putLong("lng", Double.doubleToLongBits(lng));
        e.putFloat("accuracy", accuracy);
        e.putLong("altitude", Double.doubleToLongBits(altitude));
        e.putBoolean("hookWeWork", hookWeWork);
        e.putBoolean("hookDingTalk", hookDingTalk);
        e.putBoolean("hookOthers", hookOthers);
        e.putBoolean("hideDetect", hideDetect);
        e.putBoolean("fakeWifi", fakeWifi);
        e.putString("wifiSsid", wifiSsid == null ? "" : wifiSsid);
        e.putString("wifiBssid", wifiBssid == null ? "" : wifiBssid);
        e.apply();
    }

    // ---------------------------------------------------------------- 进程间配置缓存（被注入进程用）

    private static final String CACHE_FILE = "vloc_cfg.txt";
    private static final String UI_FILE = "vloc_ui.txt";

    /** 被注入进程读取上次广播落盘的配置；没有则返回 null */
    public static Config loadFromCache(Context ctx) {
        return readKv(new File(ctx.getFilesDir(), CACHE_FILE));
    }

    /** 被注入进程收到配置广播后，把配置写到自己私有目录，下次进程启动直接读 */
    public static void saveCache(Context ctx, Config c) {
        writeKv(new File(ctx.getFilesDir(), CACHE_FILE), c);
    }

    /** 读 key=value 配置；文件不存在/损坏返回 null */
    private static Config readKv(File f) {
        try {
            if (f == null || !f.exists()) return null;
            Config c = new Config();
            BufferedReader br = new BufferedReader(new InputStreamReader(new FileInputStream(f), "UTF-8"));
            String line;
            while ((line = br.readLine()) != null) {
                int i = line.indexOf('=');
                if (i <= 0) continue;
                String k = line.substring(0, i).trim();
                String v = line.substring(i + 1).trim();
                if ("enabled".equals(k)) c.enabled = "1".equals(v) || "true".equals(v);
                else if ("lat".equals(k)) c.lat = Double.parseDouble(v);
                else if ("lng".equals(k)) c.lng = Double.parseDouble(v);
                else if ("accuracy".equals(k)) c.accuracy = Float.parseFloat(v);
                else if ("altitude".equals(k)) c.altitude = Double.parseDouble(v);
                else if ("hookWeWork".equals(k)) c.hookWeWork = "1".equals(v) || "true".equals(v);
                else if ("hookDingTalk".equals(k)) c.hookDingTalk = "1".equals(v) || "true".equals(v);
                else if ("hookOthers".equals(k)) c.hookOthers = "1".equals(v) || "true".equals(v);
                else if ("hideDetect".equals(k)) c.hideDetect = "1".equals(v) || "true".equals(v);
                else if ("fakeWifi".equals(k)) c.fakeWifi = "1".equals(v) || "true".equals(v);
                else if ("wifiSsid".equals(k)) c.wifiSsid = v;
                else if ("wifiBssid".equals(k)) c.wifiBssid = v;
            }
            br.close();
            return c;
        } catch (Throwable t) {
            return null;
        }
    }

    /** 同步写 key=value 配置 */
    private static void writeKv(File f, Config c) {
        try {
            FileOutputStream fos = new FileOutputStream(f);
            StringBuilder sb = new StringBuilder();
            sb.append("enabled=").append(c.enabled ? 1 : 0).append('\n');
            sb.append("lat=").append(c.lat).append('\n');
            sb.append("lng=").append(c.lng).append('\n');
            sb.append("accuracy=").append(c.accuracy).append('\n');
            sb.append("altitude=").append(c.altitude).append('\n');
            sb.append("hookWeWork=").append(c.hookWeWork ? 1 : 0).append('\n');
            sb.append("hookDingTalk=").append(c.hookDingTalk ? 1 : 0).append('\n');
            sb.append("hookOthers=").append(c.hookOthers ? 1 : 0).append('\n');
            sb.append("hideDetect=").append(c.hideDetect ? 1 : 0).append('\n');
            sb.append("fakeWifi=").append(c.fakeWifi ? 1 : 0).append('\n');
            sb.append("wifiSsid=").append(c.wifiSsid == null ? "" : c.wifiSsid).append('\n');
            sb.append("wifiBssid=").append(c.wifiBssid == null ? "" : c.wifiBssid).append('\n');
            fos.write(sb.toString().getBytes("UTF-8"));
            fos.getFD().sync();
            fos.close();
        } catch (Throwable ignored) {
        }
    }

    /** 把另一份配置的字段拷进当前对象（hook 闭包持有同一对象，改了立即生效） */
    public void copyFrom(Config o) {
        enabled = o.enabled;
        lat = o.lat;
        lng = o.lng;
        accuracy = o.accuracy;
        altitude = o.altitude;
        hookWeWork = o.hookWeWork;
        hookDingTalk = o.hookDingTalk;
        hookOthers = o.hookOthers;
        hideDetect = o.hideDetect;
        fakeWifi = o.fakeWifi;
        wifiSsid = o.wifiSsid;
        wifiBssid = o.wifiBssid;
    }

    /**
     * 被注入进程读取配置：
     * 1) ContentResolver.call 走模块的 ConfigProvider（首选）
     * 2) 失败则退回 XSharedPreferences
     * 3) 再失败用默认值（enabled=false 即不生效）
     */
    public static Config loadFromHook(Context ctx) {
        try {
            if (ctx != null) {
                ContentResolver cr = ctx.getContentResolver();
                Bundle b = cr.call(Uri.parse("content://" + AUTHORITY), "get", null, null);
                if (b != null) {
                    XposedBridge.log("[vloc] 配置来自 ContentProvider enabled=" + b.getBoolean("enabled", false));
                    return fromBundle(b);
                }
                XposedBridge.log("[vloc] ContentProvider 返回 null");
            }
        } catch (Throwable t) {
            XposedBridge.log("[vloc] ContentProvider 调用失败: " + t);
        }
        try {
            XSharedPreferences xsp = new XSharedPreferences("com.ncbldl.vloc", PREFS);
            xsp.reload();
            Config c = new Config();
            c.enabled = xsp.getBoolean("enabled", false);
            long latBits = xsp.getLong("lat", Double.doubleToLongBits(c.lat));
            long lngBits = xsp.getLong("lng", Double.doubleToLongBits(c.lng));
            c.lat = Double.longBitsToDouble(latBits);
            c.lng = Double.longBitsToDouble(lngBits);
            c.accuracy = xsp.getFloat("accuracy", c.accuracy);
            c.altitude = Double.longBitsToDouble(xsp.getLong("altitude", Double.doubleToLongBits(c.altitude)));
            c.hookWeWork = xsp.getBoolean("hookWeWork", true);
            c.hookDingTalk = xsp.getBoolean("hookDingTalk", true);
            c.hookOthers = xsp.getBoolean("hookOthers", true);
            c.hideDetect = xsp.getBoolean("hideDetect", true);
            c.fakeWifi = xsp.getBoolean("fakeWifi", false);
            c.wifiSsid = xsp.getString("wifiSsid", "");
            c.wifiBssid = xsp.getString("wifiBssid", "");
            XposedBridge.log("[vloc] 配置来自 XSharedPreferences enabled=" + c.enabled);
            return c;
        } catch (Throwable t) {
            XposedBridge.log("[vloc] XSharedPreferences 失败: " + t);
        }
        return new Config();
    }
}
