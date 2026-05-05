package com.example.webrtc.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "livekit")
public class LiveKitProperties {
    private String host = "http://192.168.124.204:7880";
    private String apiKey = "devkey";
    private String apiSecret = "secret";
    private String wsUrl = "ws://192.168.124.204:7880";

    public String getHost() { return host; }
    public void setHost(String host) { this.host = host; }
    public String getApiKey() { return apiKey; }
    public void setApiKey(String apiKey) { this.apiKey = apiKey; }
    public String getApiSecret() { return apiSecret; }
    public void setApiSecret(String apiSecret) { this.apiSecret = apiSecret; }
    public String getWsUrl() { return wsUrl; }
    public void setWsUrl(String wsUrl) { this.wsUrl = wsUrl; }
}
