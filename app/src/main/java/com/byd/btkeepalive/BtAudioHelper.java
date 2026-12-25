package com.byd.btkeepalive;

import android.app.ActivityManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.media.AudioManager;
import android.os.SystemClock;
import android.util.Log;
import android.view.KeyEvent;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 专门针对比亚迪宋 2016（Android 4.2.2）车机蓝牙音频通道与 AVRCP 播放恢复的工具类。
 *
 * 原理说明：
 * 比亚迪早期安卓 4.2.2 车机的蓝牙音乐 App 在离开页面（onPause/onStop）时，通常会做以下几件事之一：
 * 1. 向底层蓝牙模块或 MCU 发送 AVRCP PAUSE 指令；
 * 2. 释放 AudioFocus 或将 AudioManager 参数中的蓝牙音频通道静音/关闭；
 * 3. 直接在离开界面时切走音频源。
 *
 * 本工具类在检测到离开蓝牙音乐页面后，延迟一小段时间（默认 600ms，刚好在原厂 onPause 执行完毕之后），
 * 尝试：
 * - 通过 AudioManager 重新申请音乐焦点（并保证 MUSIC 音量不被静音）；
 * - 通过 MediaButton 广播向系统/蓝牙音乐 App 发送 PLAY 指令；
 * - 尝试常见比亚迪/联发科/全志/掌讯/车联方案的蓝牙音频恢复广播。
 */
public final class BtAudioHelper {

    private static final String TAG = "BydBtAudioHelper";

    // 常见国产车机（含比亚迪老款 4.2.2 车机）蓝牙音乐包名关键词
    private static final String[] BT_PACKAGE_KEYWORDS = new String[]{
            "btmusic",
            "bluetoothmusic",
            "btaudio",
            "bluetooth",
            "byd.bt",
            "byd.bluetooth",
            "byd.music",
            "carpad.bt",
            "car.bt",
            "carbt",
            "gocsdk",
            "nwd.bt",
            "tw.bt",
            "mtk.bt",
            "autochips"
    };

    private BtAudioHelper() {
    }

    /**
     * 获取当前处于前台的包名（Android 4.2.2 上 getRunningTasks 完全可用且无需特殊权限弹窗）
     */
    @SuppressWarnings("deprecation")
    public static String getForegroundPackage(Context context) {
        try {
            ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
            if (am == null) {
                return "";
            }
            List<ActivityManager.RunningTaskInfo> tasks = am.getRunningTasks(1);
            if (tasks != null && !tasks.isEmpty() && tasks.get(0).topActivity != null) {
                return tasks.get(0).topActivity.getPackageName();
            }
        } catch (Throwable t) {
            Log.w(TAG, "getForegroundPackage failed", t);
        }
        return "";
    }

