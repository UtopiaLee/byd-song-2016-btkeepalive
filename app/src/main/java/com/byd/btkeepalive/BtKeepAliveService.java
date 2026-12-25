package com.byd.btkeepalive;

import android.app.Notification;
import android.app.PendingIntent;
import android.app.Service;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothA2dp;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothProfile;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.AudioManager;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.util.Log;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * 核心前台常驻服务：
 * 1. 保持蓝牙开关常开（检测到蓝牙被关闭或正在关闭，立即重新打开）；
 * 2. 监听前台页面切换，当检测到从车机“蓝牙音乐”页面离开时，延迟发送恢复播放指令，
 *    解决比亚迪宋 2016（Android 4.2.2）一退出蓝牙界面音乐就停止的问题；
 * 3. 可选持续持有音频焦点，防止车机桌面或倒车影像/设置页切走音频通道；
 * 4. 持有 PARTIAL_WAKE_LOCK 防止车机在锁屏/息屏时掐断蓝牙后台。
 */
public class BtKeepAliveService extends Service {

    public static final String TAG = "BydBtKeepAliveSvc";
    public static final String ACTION_STATUS_CHANGED = "com.byd.btkeepalive.ACTION_STATUS_CHANGED";
    public static final String ACTION_FORCE_RESUME = "com.byd.btkeepalive.ACTION_FORCE_RESUME";
    public static final String ACTION_UPDATE_OVERLAY = "com.byd.btkeepalive.ACTION_UPDATE_OVERLAY";
    public static final String ACTION_KICKSTART_BT_APP = "com.byd.btkeepalive.ACTION_KICKSTART_BT_APP";

    private static final int NOTIFICATION_ID = 1001;
    private static final long POLL_INTERVAL_MS = 500L;
    private static final long BT_REENABLE_MIN_COOLDOWN_MS = 3000L;
    private static final long BT_REENABLE_MAX_COOLDOWN_MS = 30000L;

    private Handler handler;
    private BluetoothAdapter btAdapter;
    private AudioManager audioManager;
    private PowerManager.WakeLock wakeLock;
    private ComponentName mediaButtonComponent;
    private FloatingControlOverlay floatingOverlay;

    private String lastForegroundPkg = "";
    private boolean wasInBtMusicPage = false;
    private long lastLeaveBtPageMs = 0L;
    private long lastBtEnableAttemptMs = 0L;
    private long lastCarServiceKeepAliveMs = 0L;
    private int consecutiveBtEnableFailures = 0;
    private boolean isRunning = false;

    private final AudioManager.OnAudioFocusChangeListener audioFocusListener =
            new AudioManager.OnAudioFocusChangeListener() {
                @Override
                public void onAudioFocusChange(int focusChange) {
                    if (!Prefs.isKeepMusicPlaying(BtKeepAliveService.this)) {
                        return;
                    }
                    if (BtAudioHelper.isInPhoneCall(BtKeepAliveService.this)) {
                        return;
                    }
                    // 当仅仅是短暂丢失焦点（如导航语音播报结束）或被桌面抢走焦点时，尝试自动恢复
                    if (focusChange == AudioManager.AUDIOFOCUS_LOSS
                            || focusChange == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
                        appendLog("检测到音频焦点变化(" + focusChange + ")，准备保持蓝牙播放");
                        scheduleResumeMusic("音频焦点恢复");
                    }
                }
            };

