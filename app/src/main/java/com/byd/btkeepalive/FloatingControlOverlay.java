package com.byd.btkeepalive;

import android.content.Context;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.provider.Settings;
import android.util.Log;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.TextView;
import android.widget.Toast;

/**
 * 车机桌面/导航界面可拖动悬浮按钮：
 * - 单击：立即恢复蓝牙音乐播放（切导航停播时随手一点即播）
 * - 长按：打开“蓝牙常开助手”主控界面
 *
 * 兼容 Android 4.2.2 (TYPE_PHONE，无需运行时弹窗) 与 Android 8.0+ (TYPE_APPLICATION_OVERLAY)
 */
public final class FloatingControlOverlay {

    private static final String TAG = "BydFloatingOverlay";

    private final Context context;
    private final WindowManager windowManager;
    private TextView buttonView;
    private WindowManager.LayoutParams layoutParams;
    private boolean isShowing = false;

    public FloatingControlOverlay(Context context) {
        this.context = context.getApplicationContext();
        this.windowManager = (WindowManager) this.context.getSystemService(Context.WINDOW_SERVICE);
    }

    public void show() {
        if (isShowing || windowManager == null) {
            return;
        }
        // Android 6.0+ 需要检查悬浮窗权限；Android 4.2.2 (API 17) 直接放行
        if (Build.VERSION.SDK_INT >= 23) {
            try {
                if (!Settings.canDrawOverlays(context)) {
                    Log.w(TAG, "No overlay permission on API >= 23");
                    return;
                }
            } catch (Throwable ignored) {
            }
        }

        try {
            buttonView = new TextView(context);
            buttonView.setText("BT\n续播");
            buttonView.setTextColor(0xFFFFFFFF);
            buttonView.setTextSize(13f);
            buttonView.setGravity(Gravity.CENTER);

            GradientDrawable bg = new GradientDrawable();
            bg.setShape(GradientDrawable.OVAL);
            bg.setColor(0xCC1565C0);
            bg.setStroke(3, 0xFF90CAF9);
            buttonView.setBackgroundDrawable(bg);

            int sizePx = dp(58);
            int type = (Build.VERSION.SDK_INT >= 26)
                    ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                    : WindowManager.LayoutParams.TYPE_PHONE;

            layoutParams = new WindowManager.LayoutParams(
                    sizePx,
                    sizePx,
                    type,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT
            );
            layoutParams.gravity = Gravity.TOP | Gravity.LEFT;
            layoutParams.x = dp(18);
            layoutParams.y = dp(120);

            bindTouch(buttonView);
            windowManager.addView(buttonView, layoutParams);
            isShowing = true;
        } catch (Throwable t) {
            Log.w(TAG, "show floating overlay failed", t);
            buttonView = null;
            isShowing = false;
        }
    }

    public void hide() {
        if (!isShowing || windowManager == null || buttonView == null) {
            return;
        }
        try {
            windowManager.removeView(buttonView);
        } catch (Throwable ignored) {
        }
        buttonView = null;
        isShowing = false;
    }

    public boolean isShowing() {
        return isShowing;
    }

    private void bindTouch(final View view) {
        view.setOnTouchListener(new View.OnTouchListener() {
            private int startX;
            private int startY;
            private float touchStartX;
            private float touchStartY;
            private long downTime;
            private boolean moved;

            @Override
            public boolean onTouch(View v, MotionEvent event) {
                if (layoutParams == null) {
                    return false;
                }
                switch (event.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        startX = layoutParams.x;
                        startY = layoutParams.y;
                        touchStartX = event.getRawX();
                        touchStartY = event.getRawY();
                        downTime = System.currentTimeMillis();
                        moved = false;
                        return true;

                    case MotionEvent.ACTION_MOVE:
                        int dx = (int) (event.getRawX() - touchStartX);
                        int dy = (int) (event.getRawY() - touchStartY);
                        if (Math.abs(dx) > 8 || Math.abs(dy) > 8) {
                            moved = true;
                            layoutParams.x = Math.max(0, startX + dx);
                            layoutParams.y = Math.max(0, startY + dy);
                            try {
                                windowManager.updateViewLayout(view, layoutParams);
                            } catch (Throwable ignored) {
                            }
                        }
                        return true;

                    case MotionEvent.ACTION_UP:
                        if (!moved) {
                            long duration = System.currentTimeMillis() - downTime;
                            if (duration >= 600L) {
                                // 长按打开主界面
                                Intent main = new Intent(context, MainActivity.class);
                                main.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                                context.startActivity(main);
                            } else {
                                // 单击立即触发恢复蓝牙播放
                                Intent resume = new Intent(context, BtKeepAliveService.class);
                                resume.setAction(BtKeepAliveService.ACTION_FORCE_RESUME);
                                context.startService(resume);
                                Toast.makeText(context, "已触发蓝牙续播", Toast.LENGTH_SHORT).show();
                            }
                        }
                        return true;
                }
                return false;
            }
        });
    }

    private int dp(int value) {
        float density = context.getResources().getDisplayMetrics().density;
        return Math.round(value * density);
    }
}
