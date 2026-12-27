package com.ncbldl.vloc;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * 被注入进程（企业微信 / 钉钉）启动时会发 com.ncbldl.vloc.PULL 请求，
 * 这里把模块 App 里最新的配置广播回去。
 * 解决「企业微信没在运行的时候点保存 → 它只读到旧缓存」的问题。
 */
public class ConfigPushReceiver extends BroadcastReceiver {

    /** 请求动作：目标进程 → 模块 App */
    private static final String ACTION_PULL = "com.ncbldl.vloc.PULL";
    /** 配置动作：模块 App → 目标进程（与 HookEntry.ACTION_CONFIG 一致） */
    private static final String ACTION_CONFIG = "com.ncbldl.vloc.CONFIG";
    /** 目标进程包名（与 HookEntry 里的常量一致，这里用字面量避免加载 Xposed 入口类） */
    private static final String PKG_WEWORK = "com.tencent.wework";
    private static final String PKG_DINGTALK = "com.alibaba.android.rimet";

    /** 收到请求后，把当前配置原样广播给发起请求的目标 App */
    @Override
    public void onReceive(Context context, Intent intent) {
        try {
            if (context == null || intent == null) return;
            String caller = intent.getStringExtra("pkg");
            if (!PKG_WEWORK.equals(caller) && !PKG_DINGTALK.equals(caller)) return;
            Config c = Config.loadLocal(context);
            Intent out = new Intent(ACTION_CONFIG);
            out.setPackage(caller);
            out.putExtras(c.toBundle());
            context.sendBroadcast(out);
        } catch (Throwable ignored) {
        }
    }
}
