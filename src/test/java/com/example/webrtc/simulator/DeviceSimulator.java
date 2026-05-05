package com.example.webrtc.simulator;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.eclipse.paho.client.mqttv3.*;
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
public class DeviceSimulator {
    private static final String MQTT_BROKER = "tcp://192.168.124.204:1883";
    private static final String MQTT_USERNAME = "admin";
    private static final String MQTT_PASSWORD = "public";
    private static final String DEFAULT_VIDEO_PATH = "src/main/resources/mp4/机器狗监区巡检测试视频生成.mp4";
    private static final String STREAMER_SCRIPT = "streamer/stream.js";

    private final String deviceId;
    private final String deviceName;
    private final String streamSource;
    private MqttClient mqttClient;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(1);
    private final Random random = new Random();
    private String currentIp;
    private volatile boolean running = false;
    private volatile Process streamProcess;
    private volatile String activeRoomName;
    private volatile boolean streamPublished;
    private volatile String lastStreamFailureReason;

    public DeviceSimulator(String deviceId, String deviceName) {
        this(deviceId, deviceName, System.getenv().getOrDefault("SIMULATOR_STREAM_SOURCE", DEFAULT_VIDEO_PATH));
    }

    public DeviceSimulator(String deviceId, String deviceName, String streamSource) {
        this.deviceId = deviceId;
        this.deviceName = deviceName;
        this.streamSource = streamSource;
        this.currentIp = generateRandomIp();
    }

    public void start() {
        try {
            connect();
            register();
            startHeartbeat();
            running = true;
            System.out.println("✅ 设备模拟器启动成功: " + deviceId);
            System.out.println("   设备名称: " + deviceName);
            System.out.println("   当前IP: " + currentIp);
            System.out.println("   按 Ctrl+C 停止");

            Runtime.getRuntime().addShutdownHook(new Thread(this::stop));
        } catch (Exception e) {
            System.err.println("❌ 启动失败: " + e.getMessage());
        }
    }

