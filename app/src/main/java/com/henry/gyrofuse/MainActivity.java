package com.henry.gyrofuse;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.method.LinkMovementMethod;
import android.text.style.ClickableSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.UnderlineSpan;
import android.view.KeyEvent;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;


public class MainActivity extends Activity implements ShizukuHelper.Listener {

    private static final int[] KIND_ORDER = {
            Config.KIND_SWITCH, Config.KIND_DS4, Config.KIND_GENERIC
    };

    private static final int[] TAB_IDS = {
            R.id.tabStatus, R.id.tabPad, R.id.tabGyro, R.id.tabCurve, R.id.tabAxis, R.id.tabDiag
    };
    private static final int[] PAGE_IDS = {
            R.id.pageStatus, R.id.pagePad, R.id.pageGyro, R.id.pageCurve, R.id.pageAxis, R.id.pageDiag
    };

    private static final String BI_LINK_URL = "https://space.bilibili.com/17908878";
    private static final String BI_LINK_PLACEHOLDER = "[[BILIBILI]]";

    private Config config;
    private final ExecutorService bg = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private boolean bindingUi = false;

    private TextView tvShizuku, tvPadState, tvLive, tvKindHint, tvOutHint, tvHint, tvLog;
    private TextView tvSens, tvSensX, tvSensY, tvRate, tvDead, tvSmooth, tvMinOut, tvCurveHint;
    private Spinner spCurve;
    private CurveView curveView;
    private Button btnToggle;
    private Spinner spKind, spMode, spOut, spYaw, spPitch, spPad;
    private CheckBox cbInvX, cbInvY, cbSwap, cbOverride, cbGrab;

    private TextView[] tabs;
    private int currentTab = 0;
    private long lastDirKey = -10000;
    private int lastDirDevice = -1;
    private long lastShoulderKey = -10000;

    private final Map<Integer, OnSeek> sliderHandlers = new HashMap<>();

    private final List<String> padNames = new ArrayList<>();
    private final List<String> padPaths = new ArrayList<>();
    private ArrayAdapter<String> padAdapter;

    private final Runnable poller = new Runnable() {
        @Override public void run() {
            refreshStatus();
            ui.postDelayed(this, 500);
        }
    };

    private final Runnable applyRunnable = this::applyConfig;

