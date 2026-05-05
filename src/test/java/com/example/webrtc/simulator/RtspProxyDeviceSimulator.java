package com.example.webrtc.simulator;

public class RtspProxyDeviceSimulator {
    private static final String DEFAULT_DEVICE_ID = "device-rtsp-002";
    private static final String DEFAULT_DEVICE_NAME = "机器狗-外接摄像头-002";
    private static final String DEFAULT_RTSP_SOURCE = "rtsp://admin:CDqhxxjs.@192.168.124.93:554/Streaming/Channels/101";

    public static void main(String[] args) {
        String deviceId = args.length > 0 ? args[0] : DEFAULT_DEVICE_ID;
        String deviceName = args.length > 1 ? args[1] : DEFAULT_DEVICE_NAME;
        String rtspSource = System.getenv().getOrDefault("SIMULATOR_RTSP_SOURCE", DEFAULT_RTSP_SOURCE);

        System.out.println("====================================");
        System.out.println("   RTSP代理设备模拟器启动");
        System.out.println("====================================");
        System.out.println("RTSP源: " + rtspSource);

        DeviceSimulator simulator = new DeviceSimulator(deviceId, deviceName, rtspSource);
        simulator.start();
    }
}
