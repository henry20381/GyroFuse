package com.henry.gyrofuse;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONException;
import org.json.JSONObject;

/** 所有可调参数，直接序列化成 padgyrod 的 key=value 配置 */
public class Config {
    public static final int KIND_SWITCH = 1;
    public static final int KIND_DS4 = 2;
    public static final int KIND_GENERIC = 0;

    public static final int GYRO_OFF = 0;
    public static final int GYRO_ALWAYS = 1;
    public static final int GYRO_HOLD_L = 2;
    public static final int GYRO_HOLD_R = 3;
    public static final int GYRO_TOGGLE_L = 4;
    public static final int GYRO_TOGGLE_R = 5;

    public static final int OUT_STICK = 0;
    public static final int OUT_NATIVE = 1;
    public static final int OUT_BOTH = 2;

    private static final String PREFS = "gyropad";

    public int kind = KIND_GENERIC;
    public int gyroMode = GYRO_HOLD_L;
    public int gyroOut = OUT_STICK;
    public float sens = 1.0f;
    public float sensX = 1.0f;
    public float sensY = 1.0f;
    /** 0=线性 1=陡峭 2=缓和 3=自定义 */
    public int curveMode = 0;
    public String curvePoints = "0,0;0.25,0.40;0.5,0.65;0.75,0.85;1,1";
    public float maxRate = 110f;
    public float deadzone = 0.01f;
    public float expo = 1.0f;
    public float smooth = 0.05f;
    /** 最小输出（防游戏摇杆死区），0=关闭 */
    public float minOut = 0f;
    public int yawAxis = 3;   // 3 = 自动（按重力判断握持方向）
    public int pitchAxis = 3;
    public boolean invertX = true;
    public boolean invertY = false;
    public boolean swapXY = false;
    public boolean override = false;
    public boolean grab = true;
    public int triggerThresh = 350;
    public String padPath = "";
    /** 手动横屏：0=跟随系统 1=充电口在右 2=充电口在左 */
    public int orientation = 0;
    /** 交换 GyroFuse 界面里手柄的 A/B 键（不影响游戏） */
    public boolean swapAB = false;
    /** 长按手柄 Home 键：0=返回上一个应用 1=打开后台任务 2=无 */
    public int homeAction = 0;

    /** 只迁移仍停留在旧默认值的项，用户调过的保留 */
    private static void migrate(SharedPreferences sp) {
        int ver = sp.getInt("cfgVer", 0);
        if (ver >= 3) return;
        SharedPreferences.Editor e = sp.edit();
        if (ver < 2) {
            if (Math.abs(sp.getFloat("sens", 1.0f) - 1.0f) < 1e-4f) e.putFloat("sens", 2.5f);
            if (sp.getInt("kind", KIND_SWITCH) == KIND_SWITCH) e.putInt("kind", KIND_GENERIC);
            if (sp.getBoolean("override", true)) e.putBoolean("override", false);
            if (!sp.getBoolean("invertX", false)) e.putBoolean("invertX", true);
        }
        if (ver < 3) {
            // 1.2.7：新的体感默认值（与“恢复默认体感设置”按钮一致）
            if (Math.abs(sp.getFloat("sens", 2.5f) - 2.5f) < 1e-4f) e.putFloat("sens", 1.0f);
            if (Math.abs(sp.getFloat("maxRate", 320f) - 320f) < 1e-3f) e.putFloat("maxRate", 110f);
            if (Math.abs(sp.getFloat("deadzone", 0.02f) - 0.02f) < 1e-4f) e.putFloat("deadzone", 0.01f);
            if (Math.abs(sp.getFloat("smooth", 0.25f) - 0.25f) < 1e-4f) e.putFloat("smooth", 0.05f);
        }
        e.putInt("cfgVer", 3).apply();
    }

