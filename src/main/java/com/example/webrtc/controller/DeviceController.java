package com.example.webrtc.controller;

import com.example.webrtc.dto.DeviceDTO;
import com.example.webrtc.model.Device;
import com.example.webrtc.service.DeviceService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/devices")
public class DeviceController {
    private final DeviceService deviceService;

    public DeviceController(DeviceService deviceService) {
        this.deviceService = deviceService;
    }

    @GetMapping
    public ResponseEntity<List<DeviceDTO>> getAllDevices() {
        List<DeviceDTO> dtos = deviceService.getAllDevices().stream()
            .map(deviceService::toDTO)
            .collect(Collectors.toList());
        return ResponseEntity.ok(dtos);
    }

    @GetMapping("/online")
    public ResponseEntity<List<DeviceDTO>> getOnlineDevices() {
        List<DeviceDTO> dtos = deviceService.getOnlineDevices().stream()
            .map(deviceService::toDTO)
            .collect(Collectors.toList());
        return ResponseEntity.ok(dtos);
    }

    @GetMapping("/{deviceId}")
    public ResponseEntity<DeviceDTO> getDevice(@PathVariable String deviceId) {
        Device device = deviceService.getDevice(deviceId);
        if (device == null) return ResponseEntity.notFound().build();
        return ResponseEntity.ok(deviceService.toDTO(device));
    }

    @DeleteMapping("/{deviceId}")
    public ResponseEntity<Void> deleteDevice(@PathVariable String deviceId) {
        boolean removed = deviceService.removeDevice(deviceId);
        return removed ? ResponseEntity.ok().build() : ResponseEntity.notFound().build();
    }

    @GetMapping("/stats")
    public ResponseEntity<DeviceStats> getStats() {
        DeviceStats stats = new DeviceStats();
        stats.setTotal(deviceService.getDeviceCount());
        stats.setOnline(deviceService.getOnlineDeviceCount());
        return ResponseEntity.ok(stats);
    }

    public static class DeviceStats {
        private int total;
        private long online;
        public int getTotal() { return total; }
        public void setTotal(int total) { this.total = total; }
        public long getOnline() { return online; }
        public void setOnline(long online) { this.online = online; }
    }
}
