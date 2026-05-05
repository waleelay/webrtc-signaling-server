package com.example.webrtc.service;

import com.example.webrtc.config.LiveKitProperties;
import com.example.webrtc.dto.RoomDTO;
import com.auth0.jwt.JWT;
import com.auth0.jwt.algorithms.Algorithm;
import com.fasterxml.jackson.databind.ObjectMapper;
import okhttp3.*;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

@Service
public class LiveKitService {
    private final LiveKitProperties liveKitProperties;
    private final OkHttpClient httpClient = new OkHttpClient();
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final MediaType JSON = MediaType.get("application/json; charset=utf-8");

    public LiveKitService(LiveKitProperties liveKitProperties) {
        this.liveKitProperties = liveKitProperties;
    }

    public RoomDTO createRoom(String roomName, String deviceId) {
        try {
            createLiveKitRoom(roomName);
            String token = generateAccessToken(deviceId, roomName, true);
            RoomDTO room = new RoomDTO();
            room.setRoomName(roomName);
            room.setDeviceId(deviceId);
            room.setToken(token);
            room.setLivekitUrl(liveKitProperties.getWsUrl());
            room.setExistingStream(false);
            return room;
        } catch (Exception e) {
            throw new RuntimeException("创建房间失败: " + e.getMessage(), e);
        }
    }

    public String generateAccessToken(String identity, String roomName, boolean canPublish) {
        try {
            long now = System.currentTimeMillis() / 1000;
            long exp = now + 3600;

            Map<String, Object> videoGrant = new HashMap<>();
            videoGrant.put("roomJoin", true);
            videoGrant.put("room", roomName);
            videoGrant.put("canPublish", canPublish);
            videoGrant.put("canSubscribe", true);
            videoGrant.put("canPublishData", true);

            return JWT.create()
                .withIssuer(liveKitProperties.getApiKey())
                .withIssuedAt(new java.util.Date(now * 1000))
                .withExpiresAt(new java.util.Date(exp * 1000))
                .withSubject(identity)
                .withClaim("name", identity)
                .withClaim("video", videoGrant)
                .sign(Algorithm.HMAC256(liveKitProperties.getApiSecret()));
        } catch (Exception e) {
            throw new RuntimeException("生成Token失败", e);
        }
    }

    public String generateViewerToken(String identity, String roomName) {
        return generateAccessToken(identity, roomName, true);
    }

    private void createLiveKitRoom(String roomName) {
        try {
            String url = liveKitProperties.getHost() + "/twirp/livekit.RoomService/CreateRoom";
            Map<String, Object> body = new HashMap<>();
            body.put("name", roomName);
            body.put("empty_timeout", 300);

            RequestBody requestBody = RequestBody.create(objectMapper.writeValueAsString(body), JSON);
            String bearerToken = generateServerApiToken("room-service-create", true, false);
            
            Request request = new Request.Builder()
                .url(url)
                .addHeader("Authorization", "Bearer " + bearerToken)
                .post(requestBody)
                .build();

            try (Response response = httpClient.newCall(request).execute()) {
                ensureSuccessfulResponse("CreateRoom", response);
            }
        } catch (Exception e) {
            throw new RuntimeException("调用 LiveKit CreateRoom 失败", e);
        }
    }

    public boolean deleteRoom(String roomName) {
        try {
            String url = liveKitProperties.getHost() + "/twirp/livekit.RoomService/DeleteRoom";
            Map<String, Object> body = new HashMap<>();
            body.put("room", roomName);

            RequestBody requestBody = RequestBody.create(objectMapper.writeValueAsString(body), JSON);
            String bearerToken = generateServerApiToken("room-service-delete", true, false);
            
            Request request = new Request.Builder()
                .url(url)
                .addHeader("Authorization", "Bearer " + bearerToken)
                .post(requestBody)
                .build();

            try (Response response = httpClient.newCall(request).execute()) {
                if (response.code() == 404) {
                    return true;
                }
                return response.isSuccessful();
            }
        } catch (Exception e) {
            return false;
        }
    }

    private void ensureSuccessfulResponse(String operation, Response response) throws IOException {
        if (response.isSuccessful()) {
            return;
        }

        String responseBody = response.body() != null ? response.body().string() : "";
        throw new IllegalStateException(
            String.format("LiveKit %s 失败: HTTP %s, body=%s", operation, response.code(), responseBody)
        );
    }

    private String generateServerApiToken(String identity, boolean roomCreate, boolean roomList) {
        long now = System.currentTimeMillis() / 1000;
        long exp = now + 3600;

        Map<String, Object> videoGrant = new HashMap<>();
        videoGrant.put("roomCreate", roomCreate);
        videoGrant.put("roomList", roomList);

        return JWT.create()
            .withIssuer(liveKitProperties.getApiKey())
            .withIssuedAt(new java.util.Date(now * 1000))
            .withExpiresAt(new java.util.Date(exp * 1000))
            .withSubject(identity)
            .withClaim("video", videoGrant)
            .sign(Algorithm.HMAC256(liveKitProperties.getApiSecret()));
    }
}
