const fs = require('node:fs');
const path = require('node:path');
const { spawn } = require('node:child_process');
const { AccessToken } = require('livekit-server-sdk');
// 先引入 os 模块（文件顶部）
const os = require('node:os');
const {
    AudioFrame,
    AudioSource,
    AudioStream,
    dispose,
    LocalAudioTrack,
    LocalVideoTrack,
    Room,
    RoomEvent,
    TrackKind,
    TrackPublishOptions,
    TrackSource,
    VideoBufferType,
    VideoFrame,
    VideoSource,
} = require('@livekit/rtc-node');

const WIDTH = Number.parseInt(process.env.STREAM_WIDTH || '1280', 10);
const HEIGHT = Number.parseInt(process.env.STREAM_HEIGHT || '720', 10);
const FPS = Number.parseInt(process.env.STREAM_FPS || '15', 10);
const FRAME_SIZE = WIDTH * HEIGHT * 4;
const LIVEKIT_URL = normalizeWsUrl(process.env.LIVEKIT_WS_URL || process.env.LIVEKIT_URL || 'ws://localhost:7880');
const API_KEY = process.env.LIVEKIT_API_KEY || 'devkey';
const API_SECRET = process.env.LIVEKIT_API_SECRET || 'secret';
const FFMPEG_BIN = process.env.FFMPEG_BIN || 'ffmpeg';
const FFPLAY_BIN = process.env.FFPLAY_BIN || deriveFfplayBin(FFMPEG_BIN);
const AUDIO_SAMPLE_RATE = Number.parseInt(process.env.DEVICE_AUDIO_SAMPLE_RATE || '48000', 10);
const AUDIO_CHANNELS = Number.parseInt(process.env.DEVICE_AUDIO_CHANNELS || '1', 10);
const AUDIO_FRAME_MS = Number.parseInt(process.env.DEVICE_AUDIO_FRAME_MS || '10', 10);
const AUDIO_SAMPLES_PER_CHANNEL = Math.floor(AUDIO_SAMPLE_RATE * AUDIO_FRAME_MS / 1000);
const AUDIO_FRAME_BYTES = AUDIO_SAMPLES_PER_CHANNEL * AUDIO_CHANNELS * 2;
const DEVICE_AUDIO_ENABLED = process.env.DEVICE_AUDIO_ENABLED !== 'false';
const DEVICE_SPEAKER_ENABLED = process.env.DEVICE_SPEAKER_ENABLED !== 'false';
// const FFMPEG_BIN = 'C:\\ffmpeg\\bin\\ffmpeg.exe';
//const DEFAULT_CAMERA_FORMAT = process.env.CAMERA_INPUT_FORMAT || 'avfoundation';
//const DEFAULT_CAMERA_SOURCE = process.env.CAMERA_SOURCE || '0:none';
//const DEFAULT_CAMERA_PIXEL_FORMAT = process.env.CAMERA_PIXEL_FORMAT || 'uyvy422';

const isWindows = os.platform() === 'win32';
const DEFAULT_CAMERA_FORMAT = process.env.CAMERA_INPUT_FORMAT || (isWindows ? 'dshow' : 'avfoundation');
const DEFAULT_CAMERA_SOURCE = process.env.CAMERA_SOURCE || (isWindows ? 'video=Integrated Camera' : '0:none');
const DEFAULT_CAMERA_PIXEL_FORMAT = process.env.CAMERA_PIXEL_FORMAT || (isWindows ? 'yuyv422' : 'uyvy422');

const DEFAULT_CAMERA_FPS = Number.parseInt(process.env.CAMERA_FPS || '30', 10);
const FIRST_FRAME_TIMEOUT_MS = Number.parseInt(process.env.FIRST_FRAME_TIMEOUT_MS || '8000', 10);

const deviceId = process.argv[2] || 'device-001';
const deviceName = process.argv[3] || '机器狗-001';
const videoPath = process.argv[4] || '../src/main/resources/mp4/机器狗监区巡检测试视频生成.mp4';
const roomName = process.argv[5] || `room-${deviceId}-${Date.now()}`;

