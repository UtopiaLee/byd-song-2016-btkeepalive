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
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

/**
 * 适配车机横屏的现代卡片式主控界面（Android 4.2.2 原生控件，零依赖、不闪退）
 */
public class MainActivity extends Activity {

    private View viewStatusDot;
    private TextView tvStatus;
    private TextView tvBtState;
    private TextView tvCurrentPkg;
    private TextView tvDelayValue;
    private TextView tvLastLog;

    private Switch swBtPower;
    private Switch swServiceGuard;
    private Switch swKeepBtOn;
    private Switch swKeepMusic;
    private Switch swAutoPlayConnect;
    private Switch swFloatingBall;
    private Switch swBootKickstart;
    private Switch swHoldFocus;
    private Switch swAutoBoot;
    private SeekBar sbDelay;

    private Button btnScanBtPkg;
    private Button btnManualResume;
    private Button btnKickstartBt;
    private Button btnCustomAction;
    private Button btnExportDiag;
    private Button btnClearLog;

    private boolean isUpdatingSwitches = false;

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
        IntentFilter filter = new IntentFilter();
        filter.addAction(BtKeepAliveService.ACTION_STATUS_CHANGED);
        filter.addAction(BluetoothAdapter.ACTION_STATE_CHANGED);
        registerReceiver(uiRefreshReceiver, filter);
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
        viewStatusDot = findViewById(R.id.view_status_dot);
        tvStatus = (TextView) findViewById(R.id.tv_service_status);
        tvBtState = (TextView) findViewById(R.id.tv_bt_state);
        tvCurrentPkg = (TextView) findViewById(R.id.tv_bt_pkg);
        tvDelayValue = (TextView) findViewById(R.id.tv_delay_value);
        tvLastLog = (TextView) findViewById(R.id.tv_last_log);

        swBtPower = (Switch) findViewById(R.id.sw_bt_power);
        swServiceGuard = (Switch) findViewById(R.id.sw_service_guard);
        swKeepBtOn = (Switch) findViewById(R.id.sw_keep_bt_on);
        swKeepMusic = (Switch) findViewById(R.id.sw_keep_music);
        swAutoPlayConnect = (Switch) findViewById(R.id.sw_auto_play_connect);
        swFloatingBall = (Switch) findViewById(R.id.sw_floating_ball);
        swBootKickstart = (Switch) findViewById(R.id.sw_boot_kickstart);
        swHoldFocus = (Switch) findViewById(R.id.sw_hold_focus);
        swAutoBoot = (Switch) findViewById(R.id.sw_auto_boot);
        sbDelay = (SeekBar) findViewById(R.id.sb_delay);

