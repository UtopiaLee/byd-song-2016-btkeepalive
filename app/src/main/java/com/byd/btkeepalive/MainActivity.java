package com.byd.btkeepalive;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

/**
 * 适配车机横屏大字体的主控界面（Android 4.2.2 原生控件，零依赖、不闪退）
 */
public class MainActivity extends Activity {

    private TextView tvStatus;
    private TextView tvBtState;
    private TextView tvCurrentPkg;
    private TextView tvDelayValue;
    private TextView tvLastLog;

    private CheckBox cbKeepBtOn;
    private CheckBox cbKeepMusic;
    private CheckBox cbAutoPlayConnect;
    private CheckBox cbFloatingBall;
    private CheckBox cbBootKickstart;
    private CheckBox cbHoldFocus;
    private CheckBox cbAutoBoot;
    private SeekBar sbDelay;

    private Button btnToggleService;
    private Button btnScanBtPkg;
    private Button btnManualResume;
    private Button btnKickstartBt;
    private Button btnCustomAction;
    private Button btnExportDiag;
    private Button btnClearLog;

    private final BroadcastReceiver uiRefreshReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            refreshStatus();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        bindViews();
        initValues();
        bindListeners();

        // 首次打开如果设置为开启，则直接拉起守护服务
        if (Prefs.isServiceEnabled(this) && !isServiceRunning()) {
            startService(new Intent(this, BtKeepAliveService.class));
        }
        refreshStatus();
    }

    @Override
    protected void onResume() {
        super.onResume();
        registerReceiver(uiRefreshReceiver, new IntentFilter(BtKeepAliveService.ACTION_STATUS_CHANGED));
        refreshStatus();
    }

    @Override
    protected void onPause() {
        try {
            unregisterReceiver(uiRefreshReceiver);
        } catch (Throwable ignored) {
        }
        super.onPause();
    }

    private void bindViews() {
        tvStatus = (TextView) findViewById(R.id.tv_service_status);
        tvBtState = (TextView) findViewById(R.id.tv_bt_state);
        tvCurrentPkg = (TextView) findViewById(R.id.tv_bt_pkg);
        tvDelayValue = (TextView) findViewById(R.id.tv_delay_value);
        tvLastLog = (TextView) findViewById(R.id.tv_last_log);

        cbKeepBtOn = (CheckBox) findViewById(R.id.cb_keep_bt_on);
        cbKeepMusic = (CheckBox) findViewById(R.id.cb_keep_music);
        cbAutoPlayConnect = (CheckBox) findViewById(R.id.cb_auto_play_connect);
        cbFloatingBall = (CheckBox) findViewById(R.id.cb_floating_ball);
        cbBootKickstart = (CheckBox) findViewById(R.id.cb_boot_kickstart);
        cbHoldFocus = (CheckBox) findViewById(R.id.cb_hold_focus);
        cbAutoBoot = (CheckBox) findViewById(R.id.cb_auto_boot);
        sbDelay = (SeekBar) findViewById(R.id.sb_delay);

        btnToggleService = (Button) findViewById(R.id.btn_toggle_service);
        btnScanBtPkg = (Button) findViewById(R.id.btn_scan_bt_pkg);
        btnManualResume = (Button) findViewById(R.id.btn_manual_resume);
        btnKickstartBt = (Button) findViewById(R.id.btn_kickstart_bt);
        btnCustomAction = (Button) findViewById(R.id.btn_custom_action);
        btnExportDiag = (Button) findViewById(R.id.btn_export_diag);
        btnClearLog = (Button) findViewById(R.id.btn_clear_log);
    }

    private void initValues() {
        cbKeepBtOn.setChecked(Prefs.isKeepBtOn(this));
        cbKeepMusic.setChecked(Prefs.isKeepMusicPlaying(this));
        cbAutoPlayConnect.setChecked(Prefs.isAutoPlayOnConnect(this));
        cbFloatingBall.setChecked(Prefs.isShowFloatingBall(this));
        cbBootKickstart.setChecked(Prefs.isBootKickstartBt(this));
        cbHoldFocus.setChecked(Prefs.isHoldAudioFocus(this));
        cbAutoBoot.setChecked(Prefs.isAutoBoot(this));

        int delay = Prefs.getResumeDelayMs(this);
        sbDelay.setMax(28); // 200ms ~ 3000ms，每步 100ms
        sbDelay.setProgress((delay - 200) / 100);
        tvDelayValue.setText("离开蓝牙页后恢复延迟：" + delay + " ms");
    }

    private void bindListeners() {
        cbKeepBtOn.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                Prefs.setKeepBtOn(MainActivity.this, isChecked);
            }
        });

        cbKeepMusic.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                Prefs.setKeepMusicPlaying(MainActivity.this, isChecked);
            }
        });

        cbAutoPlayConnect.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                Prefs.setAutoPlayOnConnect(MainActivity.this, isChecked);
            }
        });

        cbFloatingBall.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                Prefs.setShowFloatingBall(MainActivity.this, isChecked);
                if (isServiceRunning()) {
                    Intent i = new Intent(MainActivity.this, BtKeepAliveService.class);
                    i.setAction(BtKeepAliveService.ACTION_UPDATE_OVERLAY);
                    startService(i);
                }
            }
        });

        cbBootKickstart.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                Prefs.setBootKickstartBt(MainActivity.this, isChecked);
            }
        });

        cbHoldFocus.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                Prefs.setHoldAudioFocus(MainActivity.this, isChecked);
            }
        });

        cbAutoBoot.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                Prefs.setAutoBoot(MainActivity.this, isChecked);
            }
        });

        sbDelay.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int delayMs = 200 + progress * 100;
                tvDelayValue.setText("离开蓝牙页后恢复延迟：" + delayMs + " ms");
                if (fromUser) {
                    Prefs.setResumeDelayMs(MainActivity.this, delayMs);
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
            }
        });

        btnToggleService.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (isServiceRunning()) {
                    Prefs.setServiceEnabled(MainActivity.this, false);
                    stopService(new Intent(MainActivity.this, BtKeepAliveService.class));
                    Toast.makeText(MainActivity.this, "已停止蓝牙常开守护", Toast.LENGTH_SHORT).show();
                } else {
                    Prefs.setServiceEnabled(MainActivity.this, true);
                    startService(new Intent(MainActivity.this, BtKeepAliveService.class));
                    Toast.makeText(MainActivity.this, "已启动蓝牙常开守护", Toast.LENGTH_SHORT).show();
                }
                refreshStatus();
            }
        });

        btnScanBtPkg.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showSelectBtPackageDialog();
            }
        });

        btnManualResume.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Intent i = new Intent(MainActivity.this, BtKeepAliveService.class);
                i.setAction(BtKeepAliveService.ACTION_FORCE_RESUME);
                startService(i);
                Toast.makeText(MainActivity.this, "已发送恢复蓝牙播放指令", Toast.LENGTH_SHORT).show();
            }
        });

        btnKickstartBt.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Intent i = new Intent(MainActivity.this, BtKeepAliveService.class);
                i.setAction(BtKeepAliveService.ACTION_KICKSTART_BT_APP);
                startService(i);
                Toast.makeText(MainActivity.this, "正在启动原厂蓝牙App激活模块...", Toast.LENGTH_SHORT).show();
            }
        });

        btnCustomAction.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showCustomActionInputDialog();
            }
        });

        btnClearLog.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Prefs.clearLogHistory(MainActivity.this);
                refreshStatus();
            }
        });

        btnExportDiag.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                btnExportDiag.setEnabled(false);
                btnExportDiag.setText("正在导出...");
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        final String result = CarBtInspector.exportCarBtDiagnostics(MainActivity.this);
                        runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                btnExportDiag.setEnabled(true);
                                btnExportDiag.setText("导出车机蓝牙信息到U盘");
                                Prefs.setLastLog(MainActivity.this, result);
                                refreshStatus();
                                Toast.makeText(MainActivity.this, result, Toast.LENGTH_LONG).show();
                            }
                        });
                    }
                }).start();
            }
        });
    }

    private void showSelectBtPackageDialog() {
        final List<String> candidates = BtAudioHelper.scanBluetoothPackages(this);
        final String[] items = new String[candidates.size() + 2];
        items[0] = "自动识别（推荐）";
        for (int i = 0; i < candidates.size(); i++) {
            items[i + 1] = candidates.get(i);
        }
        items[items.length - 1] = "手动输入包名...";

        new AlertDialog.Builder(this)
                .setTitle("选择车机蓝牙音乐应用")
                .setItems(items, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        if (which == 0) {
                            Prefs.setBtAppPackage(MainActivity.this, "");
                            refreshStatus();
                        } else if (which == items.length - 1) {
                            showManualPackageInputDialog();
                        } else {
                            Prefs.setBtAppPackage(MainActivity.this, candidates.get(which - 1));
                            refreshStatus();
                        }
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void showManualPackageInputDialog() {
        final EditText et = new EditText(this);
        et.setText(Prefs.getBtAppPackage(this));
        et.setHint("例如 com.byd.btmusic");
        new AlertDialog.Builder(this)
                .setTitle("输入车机蓝牙音乐包名")
                .setView(et)
                .setPositiveButton("确定", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        Prefs.setBtAppPackage(MainActivity.this, et.getText().toString());
                        refreshStatus();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void showCustomActionInputDialog() {
        final EditText et = new EditText(this);
        et.setText(Prefs.getCustomPlayAction(this));
        et.setHint("可选：如 com.byd.btmusic.PLAY");
        new AlertDialog.Builder(this)
                .setTitle("设置车机私有恢复播放广播 Action")
                .setView(et)
                .setPositiveButton("保存", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        Prefs.setCustomPlayAction(MainActivity.this, et.getText().toString());
                        Toast.makeText(MainActivity.this, "已保存自定义广播", Toast.LENGTH_SHORT).show();
                        refreshStatus();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void refreshStatus() {
        boolean running = isServiceRunning();
        tvStatus.setText(running ? "守护状态：运行中（前台保活）" : "守护状态：已停止");
        tvStatus.setTextColor(running ? 0xFF4CAF50 : 0xFFFF5252);
        btnToggleService.setText(running ? "停止守护服务" : "启动守护服务");

        BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
        if (adapter == null) {
            tvBtState.setText("蓝牙硬件：外挂车机蓝牙模块（非标准Android适配器）");
        } else {
            tvBtState.setText(adapter.isEnabled() ? "标准蓝牙状态：已开启" : "标准蓝牙状态：已关闭");
        }

        String pkg = Prefs.getBtAppPackage(this);
        String customAct = Prefs.getCustomPlayAction(this);
        String extra = customAct.length() > 0 ? (" | 私有广播：" + customAct) : "";
        tvCurrentPkg.setText("蓝牙音乐包名：" + (pkg.length() == 0 ? "自动识别" : pkg) + extra);
        tvLastLog.setText("运行日志（最新在上）：\n" + Prefs.getLogHistory(this));
    }

    @SuppressWarnings("deprecation")
    private boolean isServiceRunning() {
        try {
            ActivityManager am = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
            if (am == null) {
                return false;
            }
            List<ActivityManager.RunningServiceInfo> list = am.getRunningServices(100);
            if (list != null) {
                String target = BtKeepAliveService.class.getName();
                for (ActivityManager.RunningServiceInfo info : list) {
                    if (target.equals(info.service.getClassName())) {
                        return true;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }
}
