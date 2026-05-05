const { AccessToken } = require('livekit-server-sdk');
const { connect, RoomEvent, Track } = require('livekit-client');
const { spawn } = require('child_process');
const fs = require('fs');

// 配置
const DEVICE_ID = process.argv[2];
const DEVICE_NAME = process.argv[3];
const ROOM_NAME = process.argv[4];
const LIVEKIT_URL = process.env.LIVEKIT_WS_URL || 'ws://192.168.124.204:7880';
const API_KEY = process.env.LIVEKIT_API_KEY || 'devkey';
const API_SECRET = process.env.LIVEKIT_API_SECRET || 'secret';

// 生成设备端Token
function createDeviceToken() {
  const at = new AccessToken(API_KEY, API_SECRET, {
    identity: `device-${DEVICE_ID}-audio`,
    name: DEVICE_NAME,
  });
  at.addGrant({
    roomJoin: true,
    room: ROOM_NAME,
    canPublish: true,
    canSubscribe: true,
    canPublishAudio: true,
    canSubscribeToAudio: true,
  });
  return at.toJwt();
}

// 启动音频采集并推流
async function startAudioStream() {
  let room;
  try {
    // 1. 连接LiveKit房间
    room = await connect(LIVEKIT_URL, createDeviceToken(), {
      adaptiveStream: false,
      dynacast: false,
    });
    console.log(`✅ 已连接到LiveKit房间: ${ROOM_NAME}`);

    // 2. 采集设备端音频（使用ffmpeg采集麦克风，兼容Windows/Linux/Mac）
    const ffmpegCmd = process.platform === 'win32'
      ? 'ffmpeg.exe'
      : 'ffmpeg';

    const ffmpeg = spawn(ffmpegCmd, [
      '-f', process.platform === 'win32' ? 'dshow' : (process.platform === 'darwin' ? 'avfoundation' : 'alsa'),
      '-i', process.platform === 'win32'
        ? 'audio=麦克风阵列 (Realtek(R) Audio)' // Windows麦克风设备名（需根据实际修改）
        : (process.platform === 'darwin' ? ':0' : 'default'), // Mac/Linux默认音频设备
      '-ac', '1',
      '-ar', '16000',
      '-codec:a', 'pcm_s16le',
      '-f', 's16le',
      'pipe:1',
    ]);

    // 3. 创建音频轨道并发布
    const audioTrack = new Track.LocalAudioTrack(
      ffmpeg.stdout,
      {
        codec: 'opus',
        sampleRate: 16000,
        channels: 1,
      }
    );
    await room.localParticipant.publishTrack(audioTrack, {
      name: 'device-audio',
      source: Track.Source.MICROPHONE,
    });
    console.log("✅ 设备端音频已发布到房间");

    // 4. 订阅前端音频并播放
    room.on(RoomEvent.TrackSubscribed, (track, publication, participant) => {
      if (track.kind === Track.Kind.AUDIO && participant.identity.startsWith('viewer-')) {
        console.log("🎧 收到前端音频流，开始播放");
        const audioElement = track.attach();
        audioElement.play().catch(e => console.warn("音频播放失败:", e));
      }
    });

    // 5. 监听进程退出
    process.on('SIGINT', () => {
      console.log("🛑 停止音频对讲...");
      ffmpeg.kill();
      room.disconnect();
      process.exit(0);
    });

    ffmpeg.stderr.on('data', (data) => {
      console.error(`ffmpeg错误: ${data}`);
    });

    ffmpeg.on('exit', (code) => {
      console.log(`ffmpeg进程退出，码: ${code}`);
      room.disconnect();
      process.exit(code);
    });

  } catch (error) {
    console.error("❌ 音频对讲启动失败:", error);
    if (room) room.disconnect();
    process.exit(1);
  }
}

// 启动音频流
startAudioStream();