const sourceSpec = videoPath;
const absoluteVideoPath = (isCameraSource(sourceSpec) || isRtspSource(sourceSpec))
    ? sourceSpec
    : path.resolve(__dirname, sourceSpec);
let room;
let videoSource;
let videoTrack;
let audioSource;
let audioTrack;
let audioCaptureProcess;
let audioPlaybackProcess;
let ffmpegProcess;
let shuttingDown = false;
let framesCaptured = 0;
let ffmpegExitPromise;
const remoteAudioReaders = new Set();

console.log('====================================');
console.log('   机器狗视频推流模拟器');
console.log('====================================');
console.log(`设备ID: ${deviceId}`);
console.log(`设备名称: ${deviceName}`);
console.log(`房间名称: ${roomName}`);
console.log(`视频来源: ${absoluteVideoPath}`);
console.log(`LiveKit地址: ${LIVEKIT_URL}`);
console.log('');

if (!isCameraSource(sourceSpec) && !isRtspSource(sourceSpec) && !fs.existsSync(absoluteVideoPath)) {
    console.error(`❌ 视频文件不存在: ${absoluteVideoPath}`);
    process.exit(1);
}

function generateUniqueId() {
    return 'viewer_' + Math.random().toString(36).substring(2, 10);
}

function isCameraSource(source) {
    return typeof source === 'string' && source.startsWith('camera:');
}

function isRtspSource(source) {
    return typeof source === 'string' && /^rtsps?:\/\//i.test(source);
}

function normalizeWsUrl(url) {
    if (!url) {
        return 'ws://localhost:7880';
    }

    const trimmed = url.trim().replace(/\/+$/, '');
    if (trimmed.startsWith('http://')) {
        return `ws://${trimmed.slice('http://'.length)}`;
    }
    if (trimmed.startsWith('https://')) {
        return `wss://${trimmed.slice('https://'.length)}`;
    }
    return trimmed;
}

function deriveFfplayBin(ffmpegBin) {
    if (!ffmpegBin || ffmpegBin === 'ffmpeg') {
        return 'ffplay';
    }
    return ffmpegBin.replace(/ffmpeg(\.exe)?$/i, 'ffplay$1');
}

async function createPublisherToken() {
    const token = new AccessToken(API_KEY, API_SECRET, {
        // identity: deviceId,
        identity: generateUniqueId(),
        name: deviceName,
    });

    token.addGrant({
        roomJoin: true,
        room: roomName,
        canPublish: true,
        canPublishData: true,
        canSubscribe: true,
    });

    return token.toJwt();
}

function buildAudioCaptureArgs() {
    const inputFormat = process.env.DEVICE_AUDIO_INPUT_FORMAT || (
        isWindows ? 'dshow' : (os.platform() === 'darwin' ? 'avfoundation' : 'alsa')
    );
    const inputSource = process.env.DEVICE_AUDIO_INPUT || (
        isWindows ? 'audio=Microphone' : (os.platform() === 'darwin' ? ':0' : 'default')
    );

    return [
        '-hide_banner',
        '-loglevel',
        process.env.DEVICE_AUDIO_FFMPEG_LOGLEVEL || 'warning',
        '-nostdin',
        '-f',
        inputFormat,
        '-i',
        inputSource,
        '-vn',
        '-ac',
        String(AUDIO_CHANNELS),
        '-ar',
        String(AUDIO_SAMPLE_RATE),
        '-acodec',
        'pcm_s16le',
        '-f',
        's16le',
        'pipe:1',
    ];
}

function buildFfmpegArgs() {
    const logLevel = resolveFfmpegLogLevel();

    if (isCameraSource(sourceSpec)) {
        return buildCameraFfmpegArgs(logLevel);
    }

    if (isRtspSource(sourceSpec)) {
        return buildRtspFfmpegArgs(logLevel);
    }

    return [
        '-hide_banner',
        '-loglevel',
        logLevel,
        '-nostdin',
        '-re',
        '-stream_loop',
        '-1',
        '-i',
        absoluteVideoPath,
        '-an',
        '-vf',
        `fps=${FPS},scale=${WIDTH}:${HEIGHT}:force_original_aspect_ratio=decrease,pad=${WIDTH}:${HEIGHT}:(ow-iw)/2:(oh-ih)/2:color=black,format=rgba`,
        '-pix_fmt',
        'rgba',
        '-f',
        'rawvideo',
        'pipe:1',
    ];
}