        btnScanBtPkg = (Button) findViewById(R.id.btn_scan_bt_pkg);
        btnManualResume = (Button) findViewById(R.id.btn_manual_resume);
        btnKickstartBt = (Button) findViewById(R.id.btn_kickstart_bt);
        btnCustomAction = (Button) findViewById(R.id.btn_custom_action);
        btnExportDiag = (Button) findViewById(R.id.btn_export_diag);
        btnClearLog = (Button) findViewById(R.id.btn_clear_log);
    }

    private void initValues() {
        isUpdatingSwitches = true;
        swKeepBtOn.setChecked(Prefs.isKeepBtOn(this));
        swKeepMusic.setChecked(Prefs.isKeepMusicPlaying(this));
        swAutoPlayConnect.setChecked(Prefs.isAutoPlayOnConnect(this));
        swFloatingBall.setChecked(Prefs.isShowFloatingBall(this));
        swBootKickstart.setChecked(Prefs.isBootKickstartBt(this));
        swHoldFocus.setChecked(Prefs.isHoldAudioFocus(this));
        swAutoBoot.setChecked(Prefs.isAutoBoot(this));
        isUpdatingSwitches = false;

        int delay = Prefs.getResumeDelayMs(this);
        sbDelay.setMax(28); // 200ms ~ 3000ms，每步 100ms
        sbDelay.setProgress((delay - 200) / 100);
        tvDelayValue.setText("离开蓝牙页后恢复延迟：" + delay + " ms");
    }

    private void bindListeners() {
        // 真正的蓝牙开关（Switch）：直接开/关标准蓝牙，并在外挂蓝牙车机上联动保活原厂蓝牙服务
        swBtPower.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                if (isUpdatingSwitches) {
                    return;
                }
                BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
                if (isChecked) {
                    Prefs.setKeepBtOn(MainActivity.this, true);
                    isUpdatingSwitches = true;
                    swKeepBtOn.setChecked(true);
                    isUpdatingSwitches = false;
                    if (adapter != null) {
                        try {
                            adapter.enable();
                        } catch (Throwable ignored) {
                        }
                    }
                    CarBtInspector.keepOriginalBtServicesAlive(MainActivity.this);
                    Toast.makeText(MainActivity.this, "已开启蓝牙", Toast.LENGTH_SHORT).show();
                } else {
                    // 用户手动关闭蓝牙时，同步暂停“断开关自动重开”，避免刚关又被拉起
                    Prefs.setKeepBtOn(MainActivity.this, false);
                    isUpdatingSwitches = true;
                    swKeepBtOn.setChecked(false);
                    isUpdatingSwitches = false;
                    if (adapter != null) {
                        try {
                            adapter.disable();
                        } catch (Throwable ignored) {
                        }
                    }
                    Toast.makeText(MainActivity.this, "已关闭蓝牙", Toast.LENGTH_SHORT).show();
                }
                refreshStatus();
            }
        });

        // 后台守护总开关（Switch）
        swServiceGuard.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                if (isUpdatingSwitches) {
                    return;
                }
                if (isChecked) {
                    Prefs.setServiceEnabled(MainActivity.this, true);
                    startService(new Intent(MainActivity.this, BtKeepAliveService.class));
                    Toast.makeText(MainActivity.this, "已开启后台常开守护", Toast.LENGTH_SHORT).show();
                } else {
                    Prefs.setServiceEnabled(MainActivity.this, false);
                    stopService(new Intent(MainActivity.this, BtKeepAliveService.class));
                    Toast.makeText(MainActivity.this, "已关闭后台常开守护", Toast.LENGTH_SHORT).show();
                }
                refreshStatus();
            }
        });

        swKeepBtOn.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                if (isUpdatingSwitches) {
                    return;
                }
                Prefs.setKeepBtOn(MainActivity.this, isChecked);
            }
        });

        swKeepMusic.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                if (isUpdatingSwitches) {
                    return;
                }
                Prefs.setKeepMusicPlaying(MainActivity.this, isChecked);
            }
        });

        swAutoPlayConnect.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                if (isUpdatingSwitches) {
                    return;
                }
                Prefs.setAutoPlayOnConnect(MainActivity.this, isChecked);
            }
        });

        swFloatingBall.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                if (isUpdatingSwitches) {
                    return;
                }
                Prefs.setShowFloatingBall(MainActivity.this, isChecked);
                if (isServiceRunning()) {
                    Intent i = new Intent(MainActivity.this, BtKeepAliveService.class);
                    i.setAction(BtKeepAliveService.ACTION_UPDATE_OVERLAY);
                    startService(i);
                }
            }
        });

        swBootKickstart.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                if (isUpdatingSwitches) {
                    return;
                }
                Prefs.setBootKickstartBt(MainActivity.this, isChecked);
            }
        });

        swHoldFocus.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                if (isUpdatingSwitches) {
                    return;
                }
                Prefs.setHoldAudioFocus(MainActivity.this, isChecked);
            }
        });

        swAutoBoot.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                if (isUpdatingSwitches) {
                    return;
                }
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
                btnExportDiag.setText("导出中...");
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        final String result = CarBtInspector.exportCarBtDiagnostics(MainActivity.this);
                        runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                btnExportDiag.setEnabled(true);
                                btnExportDiag.setText("导出蓝牙到U盘");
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
        tvStatus.setText(running ? "守护运行中" : "守护已停止");
        tvStatus.setTextColor(running ? 0xFF00E676 : 0xFFFF5252);
        viewStatusDot.setBackgroundResource(running ? R.drawable.dot_online : R.drawable.dot_offline);

        BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
        boolean btOn;
        if (adapter == null) {
            btOn = Prefs.isKeepBtOn(this);
            tvBtState.setText(btOn ? "外挂车机蓝牙模块 · 已开启保活" : "外挂车机蓝牙模块 · 已暂停保活");
        } else {
            btOn = adapter.isEnabled();
            tvBtState.setText(btOn ? "标准蓝牙已开启" : "标准蓝牙已关闭");
        }

        isUpdatingSwitches = true;
        swServiceGuard.setChecked(running);
        swBtPower.setChecked(btOn);
        swKeepBtOn.setChecked(Prefs.isKeepBtOn(this));
        isUpdatingSwitches = false;

        String pkg = Prefs.getBtAppPackage(this);
        String customAct = Prefs.getCustomPlayAction(this);
        String extra = customAct.length() > 0 ? (" | 私有广播：" + customAct) : "";
        tvCurrentPkg.setText("蓝牙音乐包名：" + (pkg.length() == 0 ? "自动识别" : pkg) + extra);
        tvLastLog.setText(Prefs.getLogHistory(this));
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
