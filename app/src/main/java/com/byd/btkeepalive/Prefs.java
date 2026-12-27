package com.byd.btkeepalive;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * 持久化配置与日志工具（兼容 Android 4.2.2 / API 17）
 */
public final class Prefs {

    private static final String PREF_NAME = "byd_bt_keepalive_prefs";

    private static final String KEY_SERVICE_ENABLED = "service_enabled";
    private static final String KEY_KEEP_BT_ON = "keep_bt_on";
    private static final String KEY_KEEP_MUSIC_PLAYING = "keep_music_playing";
    private static final String KEY_AUTO_PLAY_ON_CONNECT = "auto_play_on_connect";
    private static final String KEY_AUTO_BOOT = "auto_boot";
    private static final String KEY_BOOT_KICKSTART_BT = "boot_kickstart_bt";
    private static final String KEY_SHOW_FLOATING_BALL = "show_floating_ball";
    private static final String KEY_BT_APP_PACKAGE = "bt_app_package";
    private static final String KEY_RESUME_DELAY_MS = "resume_delay_ms";
    private static final String KEY_HOLD_AUDIO_FOCUS = "hold_audio_focus";
    private static final String KEY_CUSTOM_PLAY_ACTION = "custom_play_action";
    private static final String KEY_LAST_LOG = "last_log";
    private static final String KEY_LOG_HISTORY = "log_history";

    private static final int MAX_LOG_LINES = 25;

    private Prefs() {
    }

    private static SharedPreferences sp(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
    }

    public static boolean isServiceEnabled(Context context) {
        return sp(context).getBoolean(KEY_SERVICE_ENABLED, true);
    }

    public static void setServiceEnabled(Context context, boolean enabled) {
        sp(context).edit().putBoolean(KEY_SERVICE_ENABLED, enabled).commit();
    }

    public static boolean isKeepBtOn(Context context) {
        return sp(context).getBoolean(KEY_KEEP_BT_ON, true);
    }

    public static void setKeepBtOn(Context context, boolean enabled) {
        sp(context).edit().putBoolean(KEY_KEEP_BT_ON, enabled).commit();
    }

    public static boolean isKeepMusicPlaying(Context context) {
        return sp(context).getBoolean(KEY_KEEP_MUSIC_PLAYING, true);
    }

    public static void setKeepMusicPlaying(Context context, boolean enabled) {
        sp(context).edit().putBoolean(KEY_KEEP_MUSIC_PLAYING, enabled).commit();
    }

    public static boolean isAutoPlayOnConnect(Context context) {
        return sp(context).getBoolean(KEY_AUTO_PLAY_ON_CONNECT, true);
    }

    public static void setAutoPlayOnConnect(Context context, boolean enabled) {
        sp(context).edit().putBoolean(KEY_AUTO_PLAY_ON_CONNECT, enabled).commit();
    }

    public static boolean isAutoBoot(Context context) {
        return sp(context).getBoolean(KEY_AUTO_BOOT, true);
    }

    public static void setAutoBoot(Context context, boolean enabled) {
        sp(context).edit().putBoolean(KEY_AUTO_BOOT, enabled).commit();
    }

    /**
     * 开机自动启动一次车机原厂蓝牙应用再返回桌面（激活外挂蓝牙芯片）
     */
    public static boolean isBootKickstartBt(Context context) {
        return sp(context).getBoolean(KEY_BOOT_KICKSTART_BT, false);
    }

    public static void setBootKickstartBt(Context context, boolean enabled) {
        sp(context).edit().putBoolean(KEY_BOOT_KICKSTART_BT, enabled).commit();
    }

    /**
     * 桌面/导航界面显示悬浮迷你续播按钮（默认关闭，用户可在界面开关中手动开启/关闭）
     */
    public static boolean isShowFloatingBall(Context context) {
        return sp(context).getBoolean(KEY_SHOW_FLOATING_BALL, false);
    }

    public static void setShowFloatingBall(Context context, boolean enabled) {
        sp(context).edit().putBoolean(KEY_SHOW_FLOATING_BALL, enabled).commit();
    }

    public static boolean isHoldAudioFocus(Context context) {
        // 情况 A（手机端被暂停）下默认关闭：避免本应用抢占音频焦点反而触发车机蓝牙主动暂停手机
        return sp(context).getBoolean(KEY_HOLD_AUDIO_FOCUS, false);
    }

    public static void setHoldAudioFocus(Context context, boolean enabled) {
        sp(context).edit().putBoolean(KEY_HOLD_AUDIO_FOCUS, enabled).commit();
    }

    /**
     * 车机自带蓝牙音乐应用的包名（自动识别或手动指定）
     */
    public static String getBtAppPackage(Context context) {
        return sp(context).getString(KEY_BT_APP_PACKAGE, "");
    }

    public static void setBtAppPackage(Context context, String pkg) {
        sp(context).edit().putString(KEY_BT_APP_PACKAGE, pkg == null ? "" : pkg.trim()).commit();
    }

    /**
     * 可选：自定义车机私有恢复播放广播 Action
     */
    public static String getCustomPlayAction(Context context) {
        return sp(context).getString(KEY_CUSTOM_PLAY_ACTION, "");
    }

    public static void setCustomPlayAction(Context context, String action) {
        sp(context).edit().putString(KEY_CUSTOM_PLAY_ACTION, action == null ? "" : action.trim()).commit();
    }

    /**
     * 离开蓝牙页面后延迟多久发送恢复播放指令（情况 A 默认 900ms，躲过原厂页面 onPause/onStop 的暂停指令）
     */
    public static int getResumeDelayMs(Context context) {
        return sp(context).getInt(KEY_RESUME_DELAY_MS, 900);
    }

    public static void setResumeDelayMs(Context context, int delayMs) {
        sp(context).edit().putInt(KEY_RESUME_DELAY_MS, Math.max(200, Math.min(3000, delayMs))).commit();
    }

    public static String getLastLog(Context context) {
        return sp(context).getString(KEY_LAST_LOG, "尚未运行");
    }

    public static void setLastLog(Context context, String log) {
        String safe = (log == null) ? "" : log;
        SharedPreferences prefs = sp(context);
        String history = prefs.getString(KEY_LOG_HISTORY, "");
        String updated = history.length() == 0 ? safe : (safe + "\n" + history);
        String[] lines = updated.split("\n");
        if (lines.length > MAX_LOG_LINES) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < MAX_LOG_LINES; i++) {
                if (i > 0) sb.append('\n');
                sb.append(lines[i]);
            }
            updated = sb.toString();
        }
        prefs.edit()
                .putString(KEY_LAST_LOG, safe)
                .putString(KEY_LOG_HISTORY, updated)
                .commit();
    }

    public static String getLogHistory(Context context) {
        String history = sp(context).getString(KEY_LOG_HISTORY, "");
        return history.length() == 0 ? getLastLog(context) : history;
    }

    public static void clearLogHistory(Context context) {
        sp(context).edit()
                .putString(KEY_LAST_LOG, "日志已清空")
                .putString(KEY_LOG_HISTORY, "")
                .commit();
    }
}
