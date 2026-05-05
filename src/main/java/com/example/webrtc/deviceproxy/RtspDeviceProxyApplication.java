package com.example.webrtc.deviceproxy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.eclipse.paho.client.mqttv3.IMqttDeliveryToken;
import org.eclipse.paho.client.mqttv3.MqttCallback;
import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.MqttException;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

public class RtspDeviceProxyApplication {
    private static final String DEFAULT_DEVICE_ID = "device-rtsp-003";
    private static final String DEFAULT_DEVICE_NAME = "机器狗-外接摄像头-003";
    private static final String DEFAULT_RTSP_SOURCE = "rtsp://admin:CDqhxxjs.@192.168.124.93:554/Streaming/Channels/101";
    private static final String DEFAULT_STREAMER_SCRIPT = "streamer/stream.js";
    private static final String ENV_ROOT_DIR = "DEVICE_PROXY_ROOT_DIR";

    private final String mqttBroker;
    private final String mqttUsername;
    private final String mqttPassword;
    private final String deviceId;
    private final String deviceName;
    private final String rtspSource;
    private final Path rootDirectory;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(1);
    private final Random random = new Random();

    private MqttClient mqttClient;
    private String currentIp;
    private volatile boolean running = false;
    private volatile Process streamProcess;
    private volatile String activeRoomName;
    private volatile boolean streamPublished;
    private volatile String lastStreamFailureReason;

    public RtspDeviceProxyApplication(String deviceId, String deviceName, String rtspSource) {
        this.mqttBroker = System.getenv().getOrDefault("MQTT_BROKER", "tcp://192.168.124.204:1883");
        this.mqttUsername = System.getenv().getOrDefault("MQTT_USERNAME", "admin");
        this.mqttPassword = System.getenv().getOrDefault("MQTT_PASSWORD", "public");
        this.deviceId = deviceId;
        this.deviceName = deviceName;
        this.rtspSource = rtspSource;
        this.rootDirectory = resolveRootDirectory();
        this.currentIp = generateRandomIp();
    }

    public static void main(String[] args) {
        String deviceId = args.length > 0 ? args[0] : System.getenv().getOrDefault("RTSP_PROXY_DEVICE_ID", DEFAULT_DEVICE_ID);
        String deviceName = args.length > 1 ? args[1] : System.getenv().getOrDefault("RTSP_PROXY_DEVICE_NAME", DEFAULT_DEVICE_NAME);
        String rtspSource = System.getenv().getOrDefault("SIMULATOR_RTSP_SOURCE",
                System.getenv().getOrDefault("RTSP_PROXY_SOURCE", DEFAULT_RTSP_SOURCE));

        System.out.println("====================================");
        System.out.println("   RTSP设备代理启动");
        System.out.println("====================================");
        System.out.println("设备ID: " + deviceId);
        System.out.println("设备名称: " + deviceName);
        System.out.println("RTSP源: " + rtspSource);

        RtspDeviceProxyApplication proxy = new RtspDeviceProxyApplication(deviceId, deviceName, rtspSource);
        proxy.start();
    }

    public void start() {
        try {
            connect();
            register();
            startHeartbeat();
            running = true;
            System.out.println("✅ RTSP设备代理启动成功: " + deviceId);
            System.out.println("   当前IP: " + currentIp);
            System.out.println("   工作目录: " + rootDirectory);
            System.out.println("   按 Ctrl+C 停止");

            Runtime.getRuntime().addShutdownHook(new Thread(this::stop));
        } catch (Exception e) {
            System.err.println("❌ RTSP设备代理启动失败: " + e.getMessage());
        }
    }

    private void connect() throws MqttException {
        String clientId = "rtsp-device-proxy-" + deviceId + "-" + UUID.randomUUID().toString().substring(0, 8);
        mqttClient = new MqttClient(mqttBroker, clientId, new MemoryPersistence());

        MqttConnectOptions options = new MqttConnectOptions();
        options.setUserName(mqttUsername);
        options.setPassword(mqttPassword.toCharArray());
        options.setCleanSession(true);
        options.setAutomaticReconnect(true);
        options.setKeepAliveInterval(60);

        mqttClient.connect(options);
        System.out.println("✅ MQTT连接成功: " + mqttBroker);

        mqttClient.setCallback(new MqttCallback() {
            @Override
            public void connectionLost(Throwable cause) {
                System.err.println("⚠️ MQTT连接断开: " + (cause == null ? "unknown" : cause.getMessage()));
            }

            @Override
            public void messageArrived(String topic, MqttMessage message) {
                String payload = new String(message.getPayload());
                System.out.println("📩 收到命令: " + payload);
                handleDeviceCommand(payload);
            }

            @Override
            public void deliveryComplete(IMqttDeliveryToken token) {
            }
        });
        mqttClient.subscribe("device/" + deviceId + "/command", 1);
    }

