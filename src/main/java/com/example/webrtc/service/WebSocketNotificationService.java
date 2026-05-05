package com.example.webrtc.service;

import com.example.webrtc.dto.DeviceDTO;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
public class WebSocketNotificationService {
    private final SimpMessagingTemplate messagingTemplate;

    public WebSocketNotificationService(SimpMessagingTemplate messagingTemplate) {
        this.messagingTemplate = messagingTemplate;
    }

    public void notifyDeviceRegistered(DeviceDTO device) {
        sendNotification("device_registered", device);
    }

    public void notifyDeviceUpdated(DeviceDTO device) {
        sendNotification("device_updated", device);
    }

    public void notifyDeviceRemoved(String deviceId) {
        Map<String, String> payload = new HashMap<>();
        payload.put("deviceId", deviceId);
        sendNotification("device_removed", payload);
    }

    public void sendDeviceListUpdate(List<DeviceDTO> devices) {
        Map<String, Object> payload = new HashMap<>();
        payload.put("devices", devices);
        payload.put("count", devices.size());
        sendNotification("device_list", payload);
    }

    private void sendNotification(String type, Object payload) {
        try {
            Map<String, Object> message = new HashMap<>();
            message.put("type", type);
            message.put("data", payload);
            message.put("timestamp", System.currentTimeMillis());
            messagingTemplate.convertAndSend("/topic/devices", message);
        } catch (Exception e) {
            e.printStackTrace();
        }
    }
}
