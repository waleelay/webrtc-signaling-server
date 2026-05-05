package com.example.webrtc.controller;

import com.example.webrtc.config.LiveKitProperties;
import com.example.webrtc.dto.RoomDTO;
import com.example.webrtc.mqtt.MqttMessageService;
import com.example.webrtc.model.Device;
import com.example.webrtc.model.DeviceStatus;
import com.example.webrtc.service.DeviceService;
import com.example.webrtc.service.LiveKitService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/rooms")
public class RoomController {
    private final LiveKitService liveKitService;
    private final LiveKitProperties liveKitProperties;
    private final DeviceService deviceService;
    private final MqttMessageService mqttMessageService;

    public RoomController(
            LiveKitService liveKitService,
            LiveKitProperties liveKitProperties,
            DeviceService deviceService,
            MqttMessageService mqttMessageService) {
        this.liveKitService = liveKitService;
        this.liveKitProperties = liveKitProperties;
        this.deviceService = deviceService;
        this.mqttMessageService = mqttMessageService;
    }

    @PostMapping("/create/{deviceId}")
    public ResponseEntity<RoomDTO> createRoomForDevice(@PathVariable String deviceId) {
        Device device = deviceService.getDevice(deviceId);
        if (device == null) return ResponseEntity.notFound().build();
        if (device.getStatus() != DeviceStatus.ONLINE) {
            return ResponseEntity.status(HttpStatus.CONFLICT).build();
        }

        if (Boolean.TRUE.equals(device.getIsStreaming()) && device.getRoomName() != null) {
            RoomDTO room = new RoomDTO();
            room.setRoomName(device.getRoomName());
            room.setDeviceId(deviceId);
            room.setLivekitUrl(liveKitProperties.getWsUrl());
            room.setExistingStream(true);
            return ResponseEntity.ok(room);
        }

        String roomName = "room-" + deviceId + "-" + System.currentTimeMillis();
        RoomDTO room = liveKitService.createRoom(roomName, deviceId);
        mqttMessageService.sendStartStreamCommand(deviceId, roomName);
        
        return ResponseEntity.ok(room);
    }

    @GetMapping("/viewer/{roomName}")
    public ResponseEntity<Map<String, Object>> getViewerToken(
            @PathVariable String roomName,
            @RequestParam(required = false) String viewerId) {
        
        if (viewerId == null) {
            viewerId = "viewer-" + UUID.randomUUID().toString().substring(0, 8);
        }
        
        String token = liveKitService.generateViewerToken(viewerId, roomName);
        
        Map<String, Object> result = new HashMap<>();
        result.put("token", token);
        result.put("roomName", roomName);
        result.put("viewerId", viewerId);
        result.put("livekitUrl", liveKitProperties.getWsUrl());
        
        return ResponseEntity.ok(result);
    }

    @DeleteMapping("/{roomName}")
    public ResponseEntity<Void> deleteRoom(@PathVariable String roomName) {
        boolean deleted = liveKitService.deleteRoom(roomName);
        return deleted ? ResponseEntity.ok().build() : ResponseEntity.notFound().build();
    }

    @PostMapping("/stop/{deviceId}")
    public ResponseEntity<Void> stopStreaming(@PathVariable String deviceId) {
        Device device = deviceService.getDevice(deviceId);
        if (device == null) return ResponseEntity.notFound().build();

        String roomName = device.getRoomName();
        mqttMessageService.sendStopStreamCommand(deviceId);
        deviceService.stopStreaming(deviceId);
        if (roomName != null && !roomName.isBlank()) {
            liveKitService.deleteRoom(roomName);
        }
        
        return ResponseEntity.ok().build();
    }
}
