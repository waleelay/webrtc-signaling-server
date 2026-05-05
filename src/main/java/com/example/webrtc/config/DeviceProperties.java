package com.example.webrtc.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "device")
public class DeviceProperties {
    private Long heartbeatTimeout = 60000L;
    private Long heartbeatCheckInterval = 30000L;

    public Long getHeartbeatTimeout() { return heartbeatTimeout; }
    public void setHeartbeatTimeout(Long heartbeatTimeout) { this.heartbeatTimeout = heartbeatTimeout; }
    public Long getHeartbeatCheckInterval() { return heartbeatCheckInterval; }
    public void setHeartbeatCheckInterval(Long heartbeatCheckInterval) { this.heartbeatCheckInterval = heartbeatCheckInterval; }
}