    private void handleDeviceCommand(String payload) {
        try {
            JsonNode json = objectMapper.readTree(payload);
            String action = json.has("action") ? json.get("action").asText() : "";

            switch (action) {
                case "start_stream" -> {
                    String roomName = json.has("room") ? json.get("room").asText() : null;
                    startStreaming(roomName);
                }
                case "stop_stream" -> stopStreaming();
                default -> System.out.println("⚠️ 未知命令: " + action);
            }
        } catch (Exception e) {
            System.err.println("❌ 处理设备命令失败: " + e.getMessage());
        }
    }

    private synchronized void startStreaming(String roomName) {
        if (roomName == null || roomName.isBlank()) {
            System.err.println("❌ 无效的房间名，无法开始推流");
            return;
        }

        if (streamProcess != null && streamProcess.isAlive()) {
            if (roomName.equals(activeRoomName)) {
                System.out.println("ℹ️ 当前房间已在推流: " + roomName);
                return;
            }
            stopStreaming();
        }

        Path scriptPath = rootDirectory.resolve(DEFAULT_STREAMER_SCRIPT).toAbsolutePath();
        if (!Files.exists(scriptPath)) {
            System.err.println("❌ 推流脚本不存在: " + scriptPath);
            return;
        }

        String nodeBin = System.getenv().getOrDefault("NODE_BIN", "node");
        ProcessBuilder processBuilder = new ProcessBuilder(
                nodeBin,
                scriptPath.toString(),
                deviceId,
                deviceName,
                rtspSource,
                roomName
        );
        processBuilder.redirectErrorStream(true);
        processBuilder.directory(rootDirectory.toFile());

        Map<String, String> env = processBuilder.environment();
        env.putIfAbsent("LIVEKIT_URL", System.getenv().getOrDefault("LIVEKIT_URL", "http://192.168.124.204:7880"));
        env.putIfAbsent("LIVEKIT_WS_URL", System.getenv().getOrDefault("LIVEKIT_WS_URL", "ws://192.168.124.204:7880"));
        env.putIfAbsent("LIVEKIT_API_KEY", System.getenv().getOrDefault("LIVEKIT_API_KEY", "devkey"));
        env.putIfAbsent("LIVEKIT_API_SECRET", System.getenv().getOrDefault("LIVEKIT_API_SECRET", "secret"));
        env.putIfAbsent("RTSP_TRANSPORT", System.getenv().getOrDefault("RTSP_TRANSPORT", "udp"));

        try {
            Process process = processBuilder.start();
            streamProcess = process;
            activeRoomName = roomName;
            streamPublished = false;
            lastStreamFailureReason = null;
            streamProcess.onExit().thenAccept(exited -> {
                String exitedRoomName;
                boolean published;
                String failureReason;
                synchronized (RtspDeviceProxyApplication.this) {
                    exitedRoomName = activeRoomName;
                    published = streamPublished;
                    failureReason = lastStreamFailureReason;
                    if (streamProcess == exited) {
                        streamProcess = null;
                        activeRoomName = null;
                        streamPublished = false;
                        lastStreamFailureReason = null;
                    }
                }

                if (exitedRoomName != null) {
                    String reason = exited.exitValue() == 0
                            ? "stream_process_stopped"
                            : resolveFailureReason(exited.exitValue(), failureReason);
                    if (!published || reason != null) {
                        publishStreamState(false, exitedRoomName, reason);
                    }
                }
                System.out.println("🎬 RTSP推流进程已退出，exitCode=" + exited.exitValue());
            });
            consumeStreamLogs(process);
            System.out.println("🎬 已启动RTSP推流进程，房间: " + roomName);
        } catch (IOException e) {
            System.err.println("❌ 启动RTSP推流进程失败: " + e.getMessage());
        }
    }

