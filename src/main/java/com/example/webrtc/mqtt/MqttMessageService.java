package com.example.webrtc.mqtt;

import com.example.webrtc.dto.DeviceCommandDTO;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.Message;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.stereotype.Service;

@Service
public class MqttMessageService {
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final MessageChannel mqttOutboundChannel;

    public MqttMessageService(@Qualifier("mqttOutboundChannel") MessageChannel mqttOutboundChannel) {
        this.mqttOutboundChannel = mqttOutboundChannel;
    }

    public void sendCommand(String deviceId, DeviceCommandDTO command) {
        try {
            String topic = "device/" + deviceId + "/command";
            String payload = objectMapper.writeValueAsString(command);

            Message<String> message = MessageBuilder
                .withPayload(payload)
                .setHeader("mqtt_topic", topic)
                .build();
            mqttOutboundChannel.send(message);
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    public void sendStartStreamCommand(String deviceId, String roomName) {
        DeviceCommandDTO command = new DeviceCommandDTO();
        command.setAction("start_stream");
        command.setRoom(roomName);
        sendCommand(deviceId, command);
    }

    public void sendStopStreamCommand(String deviceId) {
        DeviceCommandDTO command = new DeviceCommandDTO();
        command.setAction("stop_stream");
        sendCommand(deviceId, command);
    }
}
