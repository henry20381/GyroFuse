package com.henry.gyrofuse;

interface IPadGyroService {
    /** 枚举 /dev/input/event*，每行一个 JSON */
    String listDevices();

    /** 启动 padgyrod，configJson 为 key=value 文本。返回空串表示成功 */
    String start(String configJson);

    void stop();

    /** 最近一次 STATUS 行，JSON */
    String status();

    /** 最近日志，最多 maxLines 行 */
    String logs(int maxLines);

    /** 陀螺仪/加速度帧，oneway 避免阻塞传感器线程 */
    oneway void feedGyro(long tsNs, float gx, float gy, float gz,
                         float ax, float ay, float az);

    /** 运行中调整参数，如 "sens=1.4" / "calibrate" */
    oneway void command(String cmd);

    /** padgyrod 进程是否存活 */
    boolean alive();

    /** 自检：验证 /dev/uhid 可用并列出输入设备 */
    String selfTest(String kind);

    /** padgyrod 版本 */
    String version();
}