    public static Config load(Context ctx) {
        SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        migrate(sp);
        Config c = new Config();
        c.kind = sp.getInt("kind", c.kind);
        c.gyroMode = sp.getInt("gyroMode", c.gyroMode);
        c.gyroOut = sp.getInt("gyroOut", c.gyroOut);
        c.sens = sp.getFloat("sens", c.sens);
        c.sensX = sp.getFloat("sensX", c.sensX);
        c.sensY = sp.getFloat("sensY", c.sensY);
        c.curveMode = sp.getInt("curveMode", c.curveMode);
        c.curvePoints = sp.getString("curvePoints", c.curvePoints);
        c.maxRate = sp.getFloat("maxRate", c.maxRate);
        c.deadzone = sp.getFloat("deadzone", c.deadzone);
        c.expo = sp.getFloat("expo", c.expo);
        c.smooth = sp.getFloat("smooth", c.smooth);
        c.minOut = sp.getFloat("minOut", c.minOut);
        c.yawAxis = sp.getInt("yawAxis", c.yawAxis);
        c.pitchAxis = sp.getInt("pitchAxis", c.pitchAxis);
        c.invertX = sp.getBoolean("invertX", c.invertX);
        c.invertY = sp.getBoolean("invertY", c.invertY);
        c.swapXY = sp.getBoolean("swapXY", c.swapXY);
        c.override = sp.getBoolean("override", c.override);
        c.grab = sp.getBoolean("grab", c.grab);
        c.triggerThresh = sp.getInt("triggerThresh", c.triggerThresh);
        c.padPath = sp.getString("padPath", "");
        c.orientation = sp.getInt("orientation", c.orientation);
        c.swapAB = sp.getBoolean("swapAB", c.swapAB);
        c.homeAction = sp.getInt("homeAction", c.homeAction);
        return c;
    }

    public void save(Context ctx) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putInt("kind", kind)
                .putInt("gyroMode", gyroMode)
                .putInt("gyroOut", gyroOut)
                .putFloat("sens", sens)
                .putFloat("sensX", sensX)
                .putFloat("sensY", sensY)
                .putInt("curveMode", curveMode)
                .putString("curvePoints", curvePoints)
                .putFloat("maxRate", maxRate)
                .putFloat("deadzone", deadzone)
                .putFloat("expo", expo)
                .putFloat("smooth", smooth)
                .putFloat("minOut", minOut)
                .putInt("yawAxis", yawAxis)
                .putInt("pitchAxis", pitchAxis)
                .putBoolean("invertX", invertX)
                .putBoolean("invertY", invertY)
                .putBoolean("swapXY", swapXY)
                .putBoolean("override", override)
                .putBoolean("grab", grab)
                .putInt("triggerThresh", triggerThresh)
                .putString("padPath", padPath)
                .putInt("orientation", orientation)
                .putBoolean("swapAB", swapAB)
                .putInt("homeAction", homeAction)
                .apply();
    }

    public String toNativeConfig() {
        String type = kind == KIND_SWITCH ? "switch" : kind == KIND_DS4 ? "ds4" : "generic";
        String yaw = axisName(yawAxis), pitch = axisName(pitchAxis);
        StringBuilder b = new StringBuilder();
        b.append("uhid_type=").append(type).append('\n');
        b.append("pad_path=").append(padPath).append('\n');
        b.append("grab=").append(grab ? 1 : 0).append('\n');
        b.append("gyro_mode=").append(gyroMode).append('\n');
        b.append("gyro_output=").append(gyroOut).append('\n');
        b.append("sens=").append(sens).append('\n');
        b.append("sens_x=").append(sensX).append('\n');
        b.append("sens_y=").append(sensY).append('\n');
        b.append("curve=").append(curveName(curveMode)).append('\n');
        b.append("curve_pts=").append(curvePoints).append('\n');
        b.append("max_rate=").append(maxRate).append('\n');
        b.append("deadzone=").append(deadzone).append('\n');
        b.append("expo=").append(expo).append('\n');
        b.append("smooth=").append(smooth).append('\n');
        b.append("min_out=").append(minOut).append('\n');
        b.append("yaw_axis=").append(yaw).append('\n');
        b.append("pitch_axis=").append(pitch).append('\n');
        b.append("invert_x=").append(invertX ? 1 : 0).append('\n');
        b.append("invert_y=").append(invertY ? 1 : 0).append('\n');
        b.append("swap_xy=").append(swapXY ? 1 : 0).append('\n');
        b.append("stick_override=").append(override ? 1 : 0).append('\n');
        b.append("trigger_thresh=").append(triggerThresh).append('\n');
        b.append("home_action=").append(homeAction).append('\n');
        b.append("hat_as_dpad=1\n");
        b.append("debug=0\n");
        return b.toString();
    }

    public static String curveName(int mode) {
        switch (mode) {
            case 1: return "steep";
            case 2: return "soft";
            case 3: return "custom";
            default: return "linear";
        }
    }

    private static String axisName(int a) {
        if (a == 3) return "auto";
        return a == 1 ? "y" : a == 2 ? "z" : "x";
    }

    /** 给 UI 显示的实时参数快照 */
    public JSONObject toJson() {
        JSONObject o = new JSONObject();
        try {
            o.put("kind", kind);
            o.put("gyroMode", gyroMode);
            o.put("gyroOut", gyroOut);
            o.put("sens", sens);
            o.put("maxRate", maxRate);
            o.put("deadzone", deadzone);
            o.put("soft", smooth);
        } catch (JSONException ignored) { }
        return o;
    }
}