function buildCameraFfmpegArgs(logLevel) {
    const cameraSource = resolveCameraInput(sourceSpec);
    const args = [
            '-hide_banner',
            '-loglevel',
            logLevel,
            '-nostdin',
            '-f',
            DEFAULT_CAMERA_FORMAT,
            '-pixel_format',
            DEFAULT_CAMERA_PIXEL_FORMAT,
            '-framerate',
            String(DEFAULT_CAMERA_FPS),
            '-video_size',
            `${WIDTH}x${HEIGHT}`,
        ];

        // 仅 macOS avfoundation 添加 thread_queue_size
        if (DEFAULT_CAMERA_FORMAT === 'avfoundation') {
            args.push('-thread_queue_size', '512');
        }

        args.push(
            '-i',
            cameraSource,
            '-an',
            '-vf',
            `scale=${WIDTH}:${HEIGHT}:force_original_aspect_ratio=decrease,pad=${WIDTH}:${HEIGHT}:(ow-iw)/2:(oh-ih)/2:color=black,format=rgba`,
            '-pix_fmt',
            'rgba',
            '-f',
            'rawvideo',
            'pipe:1',
        );
        return args;
}

function buildRtspFfmpegArgs(logLevel) {
    const rtspTransport = process.env.RTSP_TRANSPORT || 'udp';
    const rwTimeoutUs = process.env.RTSP_RW_TIMEOUT_US || '';

    const args = [
        '-hide_banner',
        '-loglevel',
        logLevel,
        '-nostdin',
        '-rtsp_transport',
        rtspTransport,
        '-fflags',
        'nobuffer',
        '-flags',
        'low_delay',
        '-i',
        sourceSpec,
        '-an',
        '-vf',
        `fps=${FPS},scale=${WIDTH}:${HEIGHT}:force_original_aspect_ratio=decrease,pad=${WIDTH}:${HEIGHT}:(ow-iw)/2:(oh-ih)/2:color=black,format=rgba`,
        '-pix_fmt',
        'rgba',
        '-f',
        'rawvideo',
        'pipe:1',
    ];

    if (rwTimeoutUs) {
        args.splice(6, 0, '-rw_timeout', rwTimeoutUs);
    }

    return args;
}

function resolveFfmpegLogLevel() {
    if (isCameraSource(sourceSpec) || isRtspSource(sourceSpec)) {
        return process.env.CAMERA_FFMPEG_LOGLEVEL || 'info';
    }
    return process.env.FFMPEG_LOGLEVEL || 'warning';
}

function resolveCameraInput(source) {
    const explicitSource = source.slice('camera:'.length).trim();
    if (!explicitSource || explicitSource === 'default') {
        return DEFAULT_CAMERA_SOURCE;
    }
    return explicitSource;
}

