# 机器狗实时视频监控系统

基于 Spring Boot + MQTT + LiveKit 的信令服务器，用于实现机器狗设备的实时视频监控。
当前仓库已内置三路设备模拟能力：文件流、本机摄像头实时流、RTSP 外接摄像头代理流。

## 系统架构

```
┌─────────────────┐      MQTT       ┌──────────────────┐
│   机器狗设备     │◄──────────────►│   信令服务器      │
│  (动态IP上报)    │                 │  (Spring Boot)   │
└─────────────────┘                 └────────┬─────────┘
                                             │
                                             ▼
                                    ┌──────────────────┐
                                    │   LiveKit SFU    │
                                    │   (媒体服务器)    │
                                    └────────┬─────────┘
                                             │
                                             ▼
                                    ┌──────────────────┐
                                    │   Web 控制台      │
                                    │  (视频播放界面)   │
                                    └──────────────────┘
```

## 技术栈

- **Spring Boot 3.2.x** - Java 17+
- **mqtt-spring-boot-starter 2.0.2** - MQTT 通信
- **LiveKit Server SDK** - WebRTC SFU 集成
- **EMQX** - MQTT Broker
- **LiveKit** - 开源 WebRTC SFU
- **WebSocket** - 实时状态推送

## 功能特性

- ✅ 设备注册与管理
- ✅ 设备心跳保活（30秒间隔）
- ✅ 动态 IP 上报与追踪
- ✅ 设备超时自动离线（60秒无心跳）
- ✅ WebSocket 实时状态推送
- ✅ LiveKit 房间管理
- ✅ Access Token 自动生成
- ✅ Web 控制台三路实时视频播放
- ✅ 文件流设备模拟器
- ✅ 本机摄像头设备模拟器
- ✅ RTSP 外接摄像头代理模拟器
- ✅ 中心端与机器狗双向语音对讲

## 环境要求

- Java 17+
- Maven 3.6+
- EMQX (MQTT Broker)
- LiveKit Server

## 快速开始

### 1. 安装 EMQX

```bash
# 使用 Docker 启动 EMQX
docker run -d --name emqx \
  -p 1883:1883 \
  -p 8083:8083 \
  -p 8084:8084 \
  -p 8883:8883 \
  -p 18083:18083 \
  emqx/emqx:latest

# 访问管理界面: http://192.168.124.204:18083
# 默认账号: admin / public
```

### 2. 安装 LiveKit

创建 `livekit.yaml` 配置文件：

```yaml
port: 7880
rtc:
  port_range_start: 50000
  port_range_end: 60000
  use_external_ip: true
redis:
  address: 192.168.124.204:6379
keys:
  devkey: secret
```

启动 LiveKit：

```bash
docker run -d --name livekit \
  -p 7880:7880 \
  -p 7881:7881 \
  -p 50000-60000:50000-60000/udp \
  -v $(pwd)/livekit.yaml:/livekit.yaml \
  livekit/livekit-server \
  --config /livekit.yaml
```

### 3. 启动信令服务器

```bash
# 编译项目
mvn clean package -DskipTests

# 启动服务
java -jar target/webrtc-signaling-server-1.0.0.jar

# 或使用 Maven
mvn spring-boot:run
```

访问地址：
- Web 控制台: http://localhost:8080
- API 文档: http://localhost:8080/api/devices

### 4. 运行设备模拟器

```bash
# 编译
mvn test-compile

# 运行文件流设备模拟器
mvn exec:java -Dexec.mainClass="com.example.webrtc.simulator.DeviceSimulator" \
  -Dexec.classpathScope=test \
  -Dexec.args="device-001 机器狗-001"
```

```bash
# 运行本机摄像头设备模拟器
mvn exec:java -Dexec.mainClass="com.example.webrtc.simulator.CameraDeviceSimulator" \
  -Dexec.classpathScope=test \
  -Dexec.args="device-camera-001 机器狗-摄像头-001"
```

