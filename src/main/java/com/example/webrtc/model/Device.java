package com.example.webrtc.model;

import java.time.LocalDateTime;

public class Device {
    private String deviceId;
    private String name;
    private String ip;
    private DeviceStatus status;
    private Long lastHeartbeat;
    private LocalDateTime registeredAt;
    private String roomName;
    private Boolean isStreaming;
    private String lastStreamReason;

    public Device() {
        this.isStreaming = false;
    }

    public void updateHeartbeat() {
        this.lastHeartbeat = System.currentTimeMillis();
        this.status = DeviceStatus.ONLINE;
    }

    public void updateIp(String newIp) {
        this.ip = newIp;
    }

    public void markOffline() {
        this.status = DeviceStatus.OFFLINE;
        this.isStreaming = false;
        this.roomName = null;
        this.lastStreamReason = null;
    }

    public void startStreaming(String roomName) {
        this.roomName = roomName;
        this.isStreaming = true;
        this.lastStreamReason = null;
    }

    public void stopStreaming(String reason) {
        this.isStreaming = false;
        this.roomName = null;
        this.lastStreamReason = reason;
    }

    public String getDeviceId() { return deviceId; }
    public void setDeviceId(String deviceId) { this.deviceId = deviceId; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getIp() { return ip; }
    public void setIp(String ip) { this.ip = ip; }
    public DeviceStatus getStatus() { return status; }
    public void setStatus(DeviceStatus status) { this.status = status; }
    public Long getLastHeartbeat() { return lastHeartbeat; }
    public void setLastHeartbeat(Long lastHeartbeat) { this.lastHeartbeat = lastHeartbeat; }
    public LocalDateTime getRegisteredAt() { return registeredAt; }
    public void setRegisteredAt(LocalDateTime registeredAt) { this.registeredAt = registeredAt; }
    public String getRoomName() { return roomName; }
    public void setRoomName(String roomName) { this.roomName = roomName; }
    public Boolean getIsStreaming() { return isStreaming; }
    public void setIsStreaming(Boolean isStreaming) { this.isStreaming = isStreaming; }
    public String getLastStreamReason() { return lastStreamReason; }
    public void setLastStreamReason(String lastStreamReason) { this.lastStreamReason = lastStreamReason; }
}