function readFrames(source) {
    return new Promise((resolve, reject) => {
        let pending = Buffer.alloc(0);
        let settled = false;
        const firstFrameTimer = setTimeout(() => {
            if (settled || framesCaptured > 0 || shuttingDown) {
                return;
            }

            reject(
                new Error(buildFirstFrameTimeoutMessage()),
            );
        }, FIRST_FRAME_TIMEOUT_MS);

        function settle(callback) {
            if (settled) {
                return;
            }
            settled = true;
            clearTimeout(firstFrameTimer);
            callback();
        }

        ffmpegProcess.stdout.on('data', (chunk) => {
            pending = pending.length === 0 ? chunk : Buffer.concat([pending, chunk]);
            while (pending.length >= FRAME_SIZE) {
                const frameBytes = pending.subarray(0, FRAME_SIZE);
                pending = pending.subarray(FRAME_SIZE);
                const frame = new VideoFrame(new Uint8Array(frameBytes), WIDTH, HEIGHT, VideoBufferType.RGBA);
                source.captureFrame(frame, process.hrtime.bigint() / 1000n);
                framesCaptured += 1;
                if (framesCaptured === 1) {
                    console.log('✅ 已捕获首帧并送入 LiveKit');
                } else if (framesCaptured % 300 === 0) {
                    console.log(`📹 已推送视频帧: ${framesCaptured}`);
                }
            }
        });

        ffmpegProcess.stdout.on('error', (error) => settle(() => reject(error)));
        ffmpegProcess.on('error', (error) => settle(() => reject(error)));
        ffmpegProcess.on('close', (code, signal) => {
            if (shuttingDown) {
                settle(resolve);
                return;
            }

            if (code === 0 || signal === 'SIGTERM') {
                settle(resolve);
                return;
            }

            settle(() => reject(new Error(`FFmpeg已退出，code=${code}, signal=${signal ?? 'none'}`)));
        });
    });
}

function buildFirstFrameTimeoutMessage() {
    if (isCameraSource(sourceSpec)) {
        return `摄像头已打开但在 ${FIRST_FRAME_TIMEOUT_MS}ms 内没有收到首帧。` +
            `请检查 macOS“系统设置 -> 隐私与安全性 -> 摄像头”中是否允许当前终端/Codex 访问摄像头，` +
            `并确认 CAMERA_SOURCE=${resolveCameraInput(sourceSpec)} 没有被其他进程占用。`;
    }

    if (isRtspSource(sourceSpec)) {
        return `RTSP源在 ${FIRST_FRAME_TIMEOUT_MS}ms 内没有收到首帧。` +
            `请检查 RTSP 地址是否可达、鉴权是否正确，以及源地址 ${sourceSpec} 当前是否真的在出流。`;
    }

    return `视频源在 ${FIRST_FRAME_TIMEOUT_MS}ms 内没有收到首帧，请检查输入源是否可读。`;
}

function startFfmpeg() {
    const args = buildFfmpegArgs();
    console.log(`✅ FFmpeg 已就绪: ${FFMPEG_BIN} ${args.join(' ')}`);
    framesCaptured = 0;
    ffmpegProcess = spawn(FFMPEG_BIN, args, {
        stdio: ['ignore', 'pipe', 'pipe'],
    });
    ffmpegExitPromise = new Promise((resolve) => {
        ffmpegProcess.once('close', () => resolve());
    });

    ffmpegProcess.stderr.setEncoding('utf8');
    ffmpegProcess.stderr.on('data', (chunk) => {
        const text = chunk.trim();
        if (text) {
            console.log(`[ffmpeg] ${text}`);
        }
    });
}

async function startDeviceAudioCapture() {
    if (!DEVICE_AUDIO_ENABLED) {
        console.log('ℹ️ 设备端麦克风发布已禁用，可设置 DEVICE_AUDIO_ENABLED=true 开启');
        return;
    }

    audioSource = new AudioSource(AUDIO_SAMPLE_RATE, AUDIO_CHANNELS);
    audioTrack = LocalAudioTrack.createAudioTrack(`${deviceId}-microphone`, audioSource);
    const publishOptions = new TrackPublishOptions();
    publishOptions.source = TrackSource.SOURCE_MICROPHONE;
    await room.localParticipant.publishTrack(audioTrack, publishOptions);
    console.log('✅ 设备端音频轨道已发布');

    const args = buildAudioCaptureArgs();
    console.log(`✅ 音频采集已就绪: ${FFMPEG_BIN} ${args.join(' ')}`);
    audioCaptureProcess = spawn(FFMPEG_BIN, args, {
        stdio: ['ignore', 'pipe', 'pipe'],
    });

    audioCaptureProcess.stderr.setEncoding('utf8');
    audioCaptureProcess.stderr.on('data', (chunk) => {
        const text = chunk.trim();
        if (text) {
            console.log(`[audio-capture] ${text}`);
        }
    });

    audioCaptureProcess.on('error', (error) => {
        console.warn(`⚠️ 设备端音频采集启动失败: ${error.message}`);
    });

    audioCaptureProcess.on('close', (code, signal) => {
        if (!shuttingDown) {
            console.warn(`⚠️ 设备端音频采集已退出，code=${code}, signal=${signal ?? 'none'}`);
        }
    });

    pumpLocalAudioFrames(audioCaptureProcess.stdout).catch((error) => {
        if (!shuttingDown) {
            console.warn(`⚠️ 设备端音频推送中断: ${error.message}`);
        }
    });
}

