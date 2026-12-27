package com.ncbldl.vloc;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.graphics.Insets;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Handler;
import android.os.Looper;
import android.os.Build;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/**
 * 液态玻璃风格配置界面：代码直接搭 UI（无 XML layout），所有交互走弹簧动画。
 */
public class MainActivity extends Activity {
    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;

    private static final int INK = 0xFF0F172A;
    private static final int SUB = 0xFF64748B;

    private IosSwitch swEnabled, swWeWork, swDingTalk, swOthers, swHide, swWifi;
    private GlassEditText etLat, etLng, etAcc, etAlt, etSsid, etBssid;
    private TextView tvStatus;
    private View wifiFields;
    private ScrollView scrollView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(buildUi());
        setupWindow();          // 必须在 setContentView 之后：此时 DecorView 已创建，getInsetsController 才不会 NPE
        fillUi(Config.loadLocal(this));
    }

    /** 沉浸式：内容画到状态栏/导航栏后面，图标用深色，insets 交给 ScrollView 的 padding 处理 */
    private void setupWindow() {
        Window w = getWindow();
        w.setStatusBarColor(0x00000000);
        w.setNavigationBarColor(0x00000000);
        if (Build.VERSION.SDK_INT >= 29) {
            w.setStatusBarContrastEnforced(false);
            w.setNavigationBarContrastEnforced(false);
        }
        if (Build.VERSION.SDK_INT >= 30) {
            w.setDecorFitsSystemWindows(false);
            w.getDecorView(); // 确保 DecorView 已安装
            WindowInsetsController c = w.getInsetsController();
            if (c != null) {
                c.setSystemBarsAppearance(
                        WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                                | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
                        WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                                | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
            }
        } else {
            int flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION;
            if (Build.VERSION.SDK_INT >= 23) flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            if (Build.VERSION.SDK_INT >= 26) flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            w.getDecorView().setSystemUiVisibility(flags);
        }
        w.getDecorView().requestApplyInsets();
    }

    // ---------------------------------------------------------------- UI 搭建

    private View buildUi() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFFEEF3FB);
        root.addView(new LiquidBackground(this), new FrameLayout.LayoutParams(MATCH, MATCH));

        final ScrollView sv = new ScrollView(this);
        scrollView = sv;
        sv.setFillViewport(true);
        sv.setClipToPadding(false);
        sv.setVerticalScrollBarEnabled(false);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        final int baseL = dp(18), baseT = dp(30), baseR = dp(18), baseB = dp(48);
        sv.setPadding(baseL, baseT, baseR, baseB);
        // 沉浸式适配：padding 加上状态栏 / 刘海 / 导航栏的 insets
        sv.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                int l, t, r, b;
                if (Build.VERSION.SDK_INT >= 30) {
                    Insets i = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                    l = i.left;
                    t = i.top;
                    r = i.right;
                    b = i.bottom;
                } else {
                    l = insets.getSystemWindowInsetLeft();
                    t = insets.getSystemWindowInsetTop();
                    r = insets.getSystemWindowInsetRight();
                    b = insets.getSystemWindowInsetBottom();
                }
                v.setPadding(baseL + l, baseT + t, baseR + r, baseB + b);
                return insets;
            }
        });
        root.addView(sv, new FrameLayout.LayoutParams(MATCH, MATCH));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        sv.addView(col, new FrameLayout.LayoutParams(MATCH, WRAP));

        col.addView(buildHeader(), lp(0, 0));
        col.addView(buildMasterCard(), lp(20, 0));
        col.addView(buildCoordCard(), lp(14, 0));
        col.addView(buildScopeCard(), lp(14, 0));
        col.addView(buildWifiCard(), lp(14, 0));

        GlassButton save = new GlassButton(this);
        save.setText("保存配置");
        save.setPrimary(true);
        save.setButtonHeightDp(56);
        save.setTextSizeSp(17);
        save.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                doSave();
            }
        });
        col.addView(save, lp(22, 0));

        tvStatus = new TextView(this);
        tvStatus.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        tvStatus.setTextColor(SUB);
        tvStatus.setGravity(Gravity.CENTER);
        tvStatus.setPadding(0, dp(12), 0, 0);
        col.addView(tvStatus, new LinearLayout.LayoutParams(MATCH, WRAP));

        TextView tip = new TextView(this);
        tip.setText("使用：LSPosed 管理器启用本模块并勾选企业微信 / 钉钉（微信等其他应用需手动勾进作用域，未验证）→ 这里填好坐标点保存 → 强行停止目标 App 后重新打开 → 进打卡页看定位。\n\n坐标用 GCJ-02（高德坐标拾取器取到的值）；手机 GPS 的 WGS84 点「WGS84→GCJ02」转换。日志过滤「vloc」。");
        tip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        tip.setTextColor(0x9964748B);
        tip.setLineSpacing(dp(3), 1f);
        tip.setPadding(dp(6), dp(18), dp(6), 0);
        col.addView(tip, new LinearLayout.LayoutParams(MATCH, WRAP));

        return root;
    }

    private View buildHeader() {
        LinearLayout v = new LinearLayout(this);
        v.setOrientation(LinearLayout.VERTICAL);
        v.setPadding(dp(6), 0, dp(6), 0);

        TextView title = new TextView(this);
        title.setText("虚拟定位");
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 34f);
        title.setTextColor(INK);
        title.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        title.setLetterSpacing(0.01f);
        v.addView(title);

        TextView sub = new TextView(this);
        sub.setText("企业微信 · 钉钉 打卡定位");
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        sub.setTextColor(SUB);
        sub.setLetterSpacing(0.02f);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(WRAP, WRAP);
        slp.topMargin = dp(3);
        v.addView(sub, slp);

        TextView badge = new TextView(this);
        badge.setText("LSPosed 模块 · GCJ-02");
        badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        badge.setTextColor(0xFF334155);
        badge.setGravity(Gravity.CENTER);
        badge.setIncludeFontPadding(false);
        badge.setPadding(dp(11), dp(5), dp(11), dp(5));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(100));
        bg.setColor(0x66FFFFFF);
        bg.setStroke(Math.max(1, dp(1)), 0xCCFFFFFF);
        badge.setBackground(bg);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(WRAP, WRAP);
        blp.topMargin = dp(12);
        v.addView(badge, blp);
        return v;
    }

    private View buildMasterCard() {
        GlassCard card = new GlassCard(this);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(label("启用虚拟定位", 17f, INK, true));
        texts.addView(label("打开后对已选应用生效，改动需强停目标 App", 11.5f, SUB, false));

        row.addView(texts, new LinearLayout.LayoutParams(0, WRAP, 1f));
        swEnabled = new IosSwitch(this);
        row.addView(swEnabled);

        card.addView(row, new LinearLayout.LayoutParams(MATCH, WRAP));
        return card;
    }

    private View buildCoordCard() {
        GlassCard card = new GlassCard(this);
        LinearLayout v = new LinearLayout(this);
        v.setOrientation(LinearLayout.VERTICAL);
        v.addView(sectionTitle("坐标 · GCJ-02"));

        int num = InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL | InputType.TYPE_NUMBER_FLAG_SIGNED;
        etLat = editInput("39.908722", num);
        etLng = editInput("116.397496", num);

        LinearLayout r1 = new LinearLayout(this);
        r1.setOrientation(LinearLayout.HORIZONTAL);
        r1.addView(field("纬度 LAT", etLat), wlp(1f, 0));
        r1.addView(field("经度 LNG", etLng), wlp(1f, 10));
        LinearLayout.LayoutParams r1lp = new LinearLayout.LayoutParams(MATCH, WRAP);
        r1lp.topMargin = dp(12);
        v.addView(r1, r1lp);

        etAcc = editInput("12", InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        etAlt = editInput("43", num);
        LinearLayout r2 = new LinearLayout(this);
        r2.setOrientation(LinearLayout.HORIZONTAL);
        r2.addView(field("精度 · 米", etAcc), wlp(1f, 0));
        r2.addView(field("海拔 · 米", etAlt), wlp(1f, 10));
        LinearLayout.LayoutParams r2lp = new LinearLayout.LayoutParams(MATCH, WRAP);
        r2lp.topMargin = dp(12);
        v.addView(r2, r2lp);

        GlassButton paste = smallBtn("粘贴坐标", "剪贴板");
        GlassButton wgs = smallBtn("WGS84→GCJ02", "转换");
        GlassButton bd = smallBtn("BD09→GCJ02", "转换");
        LinearLayout br = new LinearLayout(this);
        br.setOrientation(LinearLayout.HORIZONTAL);
        br.addView(paste, wlp(1f, 0));
        br.addView(wgs, wlp(1f, 8));
        br.addView(bd, wlp(1f, 8));
        LinearLayout.LayoutParams brlp = new LinearLayout.LayoutParams(MATCH, WRAP);
        brlp.topMargin = dp(14);
        v.addView(br, brlp);

        GlassButton locBtn = new GlassButton(this);
        locBtn.setText("写入当前位置");
        locBtn.setTextSizeSp(13.5f);
        locBtn.setButtonHeightDp(46);
        locBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                onWriteCurrentClick();
            }
        });
        LinearLayout.LayoutParams loclp = new LinearLayout.LayoutParams(MATCH, WRAP);
        loclp.topMargin = dp(10);
        v.addView(locBtn, loclp);

        GlassButton picker = new GlassButton(this);
        picker.setText("打开高德坐标拾取器");
        picker.setTextSizeSp(13.5f);
        picker.setButtonHeightDp(46);
        picker.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://lbs.amap.com/tools/picker")));
                } catch (Throwable t) {
                    Toast.makeText(MainActivity.this, "没有可用浏览器，手动打开 lbs.amap.com/tools/picker",
                            Toast.LENGTH_LONG).show();
                }
            }
        });
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(MATCH, WRAP);
        plp.topMargin = dp(10);
        v.addView(picker, plp);

        // 按钮事件
        paste.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                doPaste();
            }
        });
        wgs.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                doConvert(true);
            }
        });
        bd.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                doConvert(false);
            }
        });

        card.addView(v, new LinearLayout.LayoutParams(MATCH, WRAP));
        return card;
    }

    private View buildScopeCard() {
        GlassCard card = new GlassCard(this);
        LinearLayout v = new LinearLayout(this);
        v.setOrientation(LinearLayout.VERTICAL);
        v.addView(sectionTitle("生效应用"));

        swWeWork = new IosSwitch(this);
        v.addView(switchRow("企业微信", "com.tencent.wework", swWeWork), new LinearLayout.LayoutParams(MATCH, WRAP));
        v.addView(divider());
        swDingTalk = new IosSwitch(this);
        v.addView(switchRow("钉钉", "com.alibaba.android.rimet", swDingTalk), new LinearLayout.LayoutParams(MATCH, WRAP));
        v.addView(divider());
        swOthers = new IosSwitch(this);
        v.addView(switchRow("微信等其他应用", "需在 LSPosed 作用域里手动勾选，未验证", swOthers), new LinearLayout.LayoutParams(MATCH, WRAP));
        v.addView(divider());
        swHide = new IosSwitch(this);
        v.addView(switchRow("隐藏 Root / Xposed 检测", "过滤 su、Magisk、LSPosed 痕迹与 mock 标志", swHide),
                new LinearLayout.LayoutParams(MATCH, WRAP));

        card.addView(v, new LinearLayout.LayoutParams(MATCH, WRAP));
        return card;
    }

    private View buildWifiCard() {
        GlassCard card = new GlassCard(this);
        LinearLayout v = new LinearLayout(this);
        v.setOrientation(LinearLayout.VERTICAL);

        swWifi = new IosSwitch(this);
        v.addView(switchRow("伪造办公 WiFi", "公司要求连办公 WiFi 打卡时打开", swWifi),
                new LinearLayout.LayoutParams(MATCH, WRAP));

        LinearLayout fields = new LinearLayout(this);
        fields.setOrientation(LinearLayout.VERTICAL);
        etSsid = editInput("Office-WiFi", InputType.TYPE_CLASS_TEXT);
        etBssid = editInput("00:11:22:33:44:55", InputType.TYPE_CLASS_TEXT);
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(MATCH, WRAP);
        flp.topMargin = dp(12);
        fields.addView(field("SSID", etSsid), flp);
        LinearLayout.LayoutParams flp2 = new LinearLayout.LayoutParams(MATCH, WRAP);
        flp2.topMargin = dp(10);
        fields.addView(field("BSSID", etBssid), flp2);

        LinearLayout.LayoutParams vflp = new LinearLayout.LayoutParams(MATCH, WRAP);
        vflp.topMargin = dp(2);
        v.addView(fields, vflp);
        wifiFields = fields;

        swWifi.setOnCheckedChangeListener(new IosSwitch.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(IosSwitch view, boolean checked) {
                wifiFields.setVisibility(checked ? View.VISIBLE : View.GONE);
            }
        });

        card.addView(v, new LinearLayout.LayoutParams(MATCH, WRAP));
        return card;
    }

    // ---------------------------------------------------------------- 小工具

    private GlassButton smallBtn(String text, String tag) {
        GlassButton b = new GlassButton(this);
        b.setText(text);
        b.setTextSizeSp(11.5f);
        b.setButtonHeightDp(44);
        b.setRadiusDp(16);
        return b;
    }

    private View sectionTitle(String s) {
        TextView tv = new TextView(this);
        tv.setText(s);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        tv.setTextColor(SUB);
        tv.setLetterSpacing(0.08f);
        tv.setPadding(dp(2), 0, 0, 0);
        return tv;
    }

    private TextView label(String s, float sp, int color, boolean bold) {
        TextView tv = new TextView(this);
        tv.setText(s);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        tv.setTextColor(color);
        if (bold) tv.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        return tv;
    }

    private TextView pill(String s) {
        TextView tv = new TextView(this);
        tv.setText(s);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        tv.setTextColor(0xFF334155);
        tv.setGravity(Gravity.CENTER);
        tv.setIncludeFontPadding(false);
        tv.setPadding(dp(11), dp(5), dp(11), dp(5));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(100));
        bg.setColor(0x66FFFFFF);
        bg.setStroke(Math.max(1, dp(1)), 0xCCFFFFFF);
        tv.setBackground(bg);
        return tv;
    }

    private GlassEditText editInput(String hint, int inputType) {
        GlassEditText et = new GlassEditText(this);
        et.setHint(hint);
        et.setInputType(inputType);
        return et;
    }

    private View field(String label, View input) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        tv.setTextColor(SUB);
        tv.setLetterSpacing(0.06f);
        tv.setPadding(dp(4), 0, 0, dp(6));
        l.addView(tv);
        l.addView(input, new LinearLayout.LayoutParams(MATCH, WRAP));
        return l;
    }

    private View switchRow(String title, String subtitle, IosSwitch sw) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(10), 0, dp(10));

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(label(title, 16f, INK, false));
        texts.addView(label(subtitle, 11.5f, SUB, false));

        row.addView(texts, new LinearLayout.LayoutParams(0, WRAP, 1f));
        row.addView(sw);
        return row;
    }

    private View divider() {
        View d = new View(this);
        d.setBackgroundColor(0x140F172A);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH, Math.max(1, dp(1)));
        lp.topMargin = dp(2);
        lp.bottomMargin = dp(2);
        d.setLayoutParams(lp);
        return d;
    }

    private LinearLayout.LayoutParams lp(int topDp, int bottomDp) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(MATCH, WRAP);
        p.topMargin = dp(topDp);
        p.bottomMargin = dp(bottomDp);
        return p;
    }

    private LinearLayout.LayoutParams wlp(float weight, int leftDp) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, WRAP, weight);
        p.leftMargin = dp(leftDp);
        return p;
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    // ---------------------------------------------------------------- 数据逻辑

    /** 把配置填进界面 */
    private void fillUi(Config c) {
        swEnabled.setChecked(c.enabled);
        etLat.setText(String.valueOf(c.lat));
        etLng.setText(String.valueOf(c.lng));
        etAcc.setText(String.valueOf(c.accuracy));
        etAlt.setText(String.valueOf(c.altitude));
        swWeWork.setChecked(c.hookWeWork);
        swDingTalk.setChecked(c.hookDingTalk);
        swOthers.setChecked(c.hookOthers);
        swHide.setChecked(c.hideDetect);
        swWifi.setChecked(c.fakeWifi);
        wifiFields.setVisibility(c.fakeWifi ? View.VISIBLE : View.GONE);
        etSsid.setText(c.wifiSsid);
        etBssid.setText(c.wifiBssid);
        updateStatus(c);
    }

    private void updateStatus(Config c) {
        tvStatus.setText((c.enabled ? "● 已启用" : "○ 未启用")
                + "  ·  " + c.lat + ", " + c.lng + "  ·  精度 " + c.accuracy + "m");
    }

    /** 保存按钮：校验后写入 SharedPreferences */
    private void doSave() {
        double lat, lng;
        float acc;
        double alt;
        try {
            lat = Double.parseDouble(etLat.getText().toString().trim());
            lng = Double.parseDouble(etLng.getText().toString().trim());
            acc = Float.parseFloat(etAcc.getText().toString().trim());
            String altStr = etAlt.getText().toString().trim();
            alt = altStr.length() == 0 ? 0 : Double.parseDouble(altStr);
        } catch (Throwable t) {
            toast("数字格式不对");
            return;
        }
        if (lat < -90 || lat > 90 || lng < -180 || lng > 180) {
            toast("纬度要在 ±90 内，经度要在 ±180 内");
            return;
        }
        if (acc <= 0 || acc > 2000) {
            toast("精度填 1~2000 之间的米数");
            return;
        }
        Config c = new Config();
        c.enabled = swEnabled.isChecked();
        c.lat = lat;
        c.lng = lng;
        c.accuracy = acc;
        c.altitude = alt;
        c.hookWeWork = swWeWork.isChecked();
        c.hookDingTalk = swDingTalk.isChecked();
        c.hookOthers = swOthers.isChecked();
        c.hideDetect = swHide.isChecked();
        c.fakeWifi = swWifi.isChecked();
        c.wifiSsid = etSsid.getText().toString().trim();
        c.wifiBssid = etBssid.getText().toString().trim();
        c.saveLocal(this);
        sendConfigBroadcast(c);
        updateStatus(c);
        toast("已保存；目标应用在跑会立即生效，没在跑下次启动也会自动取最新配置");
    }

    /** 从剪贴板粘贴「纬度,经度」 */
    private void doPaste() {
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm == null || !cm.hasPrimaryClip()) {
                toast("剪贴板是空的");
                return;
            }
            ClipData clip = cm.getPrimaryClip();
            if (clip == null || clip.getItemCount() == 0) return;
            CharSequence text = clip.getItemAt(0).coerceToText(this);
            double[] p = parsePair(text == null ? null : text.toString());
            if (p == null) {
                toast("剪贴板里没有找到「纬度,经度」");
                return;
            }
            etLat.setText(String.valueOf(p[0]));
            etLng.setText(String.valueOf(p[1]));
            toast("已粘贴，点保存生效");
        } catch (Throwable t) {
            toast("读取剪贴板失败: " + t);
        }
    }

    /** 转换按钮：wgs=true 是把 WGS84 转 GCJ02；false 是 BD09 转 GCJ02 */
    private void doConvert(boolean wgs) {
        try {
            double lat = Double.parseDouble(etLat.getText().toString().trim());
            double lng = Double.parseDouble(etLng.getText().toString().trim());
            double[] out = wgs ? CoordUtil.wgs84ToGcj02(lat, lng) : CoordUtil.bd09ToGcj02(lat, lng);
            etLat.setText(String.format("%.7f", out[0]));
            etLng.setText(String.format("%.7f", out[1]));
            toast("已转换，点保存生效");
        } catch (Throwable t) {
            toast("请先填好纬度和经度");
        }
    }

    /** 把配置广播给目标 App 进程（已注入的进程收到后立即生效，不依赖重启） */
    private void sendConfigBroadcast(Config c) {
        String[] pkgs = {HookEntry.PKG_WEWORK, HookEntry.PKG_DINGTALK, HookEntry.PKG_WECHAT};
        for (String pkg : pkgs) {
            try {
                Intent i = new Intent(HookEntry.ACTION_CONFIG);
                i.setPackage(pkg);
                i.putExtras(c.toBundle());
                sendBroadcast(i);
            } catch (Throwable ignored) {
            }
        }
    }


    // ---------------------------------------------------------------- 写入当前位置

    private static final int REQ_LOC = 1001;

    /** 「写入当前位置」按钮：没权限先申请，有权限就取一次 GPS 写进输入框并保存 */
    private void onWriteCurrentClick() {
        if (Build.VERSION.SDK_INT >= 23
                && checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION}, REQ_LOC);
            return;
        }
        writeCurrentLocation();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_LOC) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                writeCurrentLocation();
            } else {
                toast("没有定位权限，请在系统设置里给「虚拟定位」开定位权限");
            }
        }
    }

    /** 取当前真实位置（WGS84）→ 转 GCJ-02 → 填进输入框 → 保存并广播 */
    private void writeCurrentLocation() {
        try {
            final LocationManager lm = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
            if (lm == null) {
                toast("没有 LocationManager");
                return;
            }
            Location best = null;
            for (String p : new String[]{"gps", "network", "fused"}) {
                try {
                    Location l = lm.getLastKnownLocation(p);
                    if (l != null && (best == null || l.getTime() > best.getTime())) best = l;
                } catch (Throwable ignored) {
                }
            }
            if (best != null && System.currentTimeMillis() - best.getTime() < 120000L) {
                applyCurrentLocation(best);
                return;
            }
            String provider = null;
            if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) provider = LocationManager.GPS_PROVIDER;
            else if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) provider = LocationManager.NETWORK_PROVIDER;
            if (provider == null) {
                toast("系统定位没开，请先打开 GPS");
                return;
            }
            toast("正在获取当前位置…");
            final LocationListener listener = new LocationListener() {
                @Override public void onLocationChanged(Location loc) { applyCurrentLocation(loc); }
                @Override public void onStatusChanged(String provider, int status, Bundle extras) { }
                @Override public void onProviderEnabled(String provider) { }
                @Override public void onProviderDisabled(String provider) { }
            };
            lm.requestSingleUpdate(provider, listener, Looper.getMainLooper());
            new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
                @Override public void run() {
                    try { lm.removeUpdates(listener); } catch (Throwable ignored) { }
                }
            }, 12000);
        } catch (Throwable t) {
            toast("获取位置失败: " + t);
        }
    }

    /** 把拿到的 Location 转成 GCJ-02 写进输入框并保存 */
    private void applyCurrentLocation(Location loc) {
        if (loc == null) return;
        double[] g = CoordUtil.wgs84ToGcj02(loc.getLatitude(), loc.getLongitude());
        etLat.setText(String.format("%.7f", g[0]));
        etLng.setText(String.format("%.7f", g[1]));
        if (loc.hasAccuracy()) etAcc.setText(String.valueOf(Math.round(loc.getAccuracy() * 10) / 10f));
        if (loc.hasAltitude()) etAlt.setText(String.valueOf(Math.round(loc.getAltitude() * 10) / 10.0));
        doSave();
        toast("已写入当前位置: " + String.format("%.6f", g[0]) + ", " + String.format("%.6f", g[1]));
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    /** 从任意文本里解析出两个数字（纬度, 经度）；「经度,纬度」顺序会自动纠正 */
    static double[] parsePair(String s) {
        if (s == null) return null;
        s = s.replace('，', ',').replace('：', ':');
        String[] parts = s.split("[,\\s]+");
        List<Double> nums = new ArrayList<Double>();
        for (String p : parts) {
            String t = p.trim();
            if (t.length() == 0) continue;
            try {
                nums.add(Double.valueOf(t));
            } catch (Throwable ignored) {
            }
            if (nums.size() >= 2) break;
        }
        if (nums.size() < 2) return null;
        double a = nums.get(0);
        double b = nums.get(1);
        if (Math.abs(a) > 90 && Math.abs(b) <= 90) {
            double tmp = a;
            a = b;
            b = tmp;
        }
        if (Math.abs(a) > 90 || Math.abs(b) > 180) return null;
        return new double[]{a, b};
    }
}
