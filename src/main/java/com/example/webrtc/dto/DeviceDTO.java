package com.example.webrtc.dto;

public class DeviceDTO {
    private String deviceId;
    private String name;
    private String ip;
    private String status;
    private Long lastHeartbeat;
    private String registeredAt;
    private String roomName;
    private Boolean isStreaming;
    private Boolean online;
    private String lastStreamReason;

    public String getDeviceId() { return deviceId; }
    public void setDeviceId(String deviceId) { this.deviceId = deviceId; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getIp() { return ip; }
    public void setIp(String ip) { this.ip = ip; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public Long getLastHeartbeat() { return lastHeartbeat; }
    public void setLastHeartbeat(Long lastHeartbeat) { this.lastHeartbeat = lastHeartbeat; }
    public String getRegisteredAt() { return registeredAt; }
    public void setRegisteredAt(String registeredAt) { this.registeredAt = registeredAt; }
    public String getRoomName() { return roomName; }
    public void setRoomName(String roomName) { this.roomName = roomName; }
    public Boolean getIsStreaming() { return isStreaming; }
    public void setIsStreaming(Boolean isStreaming) { this.isStreaming = isStreaming; }
    public Boolean getOnline() { return online; }
    public void setOnline(Boolean online) { this.online = online; }
    public String getLastStreamReason() { return lastStreamReason; }
    public void setLastStreamReason(String lastStreamReason) { this.lastStreamReason = lastStreamReason; }
}