    private void connect() throws MqttException {
        String clientId = "device-simulator-" + deviceId + "-" + UUID.randomUUID().toString().substring(0, 8);
        mqttClient = new MqttClient(MQTT_BROKER, clientId, new MemoryPersistence());

        MqttConnectOptions options = new MqttConnectOptions();
        options.setUserName(MQTT_USERNAME);
        options.setPassword(MQTT_PASSWORD.toCharArray());
        options.setCleanSession(true);
        options.setAutomaticReconnect(true);
        options.setKeepAliveInterval(60);

        mqttClient.connect(options);
        System.out.println("✅ MQTT连接成功: " + MQTT_BROKER);

        mqttClient.setCallback(new MqttCallback() {
            @Override
            public void connectionLost(Throwable cause) {
                System.err.println("⚠️ MQTT连接断开: " + cause.getMessage());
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
                // 新增：启动对讲
                case "start_intercom" -> {
                    String roomName = json.has("room") ? json.get("room").asText() : null;
                    startIntercom(roomName);
                }
                // 新增：停止对讲
                case "stop_intercom" -> stopIntercom();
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

        Path scriptPath = Paths.get(STREAMER_SCRIPT).toAbsolutePath();
        if (!Files.exists(scriptPath)) {
            System.err.println("❌ 推流脚本不存在: " + scriptPath);
            return;
        }

        String sourceArgument = resolveSourceArgument();
        if (sourceArgument == null) {
            return;
        }

        String nodeBin = System.getenv().getOrDefault("NODE_BIN", "node");

        ProcessBuilder processBuilder = new ProcessBuilder(
                nodeBin,
                scriptPath.toString(),
                deviceId,
                deviceName,
                sourceArgument,
                roomName
        );
        processBuilder.redirectErrorStream(true);
        processBuilder.directory(Paths.get("").toAbsolutePath().toFile());

        Map<String, String> env = processBuilder.environment();
        env.putIfAbsent("LIVEKIT_URL", System.getenv().getOrDefault("LIVEKIT_URL", "http://192.168.124.204:7880"));
        env.putIfAbsent("LIVEKIT_WS_URL", System.getenv().getOrDefault("LIVEKIT_WS_URL", "ws://192.168.124.204:7880"));
        env.putIfAbsent("LIVEKIT_API_KEY", System.getenv().getOrDefault("LIVEKIT_API_KEY", "devkey"));
        env.putIfAbsent("LIVEKIT_API_SECRET", System.getenv().getOrDefault("LIVEKIT_API_SECRET", "secret"));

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
                synchronized (DeviceSimulator.this) {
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
                System.out.println("🎬 推流进程已退出，exitCode=" + exited.exitValue());
            });
            consumeStreamLogs(process);
            System.out.println("🎬 已启动推流进程，房间: " + roomName);
        } catch (IOException e) {
            System.err.println("❌ 启动推流进程失败: " + e.getMessage());
        }
    }

    private String resolveSourceArgument() {
        String configuredSource = (streamSource == null || streamSource.isBlank()) ? DEFAULT_VIDEO_PATH : streamSource;
        if (configuredSource.startsWith("camera:") || isRtspSource(configuredSource)) {
            return configuredSource;
        }

        Path videoPath = Paths.get(configuredSource).toAbsolutePath();
        if (!Files.exists(videoPath)) {
            System.err.println("❌ 推流源不存在: " + videoPath);
            return null;
        }
        return videoPath.toString();
    }

    private boolean isRtspSource(String source) {
        if (source == null) {
            return false;
        }

        String normalized = source.toLowerCase();
        return normalized.startsWith("rtsp://") || normalized.startsWith("rtsps://");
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
        logThread.setName("device-stream-log-" + deviceId);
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
        if (line.contains("摄像头已打开但在 ") && line.contains("没有收到首帧")) {
            return line.trim();
        }
        if (line.contains("视频源在 ") && line.contains("没有收到首帧")) {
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

        System.out.println("🛑 正在停止推流: " + roomToStop);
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
        String topic = "device/" + deviceId + "/register";
        Map<String, Object> payload = new HashMap<>();
        payload.put("name", deviceName);
        payload.put("ip", currentIp);
        publish(topic, payload);
        System.out.println("📤 设备注册消息已发送");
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

        String topic = "device/" + deviceId + "/heartbeat";
        Map<String, Object> payload = new HashMap<>();
        payload.put("timestamp", System.currentTimeMillis());
        payload.put("ip", currentIp);
        publish(topic, payload);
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
            System.out.println("\n🛑 正在停止模拟器...");
            stopStreaming();
            stopIntercom(); // 新增：停止对讲
            scheduler.shutdown();
            scheduler.awaitTermination(5, TimeUnit.SECONDS);

            if (mqttClient != null && mqttClient.isConnected()) {
                mqttClient.disconnect();
                mqttClient.close();
            }
            System.out.println("✅ 模拟器已停止");
        } catch (Exception e) {
            System.err.println("❌ 停止失败: " + e.getMessage());
        }
    }

    private String generateRandomIp() {
        return "192.168." + random.nextInt(256) + "." + random.nextInt(256);
    }

    public static void main(String[] args) {
        String deviceId = args.length > 0 ? args[0] : "device-001";
        String deviceName = args.length > 1 ? args[1] : "机器狗-001";

        System.out.println("====================================");
        System.out.println("   设备模拟器启动");
        System.out.println("====================================");

        DeviceSimulator simulator = new DeviceSimulator(deviceId, deviceName);
        simulator.start();
    }


    // 新增：对讲相关变量
    private volatile Process audioProcess;
    private volatile String activeIntercomRoom;

    // 新增：启动双向对讲
    private synchronized void startIntercom(String roomName) {
        if (roomName == null || roomName.isBlank()) {
            System.err.println("❌ 无效的房间名，无法开始对讲");
            return;
        }

        if (audioProcess != null && audioProcess.isAlive()) {
            if (roomName.equals(activeIntercomRoom)) {
                System.out.println("ℹ️ 当前房间已在对讲: " + roomName);
                return;
            }
            stopIntercom();
        }

        // 音频推流脚本路径
        Path audioScriptPath = Paths.get("streamer/stream-audio.js").toAbsolutePath();
        if (!Files.exists(audioScriptPath)) {
            System.err.println("❌ 音频对讲脚本不存在: " + audioScriptPath);
            return;
        }

        String nodeBin = System.getenv().getOrDefault("NODE_BIN", "node");
        ProcessBuilder processBuilder = new ProcessBuilder(
                nodeBin,
                audioScriptPath.toString(),
                deviceId,
                deviceName,
                roomName
        );
        processBuilder.redirectErrorStream(true);
        processBuilder.directory(Paths.get("").toAbsolutePath().toFile());

        // 传递LiveKit环境变量
        Map<String, String> env = processBuilder.environment();
        env.putIfAbsent("LIVEKIT_URL", System.getenv().getOrDefault("LIVEKIT_URL", "http://192.168.124.204:7880"));
        env.putIfAbsent("LIVEKIT_WS_URL", System.getenv().getOrDefault("LIVEKIT_WS_URL", "ws://192.168.124.204:7880"));
        env.putIfAbsent("LIVEKIT_API_KEY", System.getenv().getOrDefault("LIVEKIT_API_KEY", "devkey"));
        env.putIfAbsent("LIVEKIT_API_SECRET", System.getenv().getOrDefault("LIVEKIT_API_SECRET", "secret"));

        try {
            Process process = processBuilder.start();
            audioProcess = process;
            activeIntercomRoom = roomName;
            System.out.println("🎤 已启动音频对讲进程，房间: " + roomName);

            // 监听音频进程退出
            audioProcess.onExit().thenAccept(exited -> {
                synchronized (this) {
                    if (audioProcess == exited) {
                        audioProcess = null;
                        activeIntercomRoom = null;
                    }
                }
                System.out.println("🎤 音频对讲进程已退出，exitCode=" + exited.exitValue());
            });

            // 消费音频日志
            consumeAudioLogs(process);
        } catch (IOException e) {
            System.err.println("❌ 启动音频对讲进程失败: " + e.getMessage());
        }
    }

    // 新增：消费音频日志
    private void consumeAudioLogs(Process process) {
        Thread logThread = new Thread(() -> {
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    System.out.println("[audio] " + line);
                }
            } catch (IOException e) {
                System.err.println("❌ 读取音频日志失败: " + e.getMessage());
            }
        });
        logThread.setDaemon(true);
        logThread.setName("device-audio-log-" + deviceId);
        logThread.start();
    }

    // 新增：停止双向对讲
    private synchronized void stopIntercom() {
        if (audioProcess == null || !audioProcess.isAlive()) {
            activeIntercomRoom = null;
            return;
        }

        System.out.println("🛑 正在停止音频对讲: " + activeIntercomRoom);
        audioProcess.destroy();
        try {
            if (!audioProcess.waitFor(3, TimeUnit.SECONDS)) {
                audioProcess.destroyForcibly();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            audioProcess.destroyForcibly();
        } finally {
            audioProcess = null;
            activeIntercomRoom = null;
        }
    }

}