    @Override protected void attachBaseContext(Context base) {
        super.attachBaseContext(Lang.wrap(base));
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        config = Config.load(this);
        ThemeManager.apply(this);
        applyOrientation();
        setContentView(R.layout.activity_main);
        applyLandscapeInsets();
        ShizukuHelper.init(this);
        bindViews();
        curveView.setColors(ThemeManager.color(this, R.attr.gpStroke),
                ThemeManager.color(this, R.attr.gpStroke),
                ThemeManager.accentColor(this),
                ThemeManager.textDim(this));
        setupSpinners();
        setupTabs();
        loadConfigToUi();
        wireEvents();
        ShizukuHelper.addListener(this);

        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 11);
        }
    }

    @Override protected void onResume() {
        super.onResume();
        ShizukuHelper.init(this);
        ShizukuHelper.addListener(this);
        ShizukuHelper.ensureBound(this);
        ui.post(poller);
        refreshDevices(false);
    }

    @Override protected void onPause() {
        super.onPause();
        ui.removeCallbacks(poller);
    }

    @Override protected void onDestroy() {
        ShizukuHelper.removeListener(this);
        super.onDestroy();
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        // 设置弹窗里改了「交换 A/B」「长按 Home」后，回到界面时同步一下
        if (hasFocus && config != null) {
            Config fresh = Config.load(this);
            config.swapAB = fresh.swapAB;
            config.homeAction = fresh.homeAction;
        }
    }

    // ------------------------------------------------------------

    private void bindViews() {
        tvShizuku = findViewById(R.id.tvShizuku);
        tvPadState = findViewById(R.id.tvPadState);
        tvLive = findViewById(R.id.tvLive);
        tvKindHint = findViewById(R.id.tvKindHint);
        tvOutHint = findViewById(R.id.tvOutHint);
        tvHint = findViewById(R.id.tvHint);
        tvLog = findViewById(R.id.tvLog);
        btnToggle = findViewById(R.id.btnToggle);
        spKind = findViewById(R.id.spKind);
        spMode = findViewById(R.id.spMode);
        spOut = findViewById(R.id.spOut);
        spYaw = findViewById(R.id.spYaw);
        spPitch = findViewById(R.id.spPitch);
        spPad = findViewById(R.id.spPad);
        cbInvX = findViewById(R.id.cbInvX);
        cbInvY = findViewById(R.id.cbInvY);
        cbSwap = findViewById(R.id.cbSwap);
        cbOverride = findViewById(R.id.cbOverride);
        cbGrab = findViewById(R.id.cbGrab);
        tvSens = findViewById(R.id.tvSens);
        tvSensX = findViewById(R.id.tvSensX);
        tvSensY = findViewById(R.id.tvSensY);
        tvCurveHint = findViewById(R.id.tvCurveHint);
        spCurve = findViewById(R.id.spCurve);
        curveView = findViewById(R.id.curveView);
        tvRate = findViewById(R.id.tvRate);
        tvDead = findViewById(R.id.tvDead);
        tvSmooth = findViewById(R.id.tvSmooth);
        tvMinOut = findViewById(R.id.tvMinOut);
    }

    private void setupSpinners() {
        spKind.setAdapter(adapter(R.array.pad_kinds));
        spMode.setAdapter(adapter(R.array.gyro_modes));
        spOut.setAdapter(adapter(R.array.gyro_outputs));
        spYaw.setAdapter(adapter(R.array.axis_names));
        spPitch.setAdapter(adapter(R.array.axis_names));
        spCurve.setAdapter(adapter(R.array.curve_presets));

        padAdapter = new ArrayAdapter<>(this, R.layout.spinner_item,
                new ArrayList<>(padNames));
        padAdapter.setDropDownViewResource(R.layout.spinner_dropdown_item);
        spPad.setAdapter(padAdapter);

        // 下拉菜单改走自定义单选对话框：十字键只移动焦点，A（点击）确认，B 取消。
        // 系统 Spinner 弹层在触摸模式下按方向键会直接选中，见 Ui.showChoice 的说明。
        Ui.bindChoice(this, spKind, getString(R.string.label_pad_kind));
        Ui.bindChoice(this, spMode, getString(R.string.label_trigger));
        Ui.bindChoice(this, spOut, getString(R.string.label_target));
        Ui.bindChoice(this, spYaw, getString(R.string.label_yaw));
        Ui.bindChoice(this, spPitch, getString(R.string.label_pitch));
        Ui.bindChoice(this, spCurve, getString(R.string.label_preset));
        Ui.bindChoice(this, spPad, getString(R.string.label_phys_pad));
    }

    private ArrayAdapter<String> adapter(int arrayRes) {
        ArrayAdapter<String> a = new ArrayAdapter<>(this, R.layout.spinner_item,
                getResources().getStringArray(arrayRes));
        a.setDropDownViewResource(R.layout.spinner_dropdown_item);
        return a;
    }

    private void loadConfigToUi() {
        bindingUi = true;
        int kindIdx = 0;
        for (int i = 0; i < KIND_ORDER.length; i++)
            if (KIND_ORDER[i] == config.kind) kindIdx = i;
        spKind.setSelection(kindIdx);
        spMode.setSelection(config.gyroMode);
        spOut.setSelection(config.gyroOut);
        spYaw.setSelection(config.yawAxis);
        spPitch.setSelection(config.pitchAxis);
        spCurve.setSelection(config.curveMode);
        curveView.setPoints(config.curvePoints);
        curveView.setEditable(config.curveMode == 3);

        ((SeekBar) findViewById(R.id.sbSens)).setProgress(Math.max(0, Math.round(config.sens * 100) - 20));
        ((SeekBar) findViewById(R.id.sbSensX)).setProgress(Math.round(config.sensX * 100));
        ((SeekBar) findViewById(R.id.sbSensY)).setProgress(Math.round(config.sensY * 100));
        ((SeekBar) findViewById(R.id.sbRate)).setProgress(Math.round(config.maxRate) - 100);
        ((SeekBar) findViewById(R.id.sbDead)).setProgress(Math.round(config.deadzone * 1000));
        ((SeekBar) findViewById(R.id.sbSmooth)).setProgress(Math.round(config.smooth * 100));
        ((SeekBar) findViewById(R.id.sbMinOut)).setProgress(Math.round(config.minOut * 100));

        cbInvX.setChecked(config.invertX);
        cbInvY.setChecked(config.invertY);
        cbSwap.setChecked(config.swapXY);
        cbOverride.setChecked(config.override);
        cbGrab.setChecked(config.grab);
        bindingUi = false;
        updateValueLabels();
        updateHints();
        updateCurveHint();
    }

    private void wireEvents() {
        btnToggle.setOnClickListener(v -> {
            if (PadGyroForegroundService.wantRunning) {
                PadGyroForegroundService.wantRunning = false;
                PadGyroForegroundService.stop(this);
                ui.postDelayed(this::refreshStatus, 250);
            } else {
                if (!ShizukuHelper.hasPermission()) {
                    promptShizuku();
                    return;
                }
                config.save(this);
                PadGyroForegroundService.wantRunning = true;
                PadGyroForegroundService.start(this);
                ShizukuHelper.ensureBound(this);
                Toast.makeText(this, R.string.toast_starting, Toast.LENGTH_SHORT).show();
            }
            ui.postDelayed(this::refreshStatus, 600);
        });

        findViewById(R.id.btnShizuku).setOnClickListener(v -> promptShizuku());

        findViewById(R.id.btnBattery).setOnClickListener(v -> {
            try {
                Intent i = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                        Uri.parse("package:" + getPackageName()));
                startActivity(i);
            } catch (Exception e) {
                try {
                    startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
                } catch (Exception ignored) { }
            }
        });

        findViewById(R.id.btnRefresh).setOnClickListener(v -> refreshDevices(true));
        findViewById(R.id.btnOrient).setOnClickListener(v -> showOrientationDialog());

        spKind.setOnItemSelectedListener(new SimpleItemSelected() {
            @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                if (bindingUi) return;
                config.kind = KIND_ORDER[pos];
                scheduleApply();
                updateHints();
            }
        });
        spMode.setOnItemSelectedListener(new SimpleItemSelected() {
            @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                if (bindingUi) return;
                config.gyroMode = pos;
                scheduleApply();
            }
        });
        spOut.setOnItemSelectedListener(new SimpleItemSelected() {
            @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                if (bindingUi) return;
                config.gyroOut = pos;
                scheduleApply();
                updateHints();
            }
        });
        spCurve.setOnItemSelectedListener(new SimpleItemSelected() {
            @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                if (bindingUi) return;
                config.curveMode = pos;
                boolean custom = pos == 3;
                curveView.setEditable(custom);
                if (custom) config.curvePoints = curveView.getPoints();
                updateCurveHint();
                scheduleApply();
            }
        });
        curveView.setListener(points -> {
            if (config.curveMode != 3) return;
            config.curvePoints = points;
            scheduleApply();
        });
        spYaw.setOnItemSelectedListener(new SimpleItemSelected() {
            @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                if (bindingUi) return;
                config.yawAxis = pos;
                scheduleApply();
            }
        });
        spPitch.setOnItemSelectedListener(new SimpleItemSelected() {
            @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                if (bindingUi) return;
                config.pitchAxis = pos;
                scheduleApply();
            }
        });
        spPad.setOnItemSelectedListener(new SimpleItemSelected() {
            @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                if (bindingUi) return;
                if (pos >= 0 && pos < padPaths.size()) config.padPath = padPaths.get(pos);
                scheduleApply();
            }
        });

        seek(R.id.sbSens, (p) -> {
            config.sens = (p + 20) / 100f;
            tvSens.setText(String.format("×%.2f", config.sens));
            scheduleApply();
        });
        seek(R.id.sbSensX, (p) -> {
            config.sensX = p / 100f;
            tvSensX.setText(String.format("×%.2f", config.sensX));
            scheduleApply();
        });
        seek(R.id.sbSensY, (p) -> {
            config.sensY = p / 100f;
            tvSensY.setText(String.format("×%.2f", config.sensY));
            scheduleApply();
        });
        seek(R.id.sbRate, (p) -> {
            config.maxRate = 100 + p;
            tvRate.setText(String.format("%d °/s", (int) config.maxRate));
            scheduleApply();
        });
        seek(R.id.sbDead, (p) -> {
            config.deadzone = p / 1000f;
            tvDead.setText(String.format("%.2f", config.deadzone));
            scheduleApply();
        });
        seek(R.id.sbSmooth, (p) -> {
            config.smooth = p / 100f;
            tvSmooth.setText(String.format("%.2f", config.smooth));
            scheduleApply();
        });
        seek(R.id.sbMinOut, (p) -> {
            config.minOut = p / 100f;
            tvMinOut.setText(config.minOut <= 0.001f
                    ? getString(R.string.min_out_off) : String.format("%.2f", config.minOut));
            scheduleApply();
        });

        // 滑块两侧的 - / + 按钮：每次 ±0.01（死区 0.01，满摇杆角速度 ±1°/s）
        step(R.id.btnSensMinus, R.id.sbSens, -1);
        step(R.id.btnSensPlus, R.id.sbSens, +1);
        step(R.id.btnSensXMinus, R.id.sbSensX, -1);
        step(R.id.btnSensXPlus, R.id.sbSensX, +1);
        step(R.id.btnSensYMinus, R.id.sbSensY, -1);
        step(R.id.btnSensYPlus, R.id.sbSensY, +1);
        step(R.id.btnRateMinus, R.id.sbRate, -1);
        step(R.id.btnRatePlus, R.id.sbRate, +1);
        step(R.id.btnDeadMinus, R.id.sbDead, -10);
        step(R.id.btnDeadPlus, R.id.sbDead, +10);
        step(R.id.btnSmoothMinus, R.id.sbSmooth, -1);
        step(R.id.btnSmoothPlus, R.id.sbSmooth, +1);
        step(R.id.btnMinOutMinus, R.id.sbMinOut, -1);
        step(R.id.btnMinOutPlus, R.id.sbMinOut, +1);

        cbInvX.setOnCheckedChangeListener((v, c) -> { if (!bindingUi) { config.invertX = c; scheduleApply(); } });
        cbInvY.setOnCheckedChangeListener((v, c) -> { if (!bindingUi) { config.invertY = c; scheduleApply(); } });
        cbSwap.setOnCheckedChangeListener((v, c) -> { if (!bindingUi) { config.swapXY = c; scheduleApply(); } });
        cbOverride.setOnCheckedChangeListener((v, c) -> { if (!bindingUi) { config.override = c; scheduleApply(); } });
        cbGrab.setOnCheckedChangeListener((v, c) -> {
            if (bindingUi) return;
            config.grab = c;
            config.save(this);
            if (PadGyroForegroundService.padStarted) {
                Toast.makeText(this, R.string.toast_restart_for_grab, Toast.LENGTH_SHORT).show();
                PadGyroForegroundService.reload(this);
            }
        });

        findViewById(R.id.btnCal).setOnClickListener(v -> {
            if (!PadGyroForegroundService.padStarted) {
                Toast.makeText(this, R.string.toast_start_first, Toast.LENGTH_SHORT).show();
                return;
            }
            PadGyroForegroundService.sendCommand("calibrate");
            Toast.makeText(this, R.string.toast_calibrating, Toast.LENGTH_SHORT).show();
        });

        findViewById(R.id.btnLogs).setOnClickListener(v -> showLogs());
        findViewById(R.id.btnAbout).setOnClickListener(v -> showAbout());
        findViewById(R.id.btnSettings).setOnClickListener(v -> SettingsDialog.show(this));
        findViewById(R.id.btnSelfTest).setOnClickListener(v -> runSelfTest());
        findViewById(R.id.btnGyroReset).setOnClickListener(v -> confirmGyroReset());
    }

    /** 体感区块底部的“恢复默认体感设置”：先确认，再只重置体感参数 */
    private void confirmGyroReset() {
        AlertDialog d = Ui.builder(this)
                .setTitle(R.string.dialog_gyro_reset_title)
                .setMessage(R.string.dialog_gyro_reset_message)
                .setPositiveButton(R.string.btn_yes, (dd, w) -> applyGyroDefaults())
                .setNegativeButton(R.string.btn_cancel, null)
                .create();
        d.show();
        Ui.styleDialog(this, d);
    }

    private void applyGyroDefaults() {
        config.sens = 1.0f;
        config.sensX = 1.0f;
        config.sensY = 1.0f;
        config.maxRate = 110f;
        config.deadzone = 0.01f;
        config.smooth = 0.05f;
        config.minOut = 0f;

        bindingUi = true;
        ((SeekBar) findViewById(R.id.sbSens)).setProgress(Math.max(0, Math.round(config.sens * 100) - 20));
        ((SeekBar) findViewById(R.id.sbSensX)).setProgress(Math.round(config.sensX * 100));
        ((SeekBar) findViewById(R.id.sbSensY)).setProgress(Math.round(config.sensY * 100));
        ((SeekBar) findViewById(R.id.sbRate)).setProgress(Math.round(config.maxRate) - 100);
        ((SeekBar) findViewById(R.id.sbDead)).setProgress(Math.round(config.deadzone * 1000));
        ((SeekBar) findViewById(R.id.sbSmooth)).setProgress(Math.round(config.smooth * 100));
        ((SeekBar) findViewById(R.id.sbMinOut)).setProgress(Math.round(config.minOut * 100));
        bindingUi = false;

        updateValueLabels();
        scheduleApply();
        Toast.makeText(this, R.string.toast_gyro_reset, Toast.LENGTH_SHORT).show();
    }

    private interface OnSeek { void onProgress(int p); }

    private void seek(int id, OnSeek cb) {
        sliderHandlers.put(id, cb);
        SeekBar sb = findViewById(id);
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                if (!fromUser) return;
                cb.onProgress(p);
            }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) { }
        });
    }

    private void step(int buttonId, int seekId, int delta) {
        View b = findViewById(buttonId);
        if (b == null) return;
        b.setOnClickListener(v -> {
            SeekBar sb = findViewById(seekId);
            int p = sb.getProgress() + delta;
            if (p < 0) p = 0;
            if (p > sb.getMax()) p = sb.getMax();
            sb.setProgress(p);
            OnSeek h = sliderHandlers.get(seekId);
            if (h != null) h.onProgress(p);
        });
    }

    private void updateValueLabels() {
        tvSens.setText(String.format("×%.2f", config.sens));
        tvSensX.setText(String.format("×%.2f", config.sensX));
        tvSensY.setText(String.format("×%.2f", config.sensY));
        tvRate.setText(String.format("%d °/s", (int) config.maxRate));
        tvDead.setText(String.format("%.2f", config.deadzone));
        tvSmooth.setText(String.format("%.2f", config.smooth));
        tvMinOut.setText(config.minOut <= 0.001f
                ? getString(R.string.min_out_off) : String.format("%.2f", config.minOut));
    }

    private void updateCurveHint() {
        switch (config.curveMode) {
            case 1: tvCurveHint.setText(R.string.curve_hint_steep); break;
            case 2: tvCurveHint.setText(R.string.curve_hint_soft); break;
            case 3: tvCurveHint.setText(R.string.curve_hint_custom); break;
            default: tvCurveHint.setText(R.string.curve_hint_linear); break;
        }
    }

    // ------------------------------------------------------------
    // 横屏页签 / 手动横屏 / 手柄按键

    private void setupTabs() {
        TextView first = findViewById(TAB_IDS[0]);
        if (first == null) { tabs = null; return; }   // 竖屏没有页签
        tabs = new TextView[TAB_IDS.length];
        for (int i = 0; i < TAB_IDS.length; i++) {
            tabs[i] = findViewById(TAB_IDS[i]);
            final int idx = i;
            tabs[i].setOnClickListener(v -> selectTab(idx));
        }
        selectTab(0);
    }

    private void selectTab(int index) {
        if (tabs == null) return;
        int n = tabs.length;
        index = ((index % n) + n) % n;
        currentTab = index;
        float d = getResources().getDisplayMetrics().density;
        int accent = ThemeManager.accentColor(this);
        int onAccent = ThemeManager.color(this, R.attr.gpOnAccent);
        int dim = ThemeManager.textDim(this);
        for (int i = 0; i < n; i++) {
            View page = findViewById(PAGE_IDS[i]);
            if (page != null) page.setVisibility(i == index ? View.VISIBLE : View.GONE);
            TextView t = tabs[i];
            if (i == index) {
                GradientDrawable g = new GradientDrawable();
                g.setColor(accent);
                g.setCornerRadius(18 * d);
                t.setBackground(g);
                t.setTextColor(onAccent);
            } else {
                t.setBackgroundColor(0x00000000);
                t.setTextColor(dim);
            }
        }
    }

    private void showOrientationDialog() {
        final String[] items = getResources().getStringArray(R.array.orientation_options);
        final int[] values = {1, 2, 0};   // Config.orientation: 0=跟随系统 1=充电口在右 2=充电口在左
        int current = 0;
        for (int i = 0; i < values.length; i++)
            if (values[i] == config.orientation) current = i;
        // 用自己的列表对话框：浅色/深色下文字和选中高亮都可靠，触摸单击即选、手柄 A 确认
        Ui.showList(this, getString(R.string.orient_title), items, current, which -> {
            config.orientation = values[which];
            config.save(this);
            applyOrientation();
        });
    }

    /**
     * 横屏左右留白：基础 28dp 之上叠加系统栏/刘海安全边距，并强制左右取同一个值。
     * 横屏时导航栏通常只在一侧，如果交给 fitsSystemWindows 自动处理，
     * 会出现一侧贴边、另一侧很宽的不对称观感。
     */
    private void applyLandscapeInsets() {
        final View root = findViewById(R.id.rootLand);
        if (root == null) return;   // 竖屏布局没有这个容器
        final float dens = getResources().getDisplayMetrics().density;
        final int baseH = Math.round(28 * dens);
        final int baseV = Math.round(10 * dens);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            int l = insets.getSystemWindowInsetLeft();
            int r = insets.getSystemWindowInsetRight();
            int t = insets.getSystemWindowInsetTop();
            int b = insets.getSystemWindowInsetBottom();
            if (Build.VERSION.SDK_INT >= 28) {
                android.view.DisplayCutout cut = insets.getDisplayCutout();
                if (cut != null) {
                    l = Math.max(l, cut.getSafeInsetLeft());
                    r = Math.max(r, cut.getSafeInsetRight());
                    t = Math.max(t, cut.getSafeInsetTop());
                    b = Math.max(b, cut.getSafeInsetBottom());
                }
            }
            int side = Math.max(l, r);   // 左右同值，保证对称
            v.setPadding(baseH + side, baseV + t, baseH + side, baseV + b);
            return insets;
        });
        root.requestApplyInsets();
    }

    private void applyOrientation() {
        switch (config.orientation) {
            case 1:
                setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
                break;
            case 2:
                setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE);
                break;
            default:
                setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
                break;
        }
    }

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        if (handleTabKey(e)) return true;
        if (handleDirKey(e)) return true;
        // 方向键之后极短时间内、来自另一个设备的“幽灵确认”直接吃掉
        if (isConfirmKey(e.getKeyCode())
                && SystemClock.uptimeMillis() - lastDirKey < 150
                && e.getDeviceId() != lastDirDevice) {
            return true;
        }
        if (handlePadConfirmBack(e)) return true;
        return super.dispatchKeyEvent(e);
    }

    private boolean isConfirmKey(int code) {
        return code == KeyEvent.KEYCODE_BUTTON_A
                || code == KeyEvent.KEYCODE_BUTTON_B
                || code == KeyEvent.KEYCODE_DPAD_CENTER
                || code == KeyEvent.KEYCODE_ENTER;
    }

    /**
     * GyroFuse 界面里的 A/B：默认 A=确认（点击当前焦点控件）、B=返回；
     * 设置里勾选交换后，A=返回、B=确认。只作用于本界面，不影响游戏里的虚拟手柄。
     */
    private boolean handlePadConfirmBack(KeyEvent e) {
        if (config == null) return false;
        int kc = e.getKeyCode();
        boolean aOrB = kc == KeyEvent.KEYCODE_BUTTON_A || kc == KeyEvent.KEYCODE_BUTTON_B;
        boolean center = kc == KeyEvent.KEYCODE_DPAD_CENTER || kc == KeyEvent.KEYCODE_ENTER;
        if (!aOrB && !center) return false;

        if (e.getAction() != KeyEvent.ACTION_DOWN) return true;   // 抬起事件也吞掉
        if (e.getRepeatCount() > 0) return true;

        boolean swapped = config.swapAB;
        boolean back = aOrB && (swapped
                ? kc == KeyEvent.KEYCODE_BUTTON_A
                : kc == KeyEvent.KEYCODE_BUTTON_B);
        if (back) {
            onBackPressed();
            return true;
        }
        // 确认：点击当前获得焦点的控件；Spinner 则打开自定义单选对话框
        View focus = getWindow().getDecorView().findFocus();
        Ui.performConfirm(this, focus);
        return true;
    }

    /** 方向键保持系统默认的焦点/滑块操作，只记录时间与来源设备 */
    private boolean handleDirKey(KeyEvent e) {
        int code = e.getKeyCode();
        boolean dir = code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN
                || code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT;
        if (!dir) return false;
        lastDirKey = SystemClock.uptimeMillis();
        lastDirDevice = e.getDeviceId();
        return false;
    }

    private boolean handleTabKey(KeyEvent e) {
        if (tabs == null) return false;
        int code = e.getKeyCode();
        if (code != KeyEvent.KEYCODE_BUTTON_L1 && code != KeyEvent.KEYCODE_BUTTON_R1) return false;
        if (e.getAction() != KeyEvent.ACTION_DOWN) return true;
        // 独占失败时 App 可能同时收到物理手柄和虚拟手柄的同一按键，这里去重
        long now = SystemClock.uptimeMillis();
        if (now - lastShoulderKey < 250) return true;
        lastShoulderKey = now;
        if (e.getRepeatCount() == 0) {
            selectTab(currentTab + (code == KeyEvent.KEYCODE_BUTTON_R1 ? 1 : -1));
        }
        return true;
    }

    // ------------------------------------------------------------

    private void showAbout() {
        String name = getString(R.string.app_name);
        final CharSequence content = buildAboutText();
        AlertDialog d = Ui.builder(this)
                .setTitle(getString(R.string.about_title, name))
                .setMessage(content)
                .setNegativeButton(R.string.btn_license, (x, w) -> showLicense())
                .setNeutralButton(R.string.btn_copy_all,
                        (x, w) -> copyToClipboard(getString(R.string.about_title, name), content.toString()))
                .setPositiveButton(R.string.btn_close, null)
                .create();
        d.show();
        Ui.styleDialog(this, d);
        // B 站地址是 ClickableSpan（点击复制），需要给正文开启 LinkMovementMethod；
        // 同时关掉正文焦点，避免手柄方向键落到正文上、抢走按钮焦点。
        TextView msg = d.findViewById(android.R.id.message);
        if (msg != null) {
            msg.setMovementMethod(LinkMovementMethod.getInstance());
            msg.setHighlightColor(Color.TRANSPARENT);
            msg.setFocusable(false);
            msg.setFocusableInTouchMode(false);
        }
    }

    /** 关于页正文：作者下一行的 B 站地址做成蓝色下划线的可点击链接，点击复制到剪贴板 */
    SpannableStringBuilder buildAboutText() {
        String raw = getString(R.string.about_text,
                getString(R.string.app_name), BuildInfo.VERSION);
        SpannableStringBuilder sb = new SpannableStringBuilder(raw);
        int ph = raw.indexOf(BI_LINK_PLACEHOLDER);
        if (ph < 0) return sb;
        String label = getString(R.string.about_bilibili_label);
        int urlStart = ph + label.length();
        int urlEnd = urlStart + BI_LINK_URL.length();
        sb.replace(ph, ph + BI_LINK_PLACEHOLDER.length(), label + BI_LINK_URL);

        final int blue = ThemeManager.isDark(this) ? 0xFF64B5F6 : 0xFF1565C0;
        sb.setSpan(new ForegroundColorSpan(blue), urlStart, urlEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sb.setSpan(new UnderlineSpan(), urlStart, urlEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sb.setSpan(new ClickableSpan() {
            @Override public void onClick(View widget) {
                copyToClipboard("Bilibili", BI_LINK_URL);
            }

            @Override public void updateDrawState(TextPaint ds) {
                ds.setColor(blue);
                ds.setUnderlineText(true);
            }
        }, urlStart, urlEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return sb;
    }

    private void showLicense() {
        String text;
        try (InputStream in = getAssets().open("legal.txt")) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            text = out.toString("UTF-8");
        } catch (Exception e) {
            text = getString(R.string.license_load_failed, String.valueOf(e));
        }
        showTextDialog(getString(R.string.dialog_license_title), text);
    }

    private void copyToClipboard(String label, String text) {
        ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (cm == null) return;
        cm.setPrimaryClip(ClipData.newPlainText(label, text));
        Toast.makeText(this, R.string.toast_copied, Toast.LENGTH_SHORT).show();
    }

    private void showTextDialog(String title, String text) {
        AlertDialog d = Ui.builder(this)
                .setTitle(title)
                .setMessage(text)
                .setPositiveButton(R.string.btn_close, null)
                .setNeutralButton(R.string.btn_copy_all,
                        (x, w) -> copyToClipboard(title, text))
                .create();
        d.show();
        Ui.styleDialog(this, d);
    }

    private void updateHints() {
        switch (config.kind) {
            case Config.KIND_DS4:
                tvKindHint.setText(R.string.kind_hint_ds4);
                break;
            case Config.KIND_GENERIC:
                tvKindHint.setText(R.string.kind_hint_generic);
                break;
            default:
                tvKindHint.setText(R.string.kind_hint_switch);
                break;
        }
        switch (config.gyroOut) {
            case Config.OUT_NATIVE:
                tvOutHint.setText(R.string.out_hint_native);
                break;
            case Config.OUT_BOTH:
                tvOutHint.setText(R.string.out_hint_both);
                break;
            default:
                tvOutHint.setText(R.string.out_hint_stick);
                break;
        }
    }

    // ------------------------------------------------------------

    private void scheduleApply() {
        config.save(this);
        ui.removeCallbacks(applyRunnable);
        ui.postDelayed(applyRunnable, 300);
    }

    private void applyConfig() {
        if (PadGyroForegroundService.wantRunning) {
            PadGyroForegroundService.reload(this);
        }
    }

    // ------------------------------------------------------------

    private void promptShizuku() {
        if (!ShizukuHelper.isBinderAlive()) {
            AlertDialog d = Ui.builder(this)
                    .setTitle(R.string.dialog_shizuku_title)
                    .setMessage(R.string.dialog_shizuku_message)
                    .setPositiveButton(R.string.btn_open_shizuku, (dd, w) -> {
                        try {
                            Intent i = getPackageManager().getLaunchIntentForPackage("moe.shizuku.manager");
                            if (i != null) startActivity(i);
                            else throw new Exception();
                        } catch (Exception e) {
                            Toast.makeText(this, R.string.toast_shizuku_missing, Toast.LENGTH_LONG).show();
                        }
                    })
                    .setNeutralButton(R.string.btn_download_shizuku, (dd, w) -> {
                        try {
                            startActivity(new Intent(Intent.ACTION_VIEW,
                                    Uri.parse("https://github.com/RikkaApps/Shizuku/releases")));
                        } catch (Exception ignored) { }
                    })
                    .setNegativeButton(R.string.btn_close, null)
                    .create();
            d.show();
            Ui.styleDialog(this, d);
            return;
        }
        if (!ShizukuHelper.hasPermission()) {
            ShizukuHelper.requestPermission();
            Toast.makeText(this, R.string.toast_allow_in_shizuku, Toast.LENGTH_LONG).show();
            return;
        }
        ShizukuHelper.ensureBound(this);
        Toast.makeText(this, R.string.toast_shizuku_ok, Toast.LENGTH_SHORT).show();
        ui.postDelayed(this::refreshStatus, 800);
    }

    private void runSelfTest() {
        IPadGyroService s = ShizukuHelper.get();
        if (s == null) {
            Toast.makeText(this, R.string.toast_need_shizuku_bound, Toast.LENGTH_SHORT).show();
            ShizukuHelper.ensureBound(this);
            return;
        }
        final String kind = config.kind == Config.KIND_DS4 ? "ds4"
                : config.kind == Config.KIND_SWITCH ? "switch" : "generic";
        Toast.makeText(this, R.string.toast_self_testing, Toast.LENGTH_SHORT).show();
        bg.execute(() -> {
            String out;
            try {
                out = s.selfTest(kind);
            } catch (Throwable t) {
                out = getString(R.string.self_test_failed, String.valueOf(t));
            }
            out = out + "\n" + getString(R.string.diag_section_header) + "\n" + ShizukuHelper.diagText()
                    + "\n" + getString(R.string.diag_config_header) + "\n" + config.toNativeConfig();
            final String text = (out == null || out.isEmpty()) ? getString(R.string.self_test_empty) : out;
            ui.post(() -> showTextDialog(getString(R.string.dialog_self_test_title), text));
        });
    }

    private void showLogs() {
        bg.execute(() -> {
            IPadGyroService s = ShizukuHelper.get();
            String text;
            if (s == null) {
                text = getString(R.string.logs_no_service,
                        ShizukuHelper.stateText(this), ShizukuHelper.diagText());
            } else {
                try {
                    text = s.logs(300);
                } catch (Throwable t) {
                    text = getString(R.string.logs_read_failed, String.valueOf(t));
                }
            }
            final String out = text == null || text.isEmpty() ? getString(R.string.logs_empty) : text;
            ui.post(() -> showTextDialog(getString(R.string.dialog_logs_title), out));
        });
    }

    private void refreshDevices(boolean manual) {
        bg.execute(() -> {
            IPadGyroService s = ShizukuHelper.get();
            if (s == null) {
                if (manual) ui.post(() -> Toast.makeText(this, R.string.toast_need_shizuku, Toast.LENGTH_SHORT).show());
                return;
            }
            List<String> names = new ArrayList<>();
            List<String> paths = new ArrayList<>();
            names.add(getString(R.string.pad_auto));
            paths.add("");
            try {
                String json = s.listDevices();
                if (json != null) {
                    for (String line : json.split("\n")) {
                        line = line.trim();
                        if (!line.startsWith("{")) continue;
                        try {
                            JSONObject o = new JSONObject(line);
                            if (!o.optBoolean("gamepad", false)) continue;
                            String name = o.optString("name", "?");
                            if (name.contains("GyroFuse") || name.contains("GyroPad")) continue;
                            names.add(name + "  " + o.optString("path", ""));
                            paths.add(o.optString("path", ""));
                        } catch (Exception ignored) { }
                    }
                }
            } catch (Throwable t) {
                if (manual) ui.post(() -> Toast.makeText(this,
                        getString(R.string.toast_enum_failed, String.valueOf(t)), Toast.LENGTH_LONG).show());
            }
            ui.post(() -> {
                padNames.clear();
                padNames.addAll(names);
                padPaths.clear();
                padPaths.addAll(paths);
                bindingUi = true;
                padAdapter.clear();
                padAdapter.addAll(padNames);
                padAdapter.notifyDataSetChanged();
                int sel = Math.max(0, padPaths.indexOf(config.padPath));
                spPad.setSelection(sel);
                bindingUi = false;
                if (manual && padNames.size() <= 1)
                    Toast.makeText(this, R.string.toast_no_pad, Toast.LENGTH_LONG).show();
            });
        });
    }

    // ------------------------------------------------------------

    private void refreshStatus() {
        tvShizuku.setText(getString(R.string.status_shizuku_prefix, ShizukuHelper.stateText(this)));

        String[] kindNames = getResources().getStringArray(R.array.kind_names);
        String kindText = kindNames[config.kind == Config.KIND_DS4 ? 1
                : config.kind == Config.KIND_GENERIC ? 2 : 0];

        int grabbed = -1;
        String sj = PadGyroForegroundService.statusJson;
        if (sj != null && !sj.isEmpty()) {
            try { grabbed = new JSONObject(sj).optInt("grabbed", -1); } catch (Exception ignored) { }
        }
        if (PadGyroForegroundService.padStarted) {
            String grabText = !config.grab ? getString(R.string.grab_off)
                    : grabbed == 1 ? getString(R.string.grab_ok)
                    : grabbed == 0 ? getString(R.string.grab_fail)
                    : getString(R.string.grab_unknown);
            tvPadState.setText(getString(R.string.status_pad_running, kindText, grabText));
            if (grabbed == 0) tvHint.setText(R.string.hint_grab_failed);
        } else if (PadGyroForegroundService.wantRunning) {
            tvPadState.setText(R.string.status_pad_starting);
        } else {
            tvPadState.setText(R.string.status_pad_stopped);
        }
        btnToggle.setText(PadGyroForegroundService.wantRunning
                ? R.string.btn_toggle_stop : R.string.btn_toggle_start);

        String json = PadGyroForegroundService.statusJson;
        if (json != null && !json.isEmpty()) {
            try {
                JSONObject o = new JSONObject(json);
                int gyro = o.optInt("gyro", 0);
                double hz = o.optDouble("hz", 0);
                double rx = o.optDouble("rx", 0);
                double ry = o.optDouble("ry", 0);
                int samples = o.optInt("samples", 0);
                double lt = o.optDouble("lt", 0);
                double rt = o.optDouble("rt", 0);
                tvLive.setText(getString(R.string.live_format,
                        getString(gyro == 1 ? R.string.gyro_active : R.string.gyro_idle),
                        lt, rt, hz, rx, ry, samples));
                String err = o.optString("err", "");
                if (!err.isEmpty()) tvHint.setText(getString(R.string.hint_bottom_error, err));
            } catch (Exception ignored) { }
        } else {
            tvLive.setText(R.string.live_empty);
        }

        String err = PadGyroForegroundService.lastError;
        tvHint.setText(err == null || err.isEmpty() ? "" : err);

        IPadGyroService s = ShizukuHelper.get();
        if (s != null) {
            try {
                String l = s.logs(6);
                if (l != null && !l.isEmpty()) tvLog.setText(tail(l, 6));
            } catch (Throwable ignored) { }
        }
    }

    private static String tail(String s, int lines) {
        String[] all = s.split("\n");
        int start = Math.max(0, all.length - lines);
        StringBuilder b = new StringBuilder();
        for (int i = start; i < all.length; i++) {
            if (b.length() > 0) b.append('\n');
            b.append(all[i]);
        }
        return b.toString();
    }

    // ------------------------------------------------------------

    @Override public void onShizukuStateChanged() {
        ShizukuHelper.ensureBound(this);
        ui.post(this::refreshStatus);
        if (ShizukuHelper.isBound() && padNames.size() <= 1) refreshDevices(false);
    }

    private abstract static class SimpleItemSelected implements AdapterView.OnItemSelectedListener {
        @Override public void onNothingSelected(AdapterView<?> parent) { }
    }

}
