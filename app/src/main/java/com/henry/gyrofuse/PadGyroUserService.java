package com.henry.gyrofuse;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.os.Parcel;
import android.os.RemoteException;
import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * 运行在 Shizuku 的用户服务进程里（uid = shell 2000）。
 *
 * 注意：Shizuku 的 UserService 不是普通 Service —— 它要求类**直接实现 IBinder**
 * （即继承 AIDL 生成的 Stub），由 Shizuku 在 app_process 里反射实例化，
 * 不走 Android 的 Service 生命周期，也不需要在 manifest 里声明。
 * 写成 android.app.Service 的话 onServiceConnected 永远不会回调。
 */
public class PadGyroUserService extends IPadGyroService.Stub {

    private static final String TAG = "GyroPadSvc";
    private static final String DIR = "/data/local/tmp/gyropad";
    private static final String NATIVE_TAG = "v6";
    private static final int FRAME_MAGIC = 0x47524750; // "GPRG"
    private static final int DESTROY_CODE = 16777115;

    private final Object writeLock = new Object();
    private final Object logLock = new Object();
    private final ArrayDeque<String> logRing = new ArrayDeque<>();
    private final Context ctx; // Shizuku v13 会传进来，可能为 null

    private Process proc;
    private OutputStream stdin;
    private volatile boolean running;
    private volatile String lastStatus = "";
    private volatile String lastError = "";

    public PadGyroUserService() {
        this(null);
    }

    public PadGyroUserService(Context context) {
        this.ctx = context;
        addLog("constructed, uid=" + android.os.Process.myUid()
                + " pid=" + android.os.Process.myPid()
                + (context == null ? " (no context)" : " (context ok)"));
    }

    // ------------------------- AIDL -------------------------

    @Override public String listDevices() { return doList(); }
    @Override public String start(String cfg) { return doStart(cfg); }
    @Override public void stop() { doStop(); }
    @Override public String status() { return running ? lastStatus : ""; }
    @Override public boolean alive() { return running && proc != null && proc.isAlive(); }
    @Override public String selfTest(String kind) { return doSelfTest(kind); }
    @Override public String version() { return "padgyrod 1.0 (svc " + NATIVE_TAG + ")"; }
    @Override public String logs(int maxLines) { return dumpLogs(maxLines); }

    @Override public void feedGyro(long tsNs, float gx, float gy, float gz,
                                   float ax, float ay, float az) {
        ByteBuffer b = ByteBuffer.allocate(40).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(FRAME_MAGIC);
        b.putShort((short) 1);
        b.putShort((short) 32);
        b.putLong(tsNs);
        b.putFloat(gx); b.putFloat(gy); b.putFloat(gz);
        b.putFloat(ax); b.putFloat(ay); b.putFloat(az);
        writeBytes(b.array());
    }

    @Override public void command(String cmd) {
        byte[] p = cmd.getBytes(StandardCharsets.UTF_8);
        ByteBuffer b = ByteBuffer.allocate(8 + p.length).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(FRAME_MAGIC);
        b.putShort((short) 2);
        b.putShort((short) p.length);
        b.put(p);
        writeBytes(b.array());
    }

    /** Shizuku 用 16777115 通知服务销毁，必须自己退出，进程不会被自动杀掉 */
    @Override public boolean onTransact(int code, Parcel data, Parcel reply, int flags)
            throws RemoteException {
        if (code == DESTROY_CODE) {
            addLog("destroy requested, exiting");
            doStop();
            System.exit(0);
            return true;
        }
        return super.onTransact(code, data, reply, flags);
    }

    // ------------------------- 日志 -------------------------

    private void addLog(String s) {
        synchronized (logLock) {
            logRing.addLast(s);
            while (logRing.size() > 400) logRing.removeFirst();
        }
        Log.i(TAG, s);
    }

    private String dumpLogs(int max) {
        StringBuilder sb = new StringBuilder();
        synchronized (logLock) {
            int skip = Math.max(0, logRing.size() - max);
            int i = 0;
            for (String s : logRing) {
                if (i++ < skip) continue;
                sb.append(s).append('\n');
            }
        }
        if (lastError != null && !lastError.isEmpty()) sb.append("ERR ").append(lastError).append('\n');
        return sb.toString();
    }