```bash
# 运行 RTSP 外接摄像头代理模拟器
mvn exec:java -Dexec.mainClass="com.example.webrtc.simulator.RtspProxyDeviceSimulator" \
  -Dexec.classpathScope=test \
  -Dexec.args="device-rtsp-001 机器狗-外接摄像头-001"
```

默认 RTSP 源与传输方式：

- 默认 RTSP 地址：`rtsp://admin:CDqhxxjs.@192.168.124.93:554/Streaming/Channels/101`
- 默认 RTSP transport：`udp`

也可以通过环境变量覆盖：

```bash
SIMULATOR_RTSP_SOURCE='rtsp://your-camera/Streaming/Channels/102' \
RTSP_TRANSPORT=tcp \
mvn exec:java -Dexec.mainClass="com.example.webrtc.simulator.RtspProxyDeviceSimulator" \
  -Dexec.classpathScope=test \
  -Dexec.args="device-rtsp-001 机器狗-外接摄像头-001"
```

### 5. 一键启动三屏联调

```bash
# 启动信令服务 + 文件流设备 + 本机摄像头设备 + RTSP 设备
RTSP_SIM_ENABLED=true bash scripts/start-test-stack.sh
```

```bash
# 停止整套联调环境
bash scripts/stop-test-stack.sh
```

说明：

- `scripts/start-test-stack.sh` 默认会先做摄像头和 RTSP 预检
- RTSP 第三路默认使用 `Streaming/Channels/101`，默认走 `udp`
- 如果你在 macOS 上使用本机摄像头，请从系统 `Terminal` 启动，不要从 Codex 内置终端启动

### 6. 双向语音对讲

Web 控制台进入某一路设备视频后，可点击“开始对讲”发布中心端麦克风音频；机器狗推流端会在同一个 LiveKit 房间订阅该音频并通过本机扬声器播放，同时尝试发布设备端麦克风音频给中心端。

设备端音频可通过环境变量调整：

```bash
# 禁用设备端麦克风上行或扬声器下行
DEVICE_AUDIO_ENABLED=false
DEVICE_SPEAKER_ENABLED=false

# 指定设备端麦克风输入，按机器人系统和 ffmpeg 设备名配置
DEVICE_AUDIO_INPUT_FORMAT=alsa
DEVICE_AUDIO_INPUT=default

# 指定 ffplay 路径
FFPLAY_BIN=/usr/bin/ffplay
```

## MQTT 消息协议

| Topic | 方向 | 消息格式 |
|-------|------|----------|
| `device/{deviceId}/register` | 设备→服务器 | `{"name":"机器狗-01","ip":"192.168.1.100"}` |
| `device/{deviceId}/heartbeat` | 设备→服务器 | `{"timestamp":1681234567890,"ip":"192.168.1.100"}` |
| `device/{deviceId}/status` | 设备→服务器 | `{"online":true,"ip":"192.168.1.101","timestamp":1681234567890}` |
| `device/{deviceId}/command` | 服务器→设备 | `{"action":"start_stream","room":"room-001"}` |
| `device/{deviceId}/stream` | 设备→服务器 | `{"streaming":true,"room":"room-001","reason":"first_frame_captured"}` |

## REST API

### 设备管理

| 方法 | 路径 | 说明 |
|------|------|------|
| GET | `/api/devices` | 获取所有设备列表 |
| GET | `/api/devices/online` | 获取在线设备列表 |
| GET | `/api/devices/{id}` | 获取设备详情 |
| DELETE | `/api/devices/{id}` | 删除设备 |
| GET | `/api/devices/stats` | 获取设备统计 |

### 视频房间

| 方法 | 路径 | 说明 |
|------|------|------|
| POST | `/api/rooms/create/{deviceId}` | 为设备创建视频房间 |
| GET | `/api/rooms/viewer/{roomName}` | 获取观看Token |
| DELETE | `/api/rooms/{roomName}` | 删除房间 |
| POST | `/api/rooms/stop/{deviceId}` | 停止设备推流 |

## WebSocket 订阅

连接地址: `ws://localhost:8080/ws`

订阅主题: `/topic/devices`