    /**
     * 判断给定包名是否是车机的蓝牙/蓝牙音乐页面
     */
    public static boolean isBluetoothMusicPackage(Context context, String packageName) {
        if (packageName == null || packageName.length() == 0) {
            return false;
        }
        // 排除自身
        if (packageName.equals(context.getPackageName())) {
            return false;
        }
        // 如果用户已手动指定了车机蓝牙音乐包名，优先精确匹配
        String configured = Prefs.getBtAppPackage(context);
        if (configured.length() > 0) {
            return packageName.equalsIgnoreCase(configured);
        }
        String lower = packageName.toLowerCase(Locale.US);
        for (String keyword : BT_PACKAGE_KEYWORDS) {
            if (lower.contains(keyword)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 扫描车机内所有疑似蓝牙音乐应用的包名，供用户在界面中一键选择
     */
    public static List<String> scanBluetoothPackages(Context context) {
        List<String> result = new ArrayList<String>();
        try {
            PackageManager pm = context.getPackageManager();
            List<PackageInfo> packages = pm.getInstalledPackages(0);
            for (PackageInfo pi : packages) {
                String pkg = pi.packageName;
                if (pkg == null || pkg.equals(context.getPackageName())) {
                    continue;
                }
                String lower = pkg.toLowerCase(Locale.US);
                for (String keyword : BT_PACKAGE_KEYWORDS) {
                    if (lower.contains(keyword)) {
                        result.add(pkg);
                        break;
                    }
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "scanBluetoothPackages failed", t);
        }
        return result;
    }

    /**
     * 发送系统级 MEDIA_PLAY 媒体按键事件，恢复手机端蓝牙音乐播放
     */
    public static void sendBluetoothPlayCommand(Context context) {
        sendBluetoothPlayCommand(context, false);
    }

    public static void sendBluetoothPlayCommand(Context context, boolean allowPlayPauseFallback) {
        AudioManager am = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        long now = SystemClock.uptimeMillis();

        int keyCode = KeyEvent.KEYCODE_MEDIA_PLAY;
        KeyEvent down = new KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0);
        KeyEvent up = new KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0);

        // 1. 尝试调用隐藏/标准 AudioManager.dispatchMediaKeyEvent（API 19+ 公开，部分 4.2.2 车机 ROM 已内置）
        if (am != null) {
            try {
                Method dispatch = AudioManager.class.getMethod("dispatchMediaKeyEvent", KeyEvent.class);
                dispatch.invoke(am, down);
                dispatch.invoke(am, up);
            } catch (Throwable ignored) {
                // Android 4.2.2 原生没有该方法时走广播降级
            }
        }

        // 2. 精准查找车机蓝牙音乐 App 注册的 MEDIA_BUTTON 接收器并直发 PLAY（避免被其他播放器截胡）
        String btPkg = Prefs.getBtAppPackage(context);
        boolean sentToExplicitReceiver = sendToBluetoothMediaReceivers(context, btPkg, down, up);

        // 3. 通过标准 MEDIA_BUTTON 广播补发 PLAY（定向到蓝牙包名 + 全局有序广播）
        if (btPkg.length() > 0) {
            sendMediaButtonBroadcast(context, btPkg, down, up);
        }
        if (!sentToExplicitReceiver) {
            sendMediaButtonBroadcast(context, null, down, up);
        }

        // 4. 部分 Android 4.2.2 老车机蓝牙音乐只认 KEYCODE_MEDIA_PLAY_PAUSE（仅在第2次确认仍未播放时补发，防止把正在播的按停）
        if (allowPlayPauseFallback && (am == null || !am.isMusicActive())) {
            KeyEvent ppDown = new KeyEvent(now + 20, now + 20, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, 0);
            KeyEvent ppUp = new KeyEvent(now + 20, now + 20, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, 0);
            if (!sendToBluetoothMediaReceivers(context, btPkg, ppDown, ppUp)) {
                sendMediaButtonBroadcast(context, btPkg.length() > 0 ? btPkg : null, ppDown, ppUp);
            }
        }

        // 5. 发送自定义/常见老车机蓝牙播放广播（覆盖部分不走 MEDIA_BUTTON 的外挂蓝牙方案）
        sendCarUnitPlayBroadcasts(context, btPkg);

        // 6. 兼容部分老款车机蓝牙模块只响应 A2DP/MCU 音频通道参数的情况
        if (am != null) {
            try {
                // 确保蓝牙 A2DP 通道未被关闭且媒体声道未静音
                if (!am.isBluetoothA2dpOn()) {
                    am.setBluetoothA2dpOn(true);
                }
                am.setStreamMute(AudioManager.STREAM_MUSIC, false);
            } catch (Throwable t) {
                Log.w(TAG, "AudioManager restore failed", t);
            }
        }
    }

    /**
     * 发送用户自定义广播 Action 以及部分国产老车机常用的蓝牙音乐播放广播
     */
    private static void sendCarUnitPlayBroadcasts(Context context, String btPkg) {
        String customAction = Prefs.getCustomPlayAction(context);
        if (customAction.length() > 0) {
            try {
                Intent i = new Intent(customAction);
                if (btPkg != null && btPkg.length() > 0) {
                    i.setPackage(btPkg);
                }
                context.sendBroadcast(i);
            } catch (Throwable ignored) {
            }
        }
        String[] commonActions = new String[]{
                "com.android.music.musicservicecommand.play",
                "com.byd.btmusic.action.PLAY",
                "com.byd.bluetooth.action.PLAY"
        };
        for (String act : commonActions) {
            try {
                Intent i = new Intent(act);
                context.sendBroadcast(i);
            } catch (Throwable ignored) {
            }
        }
    }

    /**
     * 启动一次车机原厂蓝牙音乐 App（用于通电后激活外挂蓝牙模块）
     */
    public static boolean launchCarBtApp(Context context) {
        try {
            String pkg = Prefs.getBtAppPackage(context);
            if (pkg.length() == 0) {
                List<String> list = scanBluetoothPackages(context);
                if (!list.isEmpty()) {
                    pkg = list.get(0);
                }
            }
            if (pkg.length() == 0) {
                return false;
            }
            PackageManager pm = context.getPackageManager();
            Intent launch = pm.getLaunchIntentForPackage(pkg);
            if (launch == null) {
                return false;
            }
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(launch);
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "launchCarBtApp failed", t);
            return false;
        }
    }

    /**
     * 返回车机桌面
     */
    public static void returnToHome(Context context) {
        try {
            Intent home = new Intent(Intent.ACTION_MAIN);
            home.addCategory(Intent.CATEGORY_HOME);
            home.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(home);
        } catch (Throwable ignored) {
        }
    }

    /**
     * 查询系统中所有声明了 MEDIA_BUTTON 的广播接收器，精准向蓝牙音乐应用投递 PLAY 指令
     */
    private static boolean sendToBluetoothMediaReceivers(Context context, String btPkg, KeyEvent down, KeyEvent up) {
        boolean sent = false;
        try {
            PackageManager pm = context.getPackageManager();
            Intent query = new Intent(Intent.ACTION_MEDIA_BUTTON);
            List<ResolveInfo> receivers = pm.queryBroadcastReceivers(query, 0);
            if (receivers == null) {
                return false;
            }
            for (ResolveInfo ri : receivers) {
                if (ri.activityInfo == null) {
                    continue;
                }
                String pkg = ri.activityInfo.packageName;
                if (pkg == null || pkg.equals(context.getPackageName())) {
                    continue;
                }
                boolean match = (btPkg.length() > 0 && btPkg.equalsIgnoreCase(pkg))
                        || isBluetoothMusicPackage(context, pkg);
                if (match) {
                    ComponentName cn = new ComponentName(pkg, ri.activityInfo.name);
                    Intent downIntent = new Intent(Intent.ACTION_MEDIA_BUTTON);
                    downIntent.setComponent(cn);
                    downIntent.putExtra(Intent.EXTRA_KEY_EVENT, down);
                    context.sendBroadcast(downIntent);

                    Intent upIntent = new Intent(Intent.ACTION_MEDIA_BUTTON);
                    upIntent.setComponent(cn);
                    upIntent.putExtra(Intent.EXTRA_KEY_EVENT, up);
                    context.sendBroadcast(upIntent);
                    sent = true;
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "sendToBluetoothMediaReceivers failed", t);
        }
        return sent;
    }

    private static void sendMediaButtonBroadcast(Context context, String targetPackage, KeyEvent down, KeyEvent up) {
        try {
            Intent downIntent = new Intent(Intent.ACTION_MEDIA_BUTTON);
            downIntent.putExtra(Intent.EXTRA_KEY_EVENT, down);
            if (targetPackage != null) {
                downIntent.setPackage(targetPackage);
            }
            context.sendOrderedBroadcast(downIntent, null);

            Intent upIntent = new Intent(Intent.ACTION_MEDIA_BUTTON);
            upIntent.putExtra(Intent.EXTRA_KEY_EVENT, up);
            if (targetPackage != null) {
                upIntent.setPackage(targetPackage);
            }
            context.sendOrderedBroadcast(upIntent, null);
        } catch (Throwable t) {
            Log.w(TAG, "sendMediaButtonBroadcast failed", t);
        }
    }

    /**
     * 检查当前是否有导航或通话正在占用声音，避免在接电话时强行恢复音乐
     */
    public static boolean isInPhoneCall(Context context) {
        try {
            AudioManager am = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
            if (am == null) {
                return false;
            }
            int mode = am.getMode();
            return mode == AudioManager.MODE_IN_CALL
                    || mode == AudioManager.MODE_IN_COMMUNICATION
                    || mode == AudioManager.MODE_RINGTONE;
        } catch (Throwable t) {
            return false;
        }
    }
}