    private void writeBytes(byte[] data) {
        synchronized (writeLock) {
            if (!running || stdin == null) return;
            try {
                stdin.write(data);
                stdin.flush();
            } catch (IOException e) {
                lastError = "feed failed: " + e.getMessage();
            }
        }
    }

    // ------------------------- 进程 -------------------------

    private String findApk() {
        if (ctx != null) {
            try {
                ApplicationInfo ai = ctx.getApplicationInfo();
                if (ai != null && ai.sourceDir != null && new File(ai.sourceDir).exists())
                    return ai.sourceDir;
            } catch (Throwable t) {
                addLog("ctx.getApplicationInfo failed: " + t);
            }
        }
        try {
            String cp = System.getProperty("java.class.path");
            if (cp != null) {
                for (String p : cp.split(":")) {
                    if (p.endsWith(".apk") && new File(p).exists()) return p;
                }
            }
        } catch (Throwable ignored) { }
        try {
            java.security.CodeSource cs = PadGyroUserService.class
                    .getProtectionDomain().getCodeSource();
            if (cs != null && cs.getLocation() != null) {
                String p = cs.getLocation().getPath();
                if (p.startsWith("file:")) p = p.substring(5);
                int bang = p.indexOf('!');
                if (bang > 0) p = p.substring(0, bang);
                if (p.endsWith(".apk") && new File(p).exists()) return p;
            }
        } catch (Throwable ignored) { }
        return null;
    }

    private String prepareBinary() throws IOException {
        File dir = new File(DIR);
        if (!dir.exists() && !dir.mkdirs()) throw new IOException("无法创建 " + DIR);
        File dst = new File(dir, "padgyrod-" + NATIVE_TAG);

        // 优先用系统解包出来的 native 库
        if (ctx != null) {
            try {
                ApplicationInfo ai = ctx.getApplicationInfo();
                if (ai != null && ai.nativeLibraryDir != null) {
                    File src = new File(ai.nativeLibraryDir, "libpadgyrod.so");
                    if (src.exists() && (needCopy(src, dst))) {
                        copyFile(src, dst);
                    }
                }
            } catch (Throwable t) {
                addLog("nativeLibraryDir path failed: " + t);
            }
        }

        if (!dst.exists() || dst.length() < 4096) {
            String apk = findApk();
            if (apk == null) throw new IOException("找不到 APK 路径（context 与 classpath 都不可用）");
            addLog("extracting native from " + apk);
            try (ZipFile zf = new ZipFile(apk)) {
                ZipEntry e = zf.getEntry("lib/arm64-v8a/libpadgyrod.so");
                if (e == null) e = zf.getEntry("lib/armeabi-v7a/libpadgyrod.so");
                if (e == null) throw new IOException("APK 里没有 libpadgyrod.so");
                try (java.io.InputStream in = zf.getInputStream(e);
                     FileOutputStream out = new FileOutputStream(dst)) {
                    copy(in, out);
                }
            }
        }
        dst.setReadable(true, false);
        dst.setExecutable(true, false);

        /* 清理旧版本二进制，避免 /data/local/tmp/gyropad 越堆越多（每个约 30KB） */
        File[] old = dir.listFiles();
        if (old != null) {
            for (File f : old) {
                String n = f.getName();
                if (n.startsWith("padgyrod-") && !n.equals(dst.getName())) {
                    //noinspection ResultOfMethodCallIgnored
                    f.delete();
                } else if (n.equals("libpadgyrod.apk.so")) {
                    //noinspection ResultOfMethodCallIgnored
                    f.delete();
                }
            }
        }
        return dst.getAbsolutePath();
    }

    private static boolean needCopy(File src, File dst) {
        return !dst.exists() || dst.length() != src.length();
    }

    private static void copyFile(File src, File dst) throws IOException {
        try (FileInputStream in = new FileInputStream(src);
             FileOutputStream out = new FileOutputStream(dst)) {
            copy(in, out);
        }
    }

