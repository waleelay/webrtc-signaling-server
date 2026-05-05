package com.example.webrtc.dto;

public class RoomDTO {
    private String roomName;
    private String deviceId;
    private String token;
    private String livekitUrl;
    private Boolean existingStream;

    public String getRoomName() { return roomName; }
    public void setRoomName(String roomName) { this.roomName = roomName; }
    public String getDeviceId() { return deviceId; }
    public void setDeviceId(String deviceId) { this.deviceId = deviceId; }
    public String getToken() { return token; }
    public void setToken(String token) { this.token = token; }
    public String getLivekitUrl() { return livekitUrl; }
    public void setLivekitUrl(String livekitUrl) { this.livekitUrl = livekitUrl; }
    public Boolean getExistingStream() { return existingStream; }
    public void setExistingStream(Boolean existingStream) { this.existingStream = existingStream; }
}