async function pumpLocalAudioFrames(stream) {
    let pending = Buffer.alloc(0);
    for await (const chunk of stream) {
        if (!audioSource || shuttingDown) {
            break;
        }

        pending = pending.length === 0 ? chunk : Buffer.concat([pending, chunk]);
        while (pending.length >= AUDIO_FRAME_BYTES) {
            const frameBytes = pending.subarray(0, AUDIO_FRAME_BYTES);
            pending = pending.subarray(AUDIO_FRAME_BYTES);
            const samples = new Int16Array(
                frameBytes.buffer,
                frameBytes.byteOffset,
                frameBytes.byteLength / Int16Array.BYTES_PER_ELEMENT,
            );
            const frame = new AudioFrame(
                new Int16Array(samples),
                AUDIO_SAMPLE_RATE,
                AUDIO_CHANNELS,
                AUDIO_SAMPLES_PER_CHANNEL,
            );
            await audioSource.captureFrame(frame);
        }
    }
}

function subscribeRemoteIntercomAudio(track, participant) {
    if (!DEVICE_SPEAKER_ENABLED || track.kind !== TrackKind.KIND_AUDIO) {
        return;
    }

    console.log(`🎧 收到中心端音频: ${participant.identity}`);
    const stream = new AudioStream(track, {
        sampleRate: AUDIO_SAMPLE_RATE,
        numChannels: AUDIO_CHANNELS,
    });
    const reader = stream.getReader();
    remoteAudioReaders.add(reader);
    ensureAudioPlaybackProcess();

    (async () => {
        try {
            while (!shuttingDown) {
                const { done, value } = await reader.read();
                if (done || !value) {
                    break;
                }
                if (!audioPlaybackProcess || audioPlaybackProcess.stdin.destroyed) {
                    ensureAudioPlaybackProcess();
                }
                const buffer = Buffer.from(
                    value.data.buffer,
                    value.data.byteOffset,
                    value.data.byteLength,
                );
                if (audioPlaybackProcess?.stdin.writable) {
                    audioPlaybackProcess.stdin.write(buffer);
                }
            }
        } catch (error) {
            if (!shuttingDown) {
                console.warn(`⚠️ 播放中心端音频失败: ${error.message}`);
            }
        } finally {
            remoteAudioReaders.delete(reader);
            reader.releaseLock();
        }
    })();
}

function ensureAudioPlaybackProcess() {
    if (!DEVICE_SPEAKER_ENABLED || (audioPlaybackProcess && !audioPlaybackProcess.killed && audioPlaybackProcess.exitCode === null)) {
        return;
    }

    const args = [
        '-hide_banner',
        '-loglevel',
        process.env.DEVICE_SPEAKER_LOGLEVEL || 'warning',
        '-nodisp',
        '-autoexit',
        '-f',
        's16le',
        '-ar',
        String(AUDIO_SAMPLE_RATE),
        '-ac',
        String(AUDIO_CHANNELS),
        '-i',
        'pipe:0',
    ];

    audioPlaybackProcess = spawn(FFPLAY_BIN, args, {
        stdio: ['pipe', 'ignore', 'pipe'],
    });

    audioPlaybackProcess.stderr.setEncoding('utf8');
    audioPlaybackProcess.stdin.on('error', (error) => {
        if (!shuttingDown) {
            console.warn(`⚠️ 写入扬声器音频失败: ${error.message}`);
        }
    });
    audioPlaybackProcess.stderr.on('data', (chunk) => {
        const text = chunk.trim();
        if (text) {
            console.log(`[audio-playback] ${text}`);
        }
    });

    audioPlaybackProcess.on('error', (error) => {
        console.warn(`⚠️ 设备端扬声器播放启动失败: ${error.message}`);
    });

    audioPlaybackProcess.on('close', (code, signal) => {
        if (!shuttingDown) {
            console.warn(`⚠️ 设备端扬声器播放已退出，code=${code}, signal=${signal ?? 'none'}`);
        }
    });
}

