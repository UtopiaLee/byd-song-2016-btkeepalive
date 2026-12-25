package com.byd.btkeepalive;

import android.app.ActivityManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.os.Environment;
import android.util.Log;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 专门针对比亚迪宋 2016（Android 4.2.2 CarPad）非标准/独立蓝牙芯片模块的：
 * 1. 自动扫描并拉起车机原厂蓝牙后台 Service（支持所有已安装的蓝牙相关包与 exported Service）；
 * 2. 一键导出车机蓝牙相关 APK、Service、Receiver 与运行状态报告到 U 盘或 SD 卡根目录，
 *    以便彻底定位原厂私有蓝牙协议/广播/串口指令。
 */
public final class CarBtInspector {

    private static final String TAG = "BydCarBtInspector";

    private static final String[] BT_KEYWORDS = new String[]{
            "bluetooth", "btmusic", "btaudio", "btphone", "btcall",
            "gocsdk", "carbt", "byd.bt", "byd.car", "byd.media",
            "nwd", "tw.", "autochips", "mtk", "mcu", "canbus", "audio", "music", "media"
    };

    private static final String[] STRICT_BT_KEYWORDS = new String[]{
            "bluetooth", "btmusic", "btaudio", "btphone", "btcall",
            "gocsdk", "carbt", "byd.bt", ".bt", "_bt", "bt."
    };

    private CarBtInspector() {
    }

