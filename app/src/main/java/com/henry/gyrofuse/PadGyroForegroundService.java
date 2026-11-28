package com.henry.gyrofuse;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.SystemClock;
import android.util.Log;

import org.json.JSONObject;

/**
 * 前台服务：保持陀螺仪采样并把帧送给 shell 侧的 padgyrod。
 * 虚拟手柄本身由 padgyrod 持有，这里只负责生命周期与传感器。
 */
public class PadGyroForegroundService extends Service implements ShizukuHelper.Listener {

    private static final String TAG = "GyroPadFg";
    public static final String ACTION_START = "com.henry.gyrofuse.START";
    public static final String ACTION_STOP = "com.henry.gyrofuse.STOP";
    public static final String ACTION_RELOAD = "com.henry.gyrofuse.RELOAD";
    public static final String CHANNEL_ID = "gyropad";
    public static final int NOTIFICATION_ID = 0x4750;

    // 供 UI 轮询的全局快照
    public static volatile boolean wantRunning = false;
    public static volatile boolean padStarted = false;
    public static volatile boolean sensorsOn = false;
    public static volatile String statusJson = "";
    public static volatile String lastError = "";
    public static volatile long frames = 0;
    public static volatile int kind = Config.KIND_SWITCH;

    private Config config;
    private SensorManager sensorManager;
    private Sensor gyroSensor;
    private Sensor accelSensor;
    private HandlerThread sensorThread;
    private Handler sensorHandler;
    private Handler uiHandler;
    private final Handler pollHandler = new Handler();

    private volatile float ax, ay, az;
    private volatile long lastGyroNs;
    private volatile int feedErrors;

    private final SensorEventListener sensorListener = new SensorEventListener() {
        @Override public void onSensorChanged(SensorEvent e) {
            if (e.sensor.getType() == Sensor.TYPE_GYROSCOPE) {
                long now = SystemClock.elapsedRealtimeNanos();
                // 200Hz 已经够用，过度采样只是浪费电
                if (now - lastGyroNs < 3_500_000L) return;
                lastGyroNs = now;
                IPadGyroService s = ShizukuHelper.get();
                if (s == null) return;
                try {
                    s.feedGyro(System.nanoTime(), e.values[0], e.values[1], e.values[2],
                            ax, ay, az);
                    frames++;
                } catch (Throwable t) {
                    if (++feedErrors % 50 == 1) lastError = "feedGyro: " + t;
                }
            } else if (e.sensor.getType() == Sensor.TYPE_ACCELEROMETER) {
                ax = e.values[0] / 9.80665f;
                ay = e.values[1] / 9.80665f;
                az = e.values[2] / 9.80665f;
            }
        }
        @Override public void onAccuracyChanged(Sensor sensor, int accuracy) { }
    };

    private final Runnable poller = new Runnable() {
        @Override public void run() {
            pollStatus();
            pollHandler.postDelayed(this, 800);
        }
    };

    @Override public void onCreate() {
        super.onCreate();
        ShizukuHelper.init(this);
        ShizukuHelper.addListener(this);
        uiHandler = new Handler(getMainLooper());
        createChannel();
        config = Config.load(this);
        kind = config.kind;
        startForegroundCompat(buildNotification(getString(R.string.notif_idle)));
        pollHandler.post(poller);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : null;
        if (ACTION_STOP.equals(action)) {
            stopEverything();
            stopForeground(true);
            stopSelf();
            return START_NOT_STICKY;
        }
        if (ACTION_RELOAD.equals(action)) {
            reloadSettings();
            return START_STICKY;
        }
        // 默认 START
        config = Config.load(this);
        wantRunning = true;
        startForegroundCompat(buildNotification(getString(R.string.notif_connecting)));
        ShizukuHelper.ensureBound(this);
        uiHandler.postDelayed(this::sync, 300);
        return START_STICKY;
    }

    @Override public void onDestroy() {
        stopEverything();
        ShizukuHelper.removeListener(this);
        pollHandler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    // ------------------------------------------------------------

    public static void start(Context ctx) {
        Intent i = new Intent(ctx, PadGyroForegroundService.class).setAction(ACTION_START);
        if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i);
        else ctx.startService(i);
    }

    public static void stop(Context ctx) {
        Intent i = new Intent(ctx, PadGyroForegroundService.class).setAction(ACTION_STOP);
        ctx.startService(i);
    }

    public static void reload(Context ctx) {
        Intent i = new Intent(ctx, PadGyroForegroundService.class).setAction(ACTION_RELOAD);
        ctx.startService(i);
    }

    public static void sendCommand(String cmd) {
        IPadGyroService s = ShizukuHelper.get();
        if (s == null) return;
        try { s.command(cmd); } catch (Throwable ignored) { }
    }

    // ------------------------------------------------------------

    @Override public void onShizukuStateChanged() {
        uiHandler.post(this::sync);
    }

    private void reloadSettings() {
        Config old = config;
        config = Config.load(this);
        kind = config.kind;
        boolean needsRestart = old == null || old.kind != config.kind
                || !old.padPath.equals(config.padPath)
                || old.grab != config.grab;
        if (needsRestart && padStarted) {
            stopPad();
        }
        if (padStarted) applyLiveParams();
        sync();
    }

