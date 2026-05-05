package com.example.webrtc.simulator;

public class CameraDeviceSimulator {
    private static final String DEFAULT_DEVICE_ID = "device-camera-001";
    private static final String DEFAULT_DEVICE_NAME = "机器狗-摄像头-001";
    private static final String DEFAULT_CAMERA_SOURCE = "camera:default";

    public static void main(String[] args) {
        String deviceId = args.length > 0 ? args[0] : DEFAULT_DEVICE_ID;
        String deviceName = args.length > 1 ? args[1] : DEFAULT_DEVICE_NAME;
        String cameraSource = System.getenv().getOrDefault("SIMULATOR_CAMERA_SOURCE", DEFAULT_CAMERA_SOURCE);

        System.out.println("====================================");
        System.out.println("   摄像头设备模拟器启动");
        System.out.println("====================================");
        System.out.println("摄像头源: " + cameraSource);

        DeviceSimulator simulator = new DeviceSimulator(deviceId, deviceName, cameraSource);
        simulator.start();
    }
}