    private static void copy(java.io.InputStream in, java.io.OutputStream out) throws IOException {
        byte[] buf = new byte[65536];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
    }

    private String runCapture(String bin, String... args) {
        try {
            java.util.List<String> cmd = new java.util.ArrayList<>();
            cmd.add(bin);
            for (String a : args) cmd.add(a);
            Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
            StringBuilder sb = new StringBuilder();
            Thread t = new Thread(() -> {
                try (BufferedReader r = new BufferedReader(
                        new InputStreamReader(p.getInputStream()))) {
                    String line;
                    while ((line = r.readLine()) != null) sb.append(line).append('\n');
                } catch (IOException ignored) { }
            });
            t.setDaemon(true);
            t.start();
            boolean done = p.waitFor(15, java.util.concurrent.TimeUnit.SECONDS);
            if (!done) p.destroy();
            t.join(600);
            sb.append("exit=").append(done ? p.exitValue() : -1).append('\n');
            return sb.toString();
        } catch (Exception e) {
            return "run failed: " + e;
        }
    }

    private String doList() {
        try {
            return runCapture(prepareBinary(), "--list");
        } catch (Exception e) {
            lastError = "list failed: " + e;
            addLog(lastError);
            return "{\"error\":\"" + e.getMessage() + "\"}";
        }
    }

    private String doSelfTest(String kind) {
        try {
            return runCapture(prepareBinary(), "--diag",
                    kind == null ? "generic" : kind);
        } catch (Exception e) {
            return "selfTest failed: " + e;
        }
    }

    private String doStart(String cfg) {
        doStop();
        lastError = "";
        try {
            String bin = prepareBinary();
            File dir = new File(DIR);
            File conf = new File(dir, "config.conf");
            try (FileOutputStream out = new FileOutputStream(conf)) {
                out.write(cfg.getBytes(StandardCharsets.UTF_8));
            }
            conf.setReadable(true, false);

            proc = new ProcessBuilder(bin, "--run", conf.getAbsolutePath())
                    .directory(dir)
                    .redirectErrorStream(true)
                    .start();
            stdin = proc.getOutputStream();
            running = true;
            addLog("started padgyrod: " + bin + " uid=" + android.os.Process.myUid());

            Thread t = new Thread(this::pumpOutput, "padgyrod-reader");
            t.setDaemon(true);
            t.start();
            return "";
        } catch (Exception e) {
            running = false;
            stdin = null;
            lastError = "start failed: " + e;
            addLog(lastError);
            return lastError;
        }
    }

    private void pumpOutput() {
        Process p = proc;
        try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
            String line;
            while ((line = r.readLine()) != null) {
                if (line.startsWith("STATUS ")) {
                    lastStatus = line.substring(7);
                } else if (line.startsWith("LOG ")) {
                    addLog(line.substring(4));
                } else if (line.startsWith("CAL ")) {
                    addLog("校准完成 " + line);
                } else if (!line.isEmpty()) {
                    if (line.startsWith("ERROR")) lastError = line;
                    addLog(line);
                }
            }
        } catch (IOException ignored) {
        } finally {
            synchronized (writeLock) {
                running = false;
                stdin = null;
            }
            int code = -1;
            try { code = p.exitValue(); } catch (IllegalThreadStateException ignored) { }
            addLog("padgyrod exited, code=" + code);
            if (code != 0) lastError = "padgyrod exited with code " + code;
        }
    }

    private void doStop() {
        synchronized (writeLock) {
            running = false;
            if (stdin != null) {
                try { stdin.close(); } catch (IOException ignored) { }
                stdin = null;
            }
        }
        if (proc != null) {
            Process old = proc;
            proc = null;
            try { old.destroy(); } catch (Exception ignored) { }
            // 等旧进程真正退出再返回，否则新的 padgyrod 抢 EVIOCGRAB 会失败
            try { old.waitFor(700, java.util.concurrent.TimeUnit.MILLISECONDS); }
            catch (Exception ignored) { }
            addLog("stopped");
        }
        lastStatus = "";
    }
}
