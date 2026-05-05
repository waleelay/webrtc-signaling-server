package com.example.webrtc.dto;

public class DeviceCommandDTO {
    private String action;
    private String room;
    private String roomId;

    public String getAction() { return action; }
    public void setAction(String action) { this.action = action; }
    public String getRoom() { return room; }
    public void setRoom(String room) { this.room = room; }
    public String getRoomId() { return roomId; }
    public void setRoomId(String roomId) { this.roomId = roomId; }
}
