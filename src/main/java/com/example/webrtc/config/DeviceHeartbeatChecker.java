package com.example.webrtc.config;

import com.example.webrtc.service.DeviceService;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class DeviceHeartbeatChecker {
    private final DeviceService deviceService;
    private final DeviceProperties deviceProperties;

    public DeviceHeartbeatChecker(DeviceService deviceService, DeviceProperties deviceProperties) {
        this.deviceService = deviceService;
        this.deviceProperties = deviceProperties;
    }

    @Scheduled(fixedRateString = "${device.heartbeat-check-interval:30000}")
    public void checkHeartbeat() {
        deviceService.checkDeviceTimeout(deviceProperties.getHeartbeatTimeout());
    }
}