消息格式:
```json
{
  "type": "device_registered|device_updated|device_removed",
  "data": { /* DeviceDTO */ },
  "timestamp": 1681234567890
}
```

`DeviceDTO` 当前会携带：

- `roomName`
- `isStreaming`
- `lastStreamReason`

## 配置说明

### application.yml

```yaml
# MQTT 配置
mqtt:
  url: tcp://192.168.124.204:1883
  username: admin
  password: public

# LiveKit 配置
livekit:
  host: http://192.168.124.204:7880
  api-key: devkey
  api-secret: secret
  ws-url: ws://192.168.124.204:7880

# 设备超时配置
device:
  heartbeat-timeout: 60000      # 心跳超时时间（毫秒）
  heartbeat-check-interval: 30000  # 检查间隔（毫秒）
```

## 项目结构

```
src/main/java/com/example/webrtc/
├── WebRtcApplication.java       # 启动类
├── config/                      # 配置类
│   ├── LiveKitProperties.java
│   ├── DeviceProperties.java
│   ├── CorsConfig.java
│   └── DeviceHeartbeatChecker.java
├── controller/                  # REST API 控制器
│   ├── DeviceController.java
│   ├── RoomController.java
│   └── IndexController.java
├── service/                     # 业务服务
│   ├── DeviceService.java
│   ├── LiveKitService.java
│   └── WebSocketNotificationService.java
├── mqtt/                        # MQTT 消息处理
│   ├── DeviceMqttHandler.java
│   └── MqttMessageService.java
├── websocket/                   # WebSocket 配置
│   └── WebSocketConfig.java
├── model/                       # 实体类
│   ├── Device.java
│   ├── DeviceStatus.java
│   └── MqttMessage.java
└── dto/                         # 数据传输对象
    ├── DeviceDTO.java
    ├── RoomDTO.java
    └── ...
```

## 测试流程

1. **启动 EMQX**: `docker ps` 确认运行中
2. **启动 LiveKit**: 访问 `http://192.168.124.204:7880` 确认
3. **启动信令服务器**: `mvn spring-boot:run`
4. **访问控制台**: `http://localhost:8080`
5. **运行设备模拟器**:
   `RTSP_SIM_ENABLED=true bash scripts/start-test-stack.sh`
6. **验证功能**:
   - 三台设备出现在列表中 ✓
   - 页面最多可同时观看三路视频 ✓
   - RTSP 第三路默认走 `udp` ✓
   - WebSocket 实时更新设备在线态和推流状态 ✓

## 常见问题

### Q: MQTT 连接失败？

检查 EMQX 是否正常运行：
```bash
docker ps | grep emqx
```

检查端口 1883 是否开放：
```bash
netstat -an | grep 1883
```

### Q: LiveKit Token 无效？

检查 `livekit.yaml` 中的 API Key/Secret 是否与 `application.yml` 一致。

### Q: 设备离线？

检查设备心跳发送间隔（默认30秒），确保不超过超时阈值（60秒）。

### Q: RTSP 第三路没有画面？

优先检查 RTSP 源是否可直接抓到首帧：

```bash
bash scripts/check-rtsp-source.sh
```

如果你要临时切换为 TCP 或别的地址：

```bash
RTSP_TRANSPORT=tcp \
SIMULATOR_RTSP_SOURCE='rtsp://your-camera/Streaming/Channels/102' \
bash scripts/check-rtsp-source.sh
```

常见现象：

- `SETUP failed: 500`：通常是当前通道不支持对应 transport，或设备端码流会话异常
- `No route to host`：当前机器到摄像头网络不通
- `Failed reading RTSP data: End of file`：RTSP 会话建立后服务端立即断开，通常是路径、鉴权或设备端编码配置问题

## 许可证

MIT License

## 相关项目

- [EMQX](https://www.emqx.io/) - MQTT Broker
- [LiveKit](https://livekit.io/) - WebRTC SFU
- [mqtt-spring-boot-starter](https://github.com/tocrhz/mqtt-spring-boot-starter)
