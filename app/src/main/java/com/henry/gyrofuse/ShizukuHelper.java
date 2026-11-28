package com.henry.gyrofuse;

import android.content.ComponentName;
import android.content.Context;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.os.IBinder;
import android.util.Log;

import java.util.concurrent.CopyOnWriteArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import rikka.shizuku.Shizuku;

/**
 * Shizuku 状态与 shell 侧 UserService 的连接管理（纯静态，进程内共享）。
 */
public final class ShizukuHelper {

    private static final String TAG = "GyroPadShizuku";
    public static final int PERMISSION_REQUEST = 0x5A17;

    public interface Listener { void onShizukuStateChanged(); }

    private static final List<Listener> listeners = new CopyOnWriteArrayList<>();
    private static final AtomicBoolean inited = new AtomicBoolean(false);

    private static volatile IPadGyroService service;
    private static volatile boolean binding = false;
    private static volatile boolean bound = false;
    private static volatile String lastError = "";
    private static volatile long lastBindAttempt = 0;
    private static volatile boolean everConnected = false;
    private static final long BIND_TIMEOUT_MS = 8000;

    private static Shizuku.UserServiceArgs serviceArgs;
    private static ServiceConnection connection;

    private ShizukuHelper() { }

    public static void init(Context ctx) {
        if (!inited.compareAndSet(false, true)) return;
        Shizuku.addBinderReceivedListener(() -> {
            Log.i(TAG, "binder received");
            notifyListeners();
        });
        Shizuku.addBinderDeadListener(() -> {
            Log.w(TAG, "binder dead");
            service = null;
            bound = false;
            binding = false;
            notifyListeners();
        });
        Shizuku.addRequestPermissionResultListener((requestCode, grantResult) -> {
            if (requestCode == PERMISSION_REQUEST) {
                Log.i(TAG, "permission result=" + grantResult);
                notifyListeners();
            }
        });
        buildArgs(ctx.getApplicationContext());
    }

    private static void buildArgs(Context ctx) {
        if (serviceArgs != null) return;
        boolean debuggable = (ctx.getApplicationInfo().flags
                & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0;
        serviceArgs = new Shizuku.UserServiceArgs(
                new ComponentName(ctx.getPackageName(), PadGyroUserService.class.getName()))
                .daemon(false)
                .processNameSuffix("padgyro")
                .debuggable(debuggable)
                .version(6);
        connection = new ServiceConnection() {
            @Override public void onServiceConnected(ComponentName name, IBinder binder) {
                Log.i(TAG, "user service connected");
                service = IPadGyroService.Stub.asInterface(binder);
                bound = true;
                binding = false;
                everConnected = true;
                lastError = "";
                notifyListeners();
            }

            @Override public void onServiceDisconnected(ComponentName name) {
                Log.w(TAG, "user service disconnected");
                service = null;
                bound = false;
                binding = false;
                notifyListeners();
            }
        };
    }

    private static void notifyListeners() {
        for (Listener l : listeners) {
            try { l.onShizukuStateChanged(); } catch (Throwable ignored) { }
        }
    }

    public static void addListener(Listener l) { if (!listeners.contains(l)) listeners.add(l); }
    public static void removeListener(Listener l) { listeners.remove(l); }

    public static boolean isBinderAlive() {
        try { return Shizuku.pingBinder(); } catch (Throwable t) { return false; }
    }

    public static boolean hasPermission() {
        try {
            return isBinderAlive() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) {
            return false;
        }
    }

    public static boolean permissionDenied() {
        try {
            return isBinderAlive() && Shizuku.shouldShowRequestPermissionRationale();
        } catch (Throwable t) {
            return false;
        }
    }

    public static void requestPermission() {
        try {
            if (!isBinderAlive()) return;
            Shizuku.requestPermission(PERMISSION_REQUEST);
        } catch (Throwable t) {
            lastError = "requestPermission: " + t;
        }
    }

    /** 绑定 shell 侧服务；已绑定/正在绑定则忽略 */
    public static void ensureBound(Context ctx) {
        init(ctx);
        if (service != null) return;
        if (!hasPermission()) return;
        long now = System.currentTimeMillis();
        // 绑定请求发出后若 8 秒还没回调，视为失败并重试（Shizuku 服务器可能刚启动）
        if (binding && now - lastBindAttempt < BIND_TIMEOUT_MS) return;
        if (binding) {
            binding = false;
            lastError = "shell 服务 8 秒内未连接，正在重试";
            notifyListeners();
        }
        if (now - lastBindAttempt < 1200) return;
        lastBindAttempt = now;
        binding = true;
        try {
            Shizuku.bindUserService(serviceArgs, connection);
            Log.i(TAG, "bindUserService requested");
        } catch (Throwable t) {
            binding = false;
            lastError = "bind: " + t;
            Log.e(TAG, "bind failed", t);
        }
    }

    public static void unbind(Context ctx) {
        try {
            if (serviceArgs != null && connection != null) {
                Shizuku.unbindUserService(serviceArgs, connection, true);
            }
        } catch (Throwable ignored) { }
        service = null;
        bound = false;
        binding = false;
    }

    public static IPadGyroService get() { return bound ? service : null; }

    public static boolean isBound() { return bound && service != null; }

    public static String getLastError() { return lastError; }

    public static String stateText(Context c) {
        if (!isBinderAlive()) return c.getString(R.string.shizuku_unavailable);
        if (!hasPermission()) return c.getString(R.string.shizuku_no_permission);
        if (isBound()) return c.getString(R.string.shizuku_connected);
        if (binding) return c.getString(R.string.shizuku_binding);
        return c.getString(R.string.shizuku_waiting);
    }

    /** 出问题时给用户看的诊断信息 */
    public static String diagText() {
        StringBuilder b = new StringBuilder();
        b.append("Shizuku 版本: ");
        try { b.append(Shizuku.getVersion()); } catch (Throwable t) { b.append('?'); }
        b.append("\n服务 uid: ");
        try { b.append(Shizuku.getUid()); } catch (Throwable t) { b.append('?'); }
        b.append("\nbinder: ").append(isBinderAlive() ? "alive" : "dead");
        b.append("\npermission: ").append(hasPermission() ? "granted" : "denied");
        b.append("\nbound: ").append(bound).append("  everConnected: ").append(everConnected);
        b.append("\nbinding: ").append(binding);
        b.append("\nlastError: ").append(lastError);
        return b.toString();
    }
}
