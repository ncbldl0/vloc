package com.ncbldl.vloc;

import java.util.Locale;

/**
 * NMEA 语句改写：把 GGA / RMC / GLL 里的经纬度换成假坐标（WGS-84 格式），并重算校验和。
 * 各定位 SDK 解析 NMEA 后得到的仍是目标点，避免「GPS 原始数据」和「定位结果」对不上。
 */
final class NmeaRewriter {
    private NmeaRewriter() {
    }

    /** 是带坐标的语句（GGA/RMC/GLL）就改写，其它原样返回 */
    static String rewrite(String sentence, double lat, double lng) {
        if (sentence == null || !sentence.startsWith("$")) return sentence;
        try {
            int star = sentence.indexOf('*');
            String head = star > 0 ? sentence.substring(0, star) : sentence;
            String[] f = head.split(",", -1);
            if (f.length < 7) return sentence;
            String type = f[0];
            boolean gga = type.endsWith("GGA");
            boolean rmc = type.endsWith("RMC");
            boolean gll = type.endsWith("GLL");
            if (!gga && !rmc && !gll) return sentence;

            if (gga) {
                // $--GGA,time,lat,N/S,lon,E/W,fix,sats,hdop,alt,M,geoid,M,age,station
                f[2] = formatLat(lat);
                f[3] = lat >= 0 ? "N" : "S";
                f[4] = formatLng(lng);
                f[5] = lng >= 0 ? "E" : "W";
                f[6] = "1";  // fix quality: GPS
                if (f.length > 7) f[7] = "08"; // 卫星数
            } else if (rmc) {
                // $--RMC,time,status,lat,N/S,lon,E/W,speed,course,date,magvar,magdir,mode
                f[2] = "A";
                f[3] = formatLat(lat);
                f[4] = lat >= 0 ? "N" : "S";
                f[5] = formatLng(lng);
                f[6] = lng >= 0 ? "E" : "W";
            } else { // GLL
                // $--GLL,lat,N/S,lon,E/W,time,status,mode
                f[1] = formatLat(lat);
                f[2] = lat >= 0 ? "N" : "S";
                f[3] = formatLng(lng);
                f[4] = lng >= 0 ? "E" : "W";
                if (f.length > 6) f[6] = "A";
            }
            String body = join(f);
            return body + checksum(body);
        } catch (Throwable t) {
            return sentence;
        }
    }

    /** 度分格式：ddmm.mmmmm */
    private static String formatLat(double lat) {
        double a = Math.abs(lat);
        int d = (int) a;
        double m = (a - d) * 60.0;
        return String.format(Locale.US, "%02d%08.5f", d, m);
    }

    private static String formatLng(double lng) {
        double a = Math.abs(lng);
        int d = (int) a;
        double m = (a - d) * 60.0;
        return String.format(Locale.US, "%03d%08.5f", d, m);
    }

    private static String join(String[] f) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < f.length; i++) {
            if (i > 0) sb.append(',');
            sb.append(f[i]);
        }
        return sb.toString();
    }

    /** 计算 $... 之后的 *XX 校验和 */
    static String checksum(String body) {
        int sum = 0;
        for (int i = 1; i < body.length(); i++) sum ^= body.charAt(i);
        return String.format(Locale.US, "*%02X", sum & 0xFF);
    }
}