    private final BroadcastReceiver btStateReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null || intent.getAction() == null) {
                return;
            }
            String action = intent.getAction();
            if (BluetoothAdapter.ACTION_STATE_CHANGED.equals(action)) {
                int state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR);
                if (state == BluetoothAdapter.STATE_OFF || state == BluetoothAdapter.STATE_TURNING_OFF) {
                    if (Prefs.isKeepBtOn(context)) {
                        appendLog("检测到蓝牙被关闭，正在自动重新打开...");
                        ensureBluetoothEnabled();
                    }
                } else if (state == BluetoothAdapter.STATE_ON) {
                    consecutiveBtEnableFailures = 0;
                    appendLog("蓝牙已开启并处于保活状态");
                    notifyUi();
                }
            } else if (BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED.equals(action)) {
                int state = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1);
                if (state == BluetoothProfile.STATE_CONNECTED && Prefs.isAutoPlayOnConnect(context)) {
                    if (!BtAudioHelper.isInPhoneCall(context)) {
                        appendLog("蓝牙音频(A2DP)已连上手机，自动准备出声并播放");
                        scheduleConnectAutoPlay("A2DP连接自动播放");
                    }
                }
            } else if (BluetoothDevice.ACTION_ACL_CONNECTED.equals(action)) {
                if (Prefs.isAutoPlayOnConnect(context) && !BtAudioHelper.isInPhoneCall(context)) {
                    appendLog("手机蓝牙已连接，等待音频通道就绪后自动播放");
                    scheduleConnectAutoPlay("蓝牙连接自动播放");
                }
            } else if (BluetoothA2dp.ACTION_PLAYING_STATE_CHANGED.equals(action)) {
                int state = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1);
                if (state == BluetoothA2dp.STATE_NOT_PLAYING) {
                    // 仅在刚离开蓝牙页面 5 秒内触发自动恢复，避免用户自己在手机上手动暂停时反复拉起
                    long sinceLeave = System.currentTimeMillis() - lastLeaveBtPageMs;
                    if (Prefs.isKeepMusicPlaying(context)
                            && sinceLeave >= 0 && sinceLeave <= 5000L
                            && !BtAudioHelper.isInPhoneCall(context)) {
                        appendLog("离开蓝牙页后检测到 A2DP 中断，自动恢复播放");
                        scheduleResumeMusic("A2DP状态恢复");
                    }
                }
            } else if (AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(action)) {
                appendLog("收到 AUDIO_BECOMING_NOISY 广播");
            }
        }
    };

    private final Runnable monitorTask = new Runnable() {
        @Override
        public void run() {
            if (!isRunning) {
                return;
            }
            try {
                // 1. 检查蓝牙开关
                if (Prefs.isKeepBtOn(BtKeepAliveService.this)) {
                    ensureBluetoothEnabled();
                }

                // 2. 检查前台页面是否刚离开车机蓝牙音乐页面
                if (Prefs.isKeepMusicPlaying(BtKeepAliveService.this)) {
                    checkForegroundPageTransition();
                }
            } catch (Throwable t) {
                Log.w(TAG, "monitorTask error", t);
            } finally {
                handler.postDelayed(this, POLL_INTERVAL_MS);
            }
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        handler = new Handler(Looper.getMainLooper());
        btAdapter = BluetoothAdapter.getDefaultAdapter();
        audioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        mediaButtonComponent = new ComponentName(getPackageName(), MediaButtonReceiver.class.getName());

        acquireWakeLock();
        registerReceivers();
        startForegroundCompat();
        floatingOverlay = new FloatingControlOverlay(this);
        syncOverlayState();

        isRunning = true;
        handler.post(monitorTask);
        appendLog("蓝牙常开守护服务已启动");
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = (intent != null) ? intent.getAction() : null;
        if (ACTION_FORCE_RESUME.equals(action)) {
            appendLog("手动触发恢复蓝牙音乐播放");
            doResumeMusicNow("手动恢复", true);
        } else if (ACTION_UPDATE_OVERLAY.equals(action)) {
            syncOverlayState();
        } else if (ACTION_KICKSTART_BT_APP.equals(action)) {
            kickstartCarBtApp();
        } else {
            syncOverlayState();
            if (Prefs.isKeepBtOn(this)) {
                ensureBluetoothEnabled();
            }
            if (Prefs.isHoldAudioFocus(this)) {
                requestMusicAudioFocus();
            }
        }
        notifyUi();
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        isRunning = false;
        if (handler != null) {
            handler.removeCallbacksAndMessages(null);
        }
        if (floatingOverlay != null) {
            floatingOverlay.hide();
        }
        try {
            unregisterReceiver(btStateReceiver);
        } catch (Throwable ignored) {
        }
        if (audioManager != null) {
            try {
                audioManager.abandonAudioFocus(audioFocusListener);
                audioManager.unregisterMediaButtonEventReceiver(mediaButtonComponent);
            } catch (Throwable ignored) {
            }
        }
        releaseWakeLock();
        appendLog("蓝牙常开守护服务已停止");
        notifyUi();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void registerReceivers() {
        IntentFilter filter = new IntentFilter();
        filter.addAction(BluetoothAdapter.ACTION_STATE_CHANGED);
        filter.addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED);
        filter.addAction(BluetoothA2dp.ACTION_PLAYING_STATE_CHANGED);
        filter.addAction(BluetoothDevice.ACTION_ACL_CONNECTED);
        filter.addAction(AudioManager.ACTION_AUDIO_BECOMING_NOISY);
        registerReceiver(btStateReceiver, filter);
        // 注意：不调用 registerMediaButtonEventReceiver，避免抢走车机蓝牙音乐 App 的媒体按键接收权
    }

    @SuppressWarnings("deprecation")
    private void startForegroundCompat() {
        Intent launchIntent = new Intent(this, MainActivity.class);
        launchIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pi = PendingIntent.getActivity(this, 0, launchIntent, PendingIntent.FLAG_UPDATE_CURRENT);

        Notification notification = new Notification.Builder(this)
                .setSmallIcon(R.drawable.ic_launcher)
                .setContentTitle("比亚迪蓝牙常开助手")
                .setContentText("正在守护蓝牙常开与后台音乐不中断")
                .setContentIntent(pi)
                .setOngoing(true)
                .getNotification();

        startForeground(NOTIFICATION_ID, notification);
    }

    private void ensureBluetoothEnabled() {
        long now = System.currentTimeMillis();

        // 1. 尝试标准 Android BluetoothAdapter
        if (btAdapter != null) {
            int state = btAdapter.getState();
            if (state == BluetoothAdapter.STATE_ON) {
                consecutiveBtEnableFailures = 0;
            } else if (state != BluetoothAdapter.STATE_TURNING_ON) {
                long cooldown = Math.min(BT_REENABLE_MAX_COOLDOWN_MS,
                        BT_REENABLE_MIN_COOLDOWN_MS * (1L << Math.min(consecutiveBtEnableFailures, 4)));
                if (now - lastBtEnableAttemptMs >= cooldown) {
                    lastBtEnableAttemptMs = now;
                    consecutiveBtEnableFailures++;
                    try {
                        boolean ok = btAdapter.enable();
                        if (consecutiveBtEnableFailures <= 2) {
                            appendLog("标准蓝牙开启：" + (ok ? "指令已发送" : "系统未响应(可能是外挂蓝牙模块)"));
                        }
                    } catch (Throwable t) {
                        appendLog("打开蓝牙异常：" + t.getMessage());
                    }
                }
            }
        }

        // 2. 针对比亚迪老款车机外挂蓝牙模块：定期拉起车机原厂导出的蓝牙后台 Service 保活
        if (now - lastCarServiceKeepAliveMs >= 15000L) {
            lastCarServiceKeepAliveMs = now;
            java.util.List<String> started = CarBtInspector.keepOriginalBtServicesAlive(this);
            if (!started.isEmpty()) {
                appendLog("已拉起原厂蓝牙服务(" + started.size() + "个)：" + started.get(0));
            }
        }
    }

    /**
     * 核心逻辑：检测用户是否刚刚从蓝牙音乐页面切换到导航/桌面等其他页面
     */
    private void checkForegroundPageTransition() {
        String currentPkg = BtAudioHelper.getForegroundPackage(this);
        if (currentPkg.length() == 0 || currentPkg.equals(lastForegroundPkg)) {
            return;
        }

        boolean nowInBtPage = BtAudioHelper.isBluetoothMusicPackage(this, currentPkg);

        // 自动记忆第一次识别到的车机蓝牙音乐包名
        if (nowInBtPage && Prefs.getBtAppPackage(this).length() == 0) {
            Prefs.setBtAppPackage(this, currentPkg);
            appendLog("自动识别蓝牙音乐包名：" + currentPkg);
        }

        // 触发条件：上一个页面是蓝牙音乐，当前页面不是蓝牙音乐（例如切去了高德地图、桌面、倒车或设置）
        if (wasInBtMusicPage && !nowInBtPage) {
            lastLeaveBtPageMs = System.currentTimeMillis();
            if (!BtAudioHelper.isInPhoneCall(this)) {
                appendLog("检测到离开蓝牙页面 -> " + currentPkg + "，延迟恢复播放");
                scheduleResumeMusic("离开蓝牙页自动恢复");
            }
        }

        wasInBtMusicPage = nowInBtPage;
        lastForegroundPkg = currentPkg;
    }

    private void scheduleConnectAutoPlay(final String reason) {
        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (isRunning && Prefs.isAutoPlayOnConnect(BtKeepAliveService.this)) {
                    doResumeMusicNow(reason);
                }
            }
        }, 1800L);
    }

    private void scheduleResumeMusic(final String reason) {
        final int delayMs = Prefs.getResumeDelayMs(this);
        // 延迟一次 + 补发一次，确保躲过原厂页面 onPause/onStop 的延迟暂停
        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (isRunning && Prefs.isKeepMusicPlaying(BtKeepAliveService.this)) {
                    doResumeMusicNow(reason + "(第1次)", false);
                }
            }
        }, delayMs);

        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (isRunning && Prefs.isKeepMusicPlaying(BtKeepAliveService.this)) {
                    if (audioManager != null && !audioManager.isMusicActive()) {
                        doResumeMusicNow(reason + "(第2次补发)", true);
                    }
                }
            }
        }, delayMs + 900L);
    }

    private void doResumeMusicNow(String reason) {
        doResumeMusicNow(reason, false);
    }

    private void doResumeMusicNow(String reason, boolean allowPlayPauseFallback) {
        if (BtAudioHelper.isInPhoneCall(this)) {
            return;
        }
        if (Prefs.isHoldAudioFocus(this)) {
            requestMusicAudioFocus();
        }
        BtAudioHelper.sendBluetoothPlayCommand(this, allowPlayPauseFallback);
        appendLog("已执行蓝牙音乐恢复 [" + reason + "]");
    }

    private void requestMusicAudioFocus() {
        if (audioManager == null) {
            return;
        }
        try {
            audioManager.requestAudioFocus(
                    audioFocusListener,
                    AudioManager.STREAM_MUSIC,
                    AudioManager.AUDIOFOCUS_GAIN
            );
        } catch (Throwable t) {
            Log.w(TAG, "requestAudioFocus failed", t);
        }
    }

    private void acquireWakeLock() {
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            if (pm != null) {
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "BydBtKeepAlive:WakeLock");
                wakeLock.setReferenceCounted(false);
                wakeLock.acquire();
            }
        } catch (Throwable t) {
            Log.w(TAG, "acquireWakeLock failed", t);
        }
    }

    private void releaseWakeLock() {
        try {
            if (wakeLock != null && wakeLock.isHeld()) {
                wakeLock.release();
            }
        } catch (Throwable ignored) {
        }
    }

    private void syncOverlayState() {
        if (floatingOverlay == null) {
            return;
        }
        if (Prefs.isShowFloatingBall(this)) {
            floatingOverlay.show();
        } else {
            floatingOverlay.hide();
        }
    }

    /**
     * 激活车机原厂蓝牙音乐 App（3 秒后自动回桌面并尝试恢复播放）
     */
    private void kickstartCarBtApp() {
        boolean launched = BtAudioHelper.launchCarBtApp(this);
        if (!launched) {
            appendLog("未找到可启动的原厂蓝牙App，请先在界面选择包名");
            return;
        }
        appendLog("已启动原厂蓝牙App激活模块，3秒后返回桌面");
        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (isRunning) {
                    BtAudioHelper.returnToHome(BtKeepAliveService.this);
                    scheduleResumeMusic("激活后自动续播");
                }
            }
        }, 3000L);
    }

    private void appendLog(String message) {
        String time = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date());
        String line = "[" + time + "] " + message;
        Log.i(TAG, line);
        Prefs.setLastLog(this, line);
        notifyUi();
    }

    private void notifyUi() {
        try {
            sendBroadcast(new Intent(ACTION_STATUS_CHANGED));
        } catch (Throwable ignored) {
        }
    }
}
