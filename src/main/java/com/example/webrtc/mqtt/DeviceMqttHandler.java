package com.example.webrtc.mqtt;

import com.example.webrtc.service.DeviceService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.integration.annotation.ServiceActivator;
import org.springframework.integration.mqtt.inbound.MqttPahoMessageDrivenChannelAdapter;
import org.springframework.messaging.Message;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;

@Component
public class DeviceMqttHandler {
    private static final Logger log = LoggerFactory.getLogger(DeviceMqttHandler.class);
    private final DeviceService deviceService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public DeviceMqttHandler(DeviceService deviceService) {
        this.deviceService = deviceService;
    }

    @ServiceActivator(inputChannel = "mqttInputChannel")
    public void handleMessage(Message<?> message) {
        try {
            String topic = (String) message.getHeaders().get("mqtt_receivedTopic");
            Object payload = message.getPayload();
            
            if (topic == null) return;
            
            String payloadStr = payload instanceof byte[] 
                ? new String((byte[]) payload, StandardCharsets.UTF_8)
                : payload.toString();
            
            log.info("收到MQTT消息: topic={}, payload={}", topic, payloadStr);
            
            if (topic.startsWith("device/") && topic.endsWith("/register")) {
                handleRegister(topic, payloadStr);
            } else if (topic.startsWith("device/") && topic.endsWith("/heartbeat")) {
                handleHeartbeat(topic, payloadStr);
            } else if (topic.startsWith("device/") && topic.endsWith("/status")) {
                handleStatus(topic, payloadStr);
            } else if (topic.startsWith("device/") && topic.endsWith("/stream")) {
                handleStream(topic, payloadStr);
            }
        } catch (Exception e) {
            log.error("处理MQTT消息失败", e);
        }
    }

    private void handleRegister(String topic, String payload) {
        try {
            String deviceId = extractDeviceId(topic);
            JsonNode json = objectMapper.readTree(payload);
            String name = json.has("name") ? json.get("name").asText() : deviceId;
            String ip = json.has("ip") ? json.get("ip").asText() : "unknown";
            deviceService.registerDevice(deviceId, name, ip);
        } catch (Exception e) {
            log.error("处理注册消息失败", e);
        }
    }

    private void handleHeartbeat(String topic, String payload) {
        try {
            String deviceId = extractDeviceId(topic);
            JsonNode json = objectMapper.readTree(payload);
            String ip = json.has("ip") ? json.get("ip").asText() : null;
            deviceService.updateHeartbeat(deviceId, ip);
        } catch (Exception e) {
            log.error("处理心跳消息失败", e);
        }
    }

    private void handleStatus(String topic, String payload) {
        try {
            String deviceId = extractDeviceId(topic);
            JsonNode json = objectMapper.readTree(payload);
            boolean online = json.has("online") && json.get("online").asBoolean();
            String ip = json.has("ip") ? json.get("ip").asText() : null;
            
            if (online) {
                deviceService.updateDeviceOnline(deviceId, ip);
            } else {
                deviceService.updateDeviceOffline(deviceId);
            }
        } catch (Exception e) {
            log.error("处理状态消息失败", e);
        }
    }

    private void handleStream(String topic, String payload) {
        try {
            String deviceId = extractDeviceId(topic);
            JsonNode json = objectMapper.readTree(payload);
            boolean streaming = json.has("streaming") && json.get("streaming").asBoolean();
            String roomName = json.has("room") ? json.get("room").asText(null) : null;
            String reason = json.has("reason") ? json.get("reason").asText() : null;

            if (streaming) {
                if (roomName != null && !roomName.isBlank()) {
                    deviceService.startStreaming(deviceId, roomName);
                }
            } else {
                deviceService.stopStreaming(deviceId, reason);
            }

            if (reason != null && !reason.isBlank()) {
                log.info("设备推流状态更新: deviceId={}, streaming={}, room={}, reason={}",
                        deviceId, streaming, roomName, reason);
            }
        } catch (Exception e) {
            log.error("处理推流状态消息失败", e);
        }
    }

    private String extractDeviceId(String topic) {
        if (topic == null || !topic.startsWith("device/")) return null;
        String[] parts = topic.split("/");
        return parts.length >= 2 ? parts[1] : null;
    }
}