    /**
     * 查找车机内所有蓝牙相关包的导出 Service，并尝试逐个 startService 保活
     */
    public static List<String> keepOriginalBtServicesAlive(Context context) {
        List<String> started = new ArrayList<String>();
        PackageManager pm = context.getPackageManager();
        String configuredPkg = Prefs.getBtAppPackage(context);

        try {
            List<PackageInfo> packages = pm.getInstalledPackages(PackageManager.GET_SERVICES);
            for (PackageInfo pi : packages) {
                if (pi == null || pi.packageName == null || pi.packageName.equals(context.getPackageName())) {
                    continue;
                }
                boolean match = (configuredPkg.length() > 0 && configuredPkg.equalsIgnoreCase(pi.packageName))
                        || isStrictBtPackage(pi.packageName);
                if (!match || pi.services == null) {
                    continue;
                }
                for (ServiceInfo si : pi.services) {
                    if (si == null || !si.enabled) {
                        continue;
                    }
                    // 只尝试启动 exported=true 或无额外高危权限限制的 Service，避免 SecurityException 刷屏
                    if (!si.exported) {
                        continue;
                    }
                    try {
                        Intent intent = new Intent();
                        intent.setComponent(new ComponentName(si.packageName, si.name));
                        ComponentName cn = context.startService(intent);
                        if (cn != null) {
                            started.add(si.packageName + "/" + si.name);
                        }
                    } catch (Throwable ignored) {
                    }
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "keepOriginalBtServicesAlive failed", t);
        }
        return started;
    }

    /**
     * 一键把车机内的蓝牙相关包名、Service、Receiver、正在运行的进程/服务以及原厂蓝牙 APK 导出到 U 盘或 SD 卡
     */
    public static String exportCarBtDiagnostics(Context context) {
        File outDir = findBestExportDirectory();
        if (outDir == null) {
            return "导出失败：未找到可写的 U 盘或存储卡目录";
        }
        File targetDir = new File(outDir, "byd_bt_dump");
        if (!targetDir.exists()) {
            targetDir.mkdirs();
        }

        StringBuilder report = new StringBuilder();
        report.append("=== BYD Song 2016 CarPad BT Diagnostics ===\n");
        report.append("Model: ").append(android.os.Build.MODEL).append("\n");
        report.append("Device: ").append(android.os.Build.DEVICE).append("\n");
        report.append("Board: ").append(android.os.Build.BOARD).append("\n");
        report.append("Release: ").append(android.os.Build.VERSION.RELEASE)
                .append(" (SDK ").append(android.os.Build.VERSION.SDK_INT).append(")\n");
        report.append("ExportDir: ").append(targetDir.getAbsolutePath()).append("\n\n");

        // 1. 当前运行的蓝牙/音频相关 Service
        report.append("--- Running Services ---\n");
        try {
            ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
            if (am != null) {
                @SuppressWarnings("deprecation")
                List<ActivityManager.RunningServiceInfo> running = am.getRunningServices(200);
                if (running != null) {
                    for (ActivityManager.RunningServiceInfo info : running) {
                        String cls = info.service.flattenToShortString();
                        if (containsAnyKeyword(cls, BT_KEYWORDS)) {
                            report.append("  ").append(cls)
                                    .append(" (fg=").append(info.foreground).append(")\n");
                        }
                    }
                }
            }
        } catch (Throwable t) {
            report.append("  error: ").append(t.getMessage()).append("\n");
        }

        // 2. 所有疑似蓝牙/车机控制包，并复制其原始 APK 文件出来供深度分析
        report.append("\n--- Installed BT / Car / Media Packages ---\n");
        int copiedApks = 0;
        try {
            PackageManager pm = context.getPackageManager();
            List<PackageInfo> packages = pm.getInstalledPackages(
                    PackageManager.GET_SERVICES | PackageManager.GET_RECEIVERS | PackageManager.GET_ACTIVITIES);
            for (PackageInfo pi : packages) {
                if (pi == null || pi.packageName == null) {
                    continue;
                }
                String pkg = pi.packageName;
                if (!containsAnyKeyword(pkg, BT_KEYWORDS)) {
                    continue;
                }
                String srcApk = (pi.applicationInfo != null) ? pi.applicationInfo.sourceDir : "";
                report.append("\n[PKG] ").append(pkg).append("\n");
                report.append("  APK: ").append(srcApk).append("\n");

                if (pi.activities != null && pi.activities.length > 0) {
                    report.append("  Activities:\n");
                    for (int i = 0; i < Math.min(pi.activities.length, 15); i++) {
                        report.append("    ").append(pi.activities[i].name)
                                .append(" (exported=").append(pi.activities[i].exported).append(")\n");
                    }
                }
                if (pi.services != null && pi.services.length > 0) {
                    report.append("  Services:\n");
                    for (int i = 0; i < pi.services.length; i++) {
                        report.append("    ").append(pi.services[i].name)
                                .append(" (exported=").append(pi.services[i].exported).append(")\n");
                    }
                }
                if (pi.receivers != null && pi.receivers.length > 0) {
                    report.append("  Receivers:\n");
                    for (int i = 0; i < pi.receivers.length; i++) {
                        report.append("    ").append(pi.receivers[i].name)
                                .append(" (exported=").append(pi.receivers[i].exported).append(")\n");
                    }
                }

                // 自动拷贝核心蓝牙 APK（限制单个 <= 25MB，防止拷贝过大媒体库）
                if (isStrictBtPackage(pkg) && srcApk != null && srcApk.length() > 0) {
                    File src = new File(srcApk);
                    if (src.exists() && src.canRead() && src.length() <= 25L * 1024L * 1024L) {
                        File dst = new File(targetDir, pkg + ".apk");
                        if (copyFile(src, dst)) {
                            copiedApks++;
                            report.append("  -> COPIED APK TO: ").append(dst.getName()).append("\n");
                        }
                    }
                }
            }
        } catch (Throwable t) {
            report.append("  error: ").append(t.getMessage()).append("\n");
        }

        // 3. 写入报告文件
        File reportFile = new File(targetDir, "car_bt_report.txt");
        try {
            FileOutputStream fos = new FileOutputStream(reportFile);
            OutputStreamWriter writer = new OutputStreamWriter(fos, "UTF-8");
            writer.write(report.toString());
            writer.flush();
            writer.close();
            return "已导出到：" + targetDir.getAbsolutePath() + "（含报告 + " + copiedApks + "个原厂蓝牙APK）";
        } catch (Throwable t) {
            return "写入报告失败：" + t.getMessage();
        }
    }

    /**
     * 优先查找插在车机上的 U 盘挂载点，找不到时退回到内置 SD 卡
     */
    private static File findBestExportDirectory() {
        String[] usbCandidates = new String[]{
                "/mnt/udisk", "/mnt/usb", "/mnt/usbhost", "/mnt/usbhost1", "/mnt/usbhost2",
                "/mnt/usb_storage", "/mnt/usb_storage/USB_DISK0", "/mnt/usb_storage/USB_DISK1",
                "/storage/udisk", "/storage/usb", "/storage/usb0", "/storage/usbdisk",
                "/mnt/external_sd", "/mnt/extsd"
        };
        for (String path : usbCandidates) {
            File dir = new File(path);
            if (dir.exists() && dir.isDirectory() && dir.canWrite()) {
                return dir;
            }
        }
        File ext = Environment.getExternalStorageDirectory();
        if (ext != null && ext.exists() && ext.canWrite()) {
            return ext;
        }
        return null;
    }

    private static boolean copyFile(File src, File dst) {
        FileInputStream in = null;
        FileOutputStream out = null;
        try {
            in = new FileInputStream(src);
            out = new FileOutputStream(dst);
            byte[] buf = new byte[16384];
            int len;
            while ((len = in.read(buf)) > 0) {
                out.write(buf, 0, len);
            }
            out.flush();
            return true;
        } catch (Throwable t) {
            return false;
        } finally {
            try {
                if (in != null) in.close();
            } catch (Throwable ignored) {
            }
            try {
                if (out != null) out.close();
            } catch (Throwable ignored) {
            }
        }
    }

    private static boolean isStrictBtPackage(String pkg) {
        return containsAnyKeyword(pkg, STRICT_BT_KEYWORDS);
    }

    private static boolean containsAnyKeyword(String text, String[] keywords) {
        if (text == null) {
            return false;
        }
        String lower = text.toLowerCase(Locale.US);
        for (String kw : keywords) {
            if (lower.contains(kw)) {
                return true;
            }
        }
        return false;
    }
}
