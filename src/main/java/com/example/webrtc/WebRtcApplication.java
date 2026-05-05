package com.example.webrtc;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class WebRtcApplication {
    
    public static void main(String[] args) {
        SpringApplication.run(WebRtcApplication.class, args);
        System.out.println("\n========================================");
        System.out.println("  WebRTC Signaling Server Started!");
        System.out.println("  - MQTT Broker: tcp://192.168.124.204:1883");
        System.out.println("  - LiveKit SFU: http://192.168.124.204:7880");
        System.out.println("  - Web Console: http://localhost:8080");
        System.out.println("========================================\n");
    }
}