async function main() {
    const token = await createPublisherToken();

    room = new Room();
    room.on(RoomEvent.Disconnected, () => {
        if (!shuttingDown) {
            console.log('⚠️ LiveKit 房间已断开');
        }
    });
    room.on(RoomEvent.TrackSubscribed, (track, publication, participant) => {
        subscribeRemoteIntercomAudio(track, participant);
    });

    console.log('正在连接到 LiveKit 房间...');
    await room.connect(LIVEKIT_URL, token, {
        autoSubscribe: true,
        dynacast: false,
    });
    console.log('✅ 已连接到 LiveKit 房间');

    videoSource = new VideoSource(WIDTH, HEIGHT);
    videoTrack = LocalVideoTrack.createVideoTrack(`${deviceId}-camera`, videoSource);
    const publishOptions = new TrackPublishOptions();
    publishOptions.source = TrackSource.SOURCE_CAMERA;

    await room.localParticipant.publishTrack(videoTrack, publishOptions);
    console.log('✅ 视频轨道已发布');

    await startDeviceAudioCapture().catch((error) => {
        console.warn(`⚠️ 设备端音频未启动，视频推流继续: ${error.message}`);
    });

    startFfmpeg();
    await readFrames(videoSource);
}

async function shutdown(exitCode = 0) {
    if (shuttingDown) {
        return;
    }

    shuttingDown = true;
    console.log('\n正在停止推流...');

    if (ffmpegProcess && !ffmpegProcess.killed) {
        ffmpegProcess.kill('SIGTERM');
        await Promise.race([
            ffmpegExitPromise ?? Promise.resolve(),
            new Promise((resolve) => setTimeout(resolve, 1500)),
        ]);

        if (ffmpegProcess.exitCode === null) {
            ffmpegProcess.kill('SIGKILL');
            await Promise.race([
                ffmpegExitPromise ?? Promise.resolve(),
                new Promise((resolve) => setTimeout(resolve, 1000)),
            ]);
        }
    }

    if (videoTrack) {
        await videoTrack.close();
        videoTrack = undefined;
    }

    for (const reader of remoteAudioReaders) {
        try {
            await reader.cancel();
        } catch (error) {
            // ignore shutdown races
        }
    }
    remoteAudioReaders.clear();

    if (audioCaptureProcess && !audioCaptureProcess.killed) {
        audioCaptureProcess.kill('SIGTERM');
    }

    if (audioPlaybackProcess && !audioPlaybackProcess.killed) {
        audioPlaybackProcess.kill('SIGTERM');
    }

    if (audioTrack) {
        await audioTrack.close();
        audioTrack = undefined;
    }

    if (audioSource) {
        await audioSource.close();
        audioSource = undefined;
    }

    if (videoSource) {
        await videoSource.close();
        videoSource = undefined;
    }

    if (room) {
        await room.disconnect();
        room = undefined;
    }

    await dispose();
    console.log('✅ 推流进程已停止');
    process.exit(exitCode);
}

process.on('SIGINT', async () => {
    await shutdown(0);
});

process.on('SIGTERM', async () => {
    await shutdown(0);
});

process.on('exit', () => {
    if (ffmpegProcess && ffmpegProcess.exitCode === null) {
        ffmpegProcess.kill('SIGKILL');
    }
});

main()
    .then(() => shutdown(0))
    .catch(async (error) => {
        console.error('❌ 推流失败:', error);
        await shutdown(1);
    });
