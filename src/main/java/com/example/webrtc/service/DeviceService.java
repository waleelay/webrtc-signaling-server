package com.example.webrtc.service;

import com.example.webrtc.dto.DeviceDTO;
import com.example.webrtc.model.Device;
import com.example.webrtc.model.DeviceStatus;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class DeviceService {
    private final Map<String, Device> deviceStore = new ConcurrentHashMap<>();
    private final WebSocketNotificationService webSocketNotificationService;

    public DeviceService(WebSocketNotificationService webSocketNotificationService) {
        this.webSocketNotificationService = webSocketNotificationService;
    }

    public Device registerDevice(String deviceId, String name, String ip) {
        Device device = deviceStore.get(deviceId);
        
        if (device == null) {
            device = new Device();
            device.setDeviceId(deviceId);
            device.setName(name);
            device.setIp(ip);
            device.setStatus(DeviceStatus.ONLINE);
            device.setLastHeartbeat(System.currentTimeMillis());
            device.setRegisteredAt(LocalDateTime.now());
            deviceStore.put(deviceId, device);
            webSocketNotificationService.notifyDeviceRegistered(toDTO(device));
        } else {
            device.setName(name);
            device.setIp(ip);
            device.setStatus(DeviceStatus.ONLINE);
            device.updateHeartbeat();
            webSocketNotificationService.notifyDeviceUpdated(toDTO(device));
        }
        
        return device;
    }

    public void updateHeartbeat(String deviceId, String ip) {
        Device device = deviceStore.get(deviceId);
        if (device != null) {
            device.updateHeartbeat();
            if (ip != null && !ip.equals(device.getIp())) {
                device.updateIp(ip);
            }
            webSocketNotificationService.notifyDeviceUpdated(toDTO(device));
        }
    }

    public void updateDeviceOnline(String deviceId, String ip) {
        Device device = deviceStore.get(deviceId);
        if (device != null) {
            device.setStatus(DeviceStatus.ONLINE);
            if (ip != null) device.setIp(ip);
            device.updateHeartbeat();
            webSocketNotificationService.notifyDeviceUpdated(toDTO(device));
        }
    }

    public void updateDeviceOffline(String deviceId) {
        Device device = deviceStore.get(deviceId);
        if (device != null) {
            device.markOffline();
            webSocketNotificationService.notifyDeviceUpdated(toDTO(device));
        }
    }

    public void checkDeviceTimeout(long timeoutMs) {
        long now = System.currentTimeMillis();
        deviceStore.values().forEach(device -> {
            if (device.getStatus() == DeviceStatus.ONLINE) {
                if (now - device.getLastHeartbeat() > timeoutMs) {
                    device.markOffline();
                    webSocketNotificationService.notifyDeviceUpdated(toDTO(device));
                }
            }
        });
    }

    public List<Device> getAllDevices() {
        return new ArrayList<>(deviceStore.values());
    }

    public Device getDevice(String deviceId) {
        return deviceStore.get(deviceId);
    }

    public List<Device> getOnlineDevices() {
        return deviceStore.values().stream()
            .filter(d -> d.getStatus() == DeviceStatus.ONLINE)
            .toList();
    }

    public boolean removeDevice(String deviceId) {
        Device device = deviceStore.remove(deviceId);
        if (device != null) {
            webSocketNotificationService.notifyDeviceRemoved(deviceId);
            return true;
        }
        return false;
    }

    public void startStreaming(String deviceId, String roomName) {
        Device device = deviceStore.get(deviceId);
        if (device != null) {
            device.startStreaming(roomName);
            webSocketNotificationService.notifyDeviceUpdated(toDTO(device));
        }
    }

    public void stopStreaming(String deviceId) {
        stopStreaming(deviceId, null);
    }

    public void stopStreaming(String deviceId, String reason) {
        Device device = deviceStore.get(deviceId);
        if (device != null) {
            device.stopStreaming(normalizeStreamReason(reason));
            webSocketNotificationService.notifyDeviceUpdated(toDTO(device));
        }
    }

    public DeviceDTO toDTO(Device device) {
        if (device == null) return null;
        DeviceDTO dto = new DeviceDTO();
        dto.setDeviceId(device.getDeviceId());
        dto.setName(device.getName());
        dto.setIp(device.getIp());
        dto.setStatus(device.getStatus().name());
        dto.setLastHeartbeat(device.getLastHeartbeat());
        dto.setRegisteredAt(device.getRegisteredAt() != null ? 
            device.getRegisteredAt().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")) : null);
        dto.setRoomName(device.getRoomName());
        dto.setIsStreaming(device.getIsStreaming());
        dto.setOnline(device.getStatus() == DeviceStatus.ONLINE);
        dto.setLastStreamReason(device.getLastStreamReason());
        return dto;
    }

    public int getDeviceCount() { return deviceStore.size(); }

    public long getOnlineDeviceCount() {
        return deviceStore.values().stream()
            .filter(d -> d.getStatus() == DeviceStatus.ONLINE)
            .count();
    }

    private String normalizeStreamReason(String reason) {
        if (reason == null || reason.isBlank()) {
            return null;
        }

        return switch (reason) {
            case "stream_process_stopped", "stop_command_received", "first_frame_captured" -> null;
            default -> reason;
        };
    }
}