    private void consumeStreamLogs(Process process) {
        Thread logThread = new Thread(() -> {
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    System.out.println("[stream] " + line);
                    handleStreamLogLine(line);
                }
            } catch (IOException e) {
                System.err.println("❌ 读取推流日志失败: " + e.getMessage());
            }
        });
        logThread.setDaemon(true);
        logThread.setName("rtsp-device-stream-log-" + deviceId);
        logThread.start();
    }

    private void handleStreamLogLine(String line) {
        if (line == null || line.isBlank()) {
            return;
        }

        if (line.contains("✅ 已捕获首帧并送入 LiveKit")) {
            synchronized (this) {
                if (!streamPublished && activeRoomName != null && !activeRoomName.isBlank()) {
                    streamPublished = true;
                    lastStreamFailureReason = null;
                    publishStreamState(true, activeRoomName, "first_frame_captured");
                }
            }
            return;
        }

        String extractedReason = extractFailureReason(line);
        if (extractedReason != null && !extractedReason.isBlank()) {
            lastStreamFailureReason = extractedReason;
        }
    }

    private String extractFailureReason(String line) {
        if (line.contains("RTSP源在 ") && line.contains("没有收到首帧")) {
            return line.trim();
        }
        if (line.contains("No route to host")) {
            return "无法连接到 RTSP 摄像头，请检查当前机器到摄像头 554 端口的网络连通性。";
        }
        if (line.contains("method SETUP failed: 500")) {
            return "RTSP 服务端在 SETUP 阶段返回 500，通常是当前通道或 transport 不被设备接受。";
        }
        if (line.contains("Server returned 5XX Server Error reply")) {
            return "RTSP 服务端返回 5XX 错误，请检查摄像头通道、transport 和设备端 RTSP 配置。";
        }
        if (line.contains("Failed reading RTSP data: End of file")) {
            return "RTSP 服务器建立连接后立即断开，未返回可解码视频数据。请检查流地址、鉴权或摄像头当前编码配置。";
        }
        if (line.contains("Error opening input file rtsp://") || line.contains("Error opening input files: Invalid data found")) {
            return "RTSP 源无法正常打开，返回的数据不是可识别的视频流。请检查 RTSP 地址、账号密码以及主码流编码格式。";
        }
        if (line.startsWith("❌ 推流失败:")) {
            return line.replaceFirst("^❌ 推流失败:\\s*", "").trim();
        }
        return null;
    }

    private String resolveFailureReason(int exitCode, String failureReason) {
        if (failureReason != null && !failureReason.isBlank()) {
            return failureReason;
        }
        return "stream_process_exit_code_" + exitCode;
    }

    private synchronized void stopStreaming() {
        if (streamProcess == null || !streamProcess.isAlive()) {
            activeRoomName = null;
            return;
        }

        Process processToStop = streamProcess;
        String roomToStop = activeRoomName;

        System.out.println("🛑 正在停止RTSP推流: " + roomToStop);
        processToStop.destroy();
        try {
            if (!processToStop.waitFor(5, TimeUnit.SECONDS)) {
                processToStop.destroyForcibly();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            processToStop.destroyForcibly();
        } finally {
            streamProcess = null;
            activeRoomName = null;
            streamPublished = false;
            lastStreamFailureReason = null;
            publishStreamState(false, roomToStop, "stop_command_received");
        }
    }

    private void register() throws Exception {
        Map<String, Object> payload = new HashMap<>();
        payload.put("name", deviceName);
        payload.put("ip", currentIp);
        publish("device/" + deviceId + "/register", payload);
        System.out.println("📤 RTSP设备注册消息已发送");
    }

    private void startHeartbeat() {
        scheduler.scheduleAtFixedRate(() -> {
            try {
                sendHeartbeat();
            } catch (Exception e) {
                System.err.println("❌ 发送心跳失败: " + e.getMessage());
            }
        }, 0, 30, TimeUnit.SECONDS);
    }

    private void sendHeartbeat() throws Exception {
        if (random.nextInt(10) == 0) {
            currentIp = generateRandomIp();
            System.out.println("🔄 IP变更: " + currentIp);
        }

        Map<String, Object> payload = new HashMap<>();
        payload.put("timestamp", System.currentTimeMillis());
        payload.put("ip", currentIp);
        publish("device/" + deviceId + "/heartbeat", payload);
        System.out.println("💓 心跳已发送 [IP: " + currentIp + "]");
    }

    private void publish(String topic, Map<String, Object> payload) throws Exception {
        MqttMessage message = new MqttMessage(objectMapper.writeValueAsBytes(payload));
        message.setQos(1);
        mqttClient.publish(topic, message);
    }

    private void publishStreamState(boolean streaming, String roomName, String reason) {
        if (mqttClient == null || !mqttClient.isConnected()) {
            return;
        }

        Map<String, Object> payload = new HashMap<>();
        payload.put("streaming", streaming);
        payload.put("timestamp", System.currentTimeMillis());
        if (roomName != null && !roomName.isBlank()) {
            payload.put("room", roomName);
        }
        if (reason != null && !reason.isBlank()) {
            payload.put("reason", reason);
        }

        try {
            publish("device/" + deviceId + "/stream", payload);
        } catch (Exception e) {
            System.err.println("❌ 上报推流状态失败: " + e.getMessage());
        }
    }

    public void stop() {
        if (!running) {
            return;
        }

        running = false;
        try {
            System.out.println("\n🛑 正在停止RTSP设备代理...");
            stopStreaming();
            scheduler.shutdown();
            scheduler.awaitTermination(5, TimeUnit.SECONDS);

            if (mqttClient != null && mqttClient.isConnected()) {
                mqttClient.disconnect();
                mqttClient.close();
            }
            System.out.println("✅ RTSP设备代理已停止");
        } catch (Exception e) {
            System.err.println("❌ 停止失败: " + e.getMessage());
        }
    }

    private Path resolveRootDirectory() {
        String explicitRoot = System.getenv(ENV_ROOT_DIR);
        if (explicitRoot != null && !explicitRoot.isBlank()) {
            return Paths.get(explicitRoot).toAbsolutePath().normalize();
        }

        Path current = Paths.get("").toAbsolutePath().normalize();
        Path candidate = current;
        while (candidate != null) {
            if (Files.exists(candidate.resolve(DEFAULT_STREAMER_SCRIPT))) {
                return candidate;
            }
            candidate = candidate.getParent();
        }

        return current;
    }

    private String generateRandomIp() {
        return "192.168." + random.nextInt(256) + "." + random.nextInt(256);
    }
}