    private void applyLiveParams() {
        sendCommand("sens=" + config.sens);
        sendCommand("sensx=" + config.sensX);
        sendCommand("sensy=" + config.sensY);
        sendCommand("curve=" + Config.curveName(config.curveMode));
        if (config.curveMode == 3) sendCommand("pts=" + config.curvePoints);
        sendCommand("max_rate=" + config.maxRate);
        sendCommand("dead=" + config.deadzone);
        sendCommand("expo=" + config.expo);
        sendCommand("smooth=" + config.smooth);
        sendCommand("mode=" + config.gyroMode);
        sendCommand("out=" + config.gyroOut);
        sendCommand("yaw=" + axisName(config.yawAxis));
        sendCommand("pitch=" + axisName(config.pitchAxis));
        sendCommand("invx=" + (config.invertX ? 1 : 0));
        sendCommand("invy=" + (config.invertY ? 1 : 0));
        sendCommand("swap=" + (config.swapXY ? 1 : 0));
        sendCommand("override=" + (config.override ? 1 : 0));
        sendCommand("thresh=" + config.triggerThresh);
        sendCommand("home=" + config.homeAction);
    }

    private static String axisName(int a) {
        if (a == 3) return "auto";
        return a == 1 ? "y" : a == 2 ? "z" : "x";
    }

    private void sync() {
        IPadGyroService s = ShizukuHelper.get();
        if (s == null) {
            ShizukuHelper.ensureBound(this);
            updateNotification(wantRunning ? getString(R.string.notif_waiting_shizuku)
                    : getString(R.string.notif_idle));
            return;
        }
        if (wantRunning && !padStarted) {
            String err;
            try {
                err = s.start(config.toNativeConfig());
            } catch (Throwable t) {
                err = String.valueOf(t);
            }
            if (err == null || err.isEmpty()) {
                padStarted = true;
                lastError = "";
                startSensors();
                applyLiveParams();
                updateNotification(getString(R.string.notif_running));
                // 启动瞬间做一次漂移校准
                uiHandler.postDelayed(() -> sendCommand("calibrate"), 700);
            } else {
                lastError = err;
                updateNotification(getString(R.string.notif_failed));
            }
        } else if (!wantRunning && padStarted) {
            stopPad();
        }
        updateNotification(padStarted ? getString(R.string.notif_running)
                : getString(R.string.notif_idle));
    }

    private void stopPad() {
        IPadGyroService s = ShizukuHelper.get();
        if (s != null) {
            try { s.stop(); } catch (Throwable ignored) { }
        }
        padStarted = false;
        stopSensors();
        statusJson = "";
    }

    private void stopEverything() {
        wantRunning = false;
        stopPad();
        padStarted = false;
    }

    private void startSensors() {
        if (sensorsOn) return;
        sensorManager = (SensorManager) getSystemService(SENSOR_SERVICE);
        if (sensorManager == null) { lastError = "no SensorManager"; return; }
        gyroSensor = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE);
        accelSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        if (gyroSensor == null) {
            lastError = getString(R.string.no_gyro);
            return;
        }
        sensorThread = new HandlerThread("gyro-sensor");
        sensorThread.start();
        sensorHandler = new Handler(sensorThread.getLooper());
        sensorManager.registerListener(sensorListener, gyroSensor, 5000, 0, sensorHandler);
        if (accelSensor != null)
            sensorManager.registerListener(sensorListener, accelSensor, 20_000, 0, sensorHandler);
        sensorsOn = true;
        Log.i(TAG, "sensors started");
    }

    private void stopSensors() {
        if (sensorManager != null) sensorManager.unregisterListener(sensorListener);
        if (sensorThread != null) { sensorThread.quitSafely(); sensorThread = null; }
        sensorHandler = null;
        sensorsOn = false;
    }

    private void pollStatus() {
        IPadGyroService s = ShizukuHelper.get();
        if (s == null) {
            statusJson = "";
            return;
        }
        try {
            if (padStarted && !s.alive()) {
                padStarted = false;
                stopSensors();
                lastError = getString(R.string.service_exited);
                updateNotification(getString(R.string.notif_stopped));
                statusJson = "";
                return;
            }
            statusJson = s.status();
            String l = s.logs(8);
            if (l != null) {
                String[] lines = l.split("\n");
                for (int i = lines.length - 1; i >= 0; i--) {
                    if (lines[i].startsWith("ERROR")) { lastError = lines[i]; break; }
                }
            }
        } catch (Throwable ignored) { }
        if (padStarted) updateNotification(statusActive()
                ? getString(R.string.notif_active) : getString(R.string.notif_wait_trigger));
    }

    private boolean statusActive() {
        try {
            JSONObject o = new JSONObject(statusJson);
            return o.optInt("gyro", 0) == 1;
        } catch (Exception e) {
            return false;
        }
    }

    // ------------------------------------------------------------

    private void createChannel() {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm == null) return;
        NotificationChannel ch = new NotificationChannel(CHANNEL_ID,
                getString(R.string.notif_channel), NotificationManager.IMPORTANCE_LOW);
        ch.setDescription(getString(R.string.notif_channel));
        ch.setShowBadge(false);
        nm.createNotificationChannel(ch);
    }

    private Notification buildNotification(String text) {
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Intent stop = new Intent(this, PadGyroForegroundService.class).setAction(ACTION_STOP);
        PendingIntent stopPi = PendingIntent.getService(this, 1, stop,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        String[] kindNames = Lang.wrap(this).getResources().getStringArray(R.array.kind_names);
        String type = kindNames[config != null && config.kind == Config.KIND_DS4 ? 1
                : config != null && config.kind == Config.KIND_GENERIC ? 2 : 0];

        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);
        b.setContentTitle(getString(R.string.notif_title, getString(R.string.app_name), type))
                .setContentText(text)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentIntent(pi)
                .setOngoing(true)
                .addAction(new Notification.Action.Builder(
                        android.R.drawable.ic_menu_close_clear_cancel,
                        getString(R.string.notif_stop), stopPi).build());
        return b.build();
    }

    private void updateNotification(String text) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null) nm.notify(NOTIFICATION_ID, buildNotification(text));
    }

    private void startForegroundCompat(Notification n) {
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(NOTIFICATION_ID, n);
        }
    }
}
