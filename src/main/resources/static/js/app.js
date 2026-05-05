const MAX_ACTIVE_STREAMS = 3;

const state = {
    devices: [],
    sessions: new Map(),
    stompClient: null,
    intercomDeviceId: null,
};

const API_BASE = '';

document.addEventListener('DOMContentLoaded', async () => {
    await loadDevices();
    connectWebSocket();
    document.getElementById('btn-stop-all').addEventListener('click', stopAllViewing);
    // 新增：对讲按钮事件
    document.getElementById('btn-start-intercom').addEventListener('click', startIntercom);
    document.getElementById('btn-stop-intercom').addEventListener('click', stopIntercom);
    renderVideoGrid();
    updateVideoControls();
});

async function loadDevices() {
    try {
        const response = await fetch(`${API_BASE}/api/devices`);
        if (!response.ok) {
            throw new Error('获取设备列表失败');
        }

        state.devices = await response.json();
        renderDeviceList();
        updateStats();
    } catch (error) {
        console.error('加载设备失败:', error);
    }
}

function renderDeviceList() {
    const list = document.getElementById('device-list');
    if (state.devices.length === 0) {
        list.innerHTML = '<p class="empty-tip">暂无设备上线</p>';
        return;
    }

    list.innerHTML = state.devices.map((device) => {
        const watching = state.sessions.has(device.deviceId);
        return `
            <div class="device-item ${device.online ? '' : 'offline'} ${watching ? 'selected' : ''}"
                 onclick="selectDevice('${escapeJsString(device.deviceId)}')">
                <div class="device-header">
                    <span class="device-name">${escapeHtml(device.name || device.deviceId)}</span>
                    <span class="device-status ${device.online ? 'online' : 'offline'}"></span>
                </div>
                <div class="device-info">
                    <p>IP: <span class="ip">${escapeHtml(device.ip || 'N/A')}</span></p>
                    <p>状态: ${device.online ? '<span class="text-online">在线</span>' : '<span class="text-offline">离线</span>'}</p>
                    ${device.isStreaming ? `<p class="text-online">房间: ${escapeHtml(device.roomName || '待分配')}</p>` : '<p>待机中</p>'}
                    ${watching ? '<p class="text-watching">正在观看</p>' : ''}
                </div>
                <div class="device-actions">
                    <button class="btn ${watching ? 'btn-danger' : 'btn-primary'} btn-small"
                            onclick="event.stopPropagation(); selectDevice('${escapeJsString(device.deviceId)}')">
                        ${watching ? '停止观看' : '观看视频'}
                    </button>
                </div>
            </div>
        `;
    }).join('');
}

function updateStats() {
    document.getElementById('total-count').textContent = state.devices.length;
    document.getElementById('online-count').textContent = state.devices.filter((device) => device.online).length;
    document.getElementById('watching-count').textContent = state.sessions.size;
}

async function selectDevice(deviceId) {
    if (state.sessions.has(deviceId)) {
        await stopViewing(deviceId);
        return;
    }

    if (state.sessions.size >= MAX_ACTIVE_STREAMS) {
        alert('当前最多同时观看三个设备，请先停止一路视频');
        return;
    }

    const device = state.devices.find((item) => item.deviceId === deviceId);
    if (!device) {
        return;
    }

    if (!device.online) {
        alert('设备离线，无法观看视频');
        return;
    }

    const session = {
        deviceId: device.deviceId,
        deviceName: device.name || device.deviceId,
        currentRoom: null,
        livekitRoom: null,
        shouldStopDeviceOnExit: false,
        closing: false,
        awaitingStartup: false,
    };

    state.sessions.set(deviceId, session);
    renderDeviceList();
    renderVideoGrid();
    updateStats();
    updateVideoControls();
    showSessionLoading(session, `正在连接 ${session.deviceName}...`);

    try {
        await openDeviceStream(session, device);
    } catch (error) {
        if (error.message !== '观看请求已取消') {
            console.error('打开视频失败:', error);
            showSessionError(session, `打开视频失败: ${error.message}`);
            setTimeout(() => {
                cleanupViewingSession(deviceId, { skipStopRequest: true }).catch((cleanupError) => {
                    console.error('清理失败:', cleanupError);
                });
            }, 1200);
        }
    }
}

async function openDeviceStream(session, device) {
    if (device.isStreaming && device.roomName) {
        session.currentRoom = device.roomName;
        session.shouldStopDeviceOnExit = false;
        await joinRoom(session, device.roomName);
        return;
    }

    const roomData = await createRoomForDevice(device.deviceId);
    ensureSessionActive(session);
    session.currentRoom = roomData.roomName;
    session.shouldStopDeviceOnExit = !roomData.existingStream;
    session.awaitingStartup = !roomData.existingStream;

    try {
        await joinRoom(session, roomData.roomName);
    } catch (error) {
        await cleanupViewingSession(session.deviceId).catch((cleanupError) => {
            console.error('清理会话失败:', cleanupError);
        });
        throw error;
    }
}

async function createRoomForDevice(deviceId) {
    const response = await fetch(`${API_BASE}/api/rooms/create/${deviceId}`, { method: 'POST' });
    if (!response.ok) {
        if (response.status === 409) {
            throw new Error('设备当前不可用于推流，请稍后重试');
        }
        throw new Error('创建房间失败');
    }

    const roomData = await response.json();
    if (!roomData.roomName) {
        throw new Error('服务端未返回有效房间名');
    }

    return roomData;
}

async function joinRoom(session, roomName) {
    showSessionLoading(session, '正在获取观看凭证...');

    const response = await fetch(`${API_BASE}/api/rooms/viewer/${encodeURIComponent(roomName)}`);
    if (!response.ok) {
        throw new Error('获取观看 Token 失败');
    }

    const tokenData = await response.json();
    ensureSessionActive(session);
    await connectLiveKit(session, tokenData.token, tokenData.livekitUrl);
}

async function connectLiveKit(session, token, livekitUrl) {
    if (session.livekitRoom) {
        await session.livekitRoom.disconnect();
        session.livekitRoom = null;
    }

    // const room = new LivekitClient.Room({ adaptiveStream: false, dynacast: false });

    const room = new LivekitClient.Room({
        audioCaptureDefaults: {
            autoGainControl: true,
            echoCancellation: true,
            noiseSuppression: true,
        },
        publishDefaults: {
            audioPreset: LivekitClient.AudioPresets?.speech,
        },
    });

    room.on(LivekitClient.RoomEvent.TrackSubscribed, (track) => {
        attachTrack(session, track);
    });

    room.on(LivekitClient.RoomEvent.TrackUnsubscribed, (track) => {
        detachTrack(track);
        if (track.kind === 'video') {
            showSessionLoading(session, '设备已停止推流，等待新的画面...');
        }
    });

    room.on(LivekitClient.RoomEvent.Disconnected, () => {
        const activeSession = state.sessions.get(session.deviceId);
        if (!activeSession || activeSession.livekitRoom !== room || activeSession.closing) {
            return;
        }

        activeSession.livekitRoom = null;
        showSessionError(activeSession, '连接已断开');
    });

    showSessionLoading(session, '正在连接 LiveKit...');
    await room.connect(livekitUrl, token);
    ensureSessionActive(session);

    session.livekitRoom = room;
    showSessionLoading(session, '已进入房间，等待设备开始推流...');

    if (room.remoteParticipants && room.remoteParticipants.size > 0) {
        room.remoteParticipants.forEach((participant) => {
            participant.tracks.forEach((publication) => {
                if (publication.isSubscribed && publication.track) {
                    attachTrack(session, publication.track);
                }
            });
        });
    }
}

function attachTrack(session, track) {
    const host = document.getElementById(getVideoHostId(session.deviceId));
    if (!host) return;

    const element = track.attach();
    if (track.kind === 'video') {
        host.innerHTML = '';
        element.style.width = '100%';
        element.style.height = '100%';
        element.style.objectFit = 'contain';
        host.appendChild(element);
        updateSessionMeta(session, '播放中', session.currentRoom || '实时视频');
    } else if (track.kind === 'audio') {
        // 音频轨道自动播放（无需DOM展示）
        element.style.display = 'none';
        host.appendChild(element);
        // 自动播放音频（需用户交互后触发，浏览器限制）
        element.play().catch(e => console.warn('音频自动播放失败，需用户交互:', e));
    }
}

function detachTrack(track) {
    track.detach().forEach((element) => element.remove());
}

async function stopViewing(deviceId) {
    try {
        await cleanupViewingSession(deviceId);
    } catch (error) {
        console.error('停止观看失败:', error);
        alert(`停止观看失败: ${error.message}`);
    }
}

async function stopAllViewing() {
    const deviceIds = Array.from(state.sessions.keys());
    for (const deviceId of deviceIds) {
        await cleanupViewingSession(deviceId);
    }
}

async function cleanupViewingSession(deviceId, options = {}) {
    const session = state.sessions.get(deviceId);
    if (!session) return;

    if (state.intercomDeviceId === deviceId) {
        await stopIntercom();
    }

    const { skipStopRequest = false } = options;
    session.closing = true;

    if (session.livekitRoom) {
        const room = session.livekitRoom;
        session.livekitRoom = null;
        await room.disconnect();
    }

    if (!skipStopRequest && session.shouldStopDeviceOnExit) {
        const response = await fetch(`${API_BASE}/api/rooms/stop/${deviceId}`, { method: 'POST' });
        if (!response.ok) throw new Error('停止设备推流失败');
    }

    state.sessions.delete(deviceId);
    renderVideoGrid();
    renderDeviceList();
    updateStats();
    updateVideoControls();
}

function renderVideoGrid() {
    const grid = document.getElementById('video-grid');
    const sessions = Array.from(state.sessions.values());

    if (sessions.length === 0) {
        if (!grid.querySelector('.video-wall-empty') || grid.children.length !== 1) {
            grid.innerHTML = `
                <div class="video-wall-empty">
                    <p>请选择设备开始观看</p>
                    <span>当前页面最多同时播放三路设备视频</span>
                </div>
            `;
        }
        return;
    }

    const emptyState = grid.querySelector('.video-wall-empty');
    if (emptyState) {
        emptyState.remove();
    }

    const activeIds = new Set(sessions.map((session) => session.deviceId));
    grid.querySelectorAll('.video-slot').forEach((card) => {
        if (!activeIds.has(card.dataset.deviceId)) {
            card.remove();
        }
    });

    sessions.forEach((session) => {
        let card = document.getElementById(getVideoCardId(session.deviceId));
        const isNewCard = !card;

        if (isNewCard) {
            grid.insertAdjacentHTML('beforeend', buildVideoSlotMarkup(session));
            card = document.getElementById(getVideoCardId(session.deviceId));
        }

        if (!card) {
            return;
        }

        card.dataset.deviceId = session.deviceId;
        const title = card.querySelector('h3');
        if (title) {
            title.textContent = session.deviceName;
        }

        const stopButton = card.querySelector('button');
        if (stopButton) {
            stopButton.setAttribute('onclick', `stopViewing('${escapeJsString(session.deviceId)}')`);
        }

        const meta = document.getElementById(getVideoMetaId(session.deviceId));
        if (meta && !meta.textContent) {
            meta.textContent = session.currentRoom || '准备连接中';
        }

        if (isNewCard && session.livekitRoom) {
            rehydrateSessionMedia(session);
        }

        grid.appendChild(card);
    });
}

function buildVideoSlotMarkup(session) {
    return `
        <section class="video-slot" id="${getVideoCardId(session.deviceId)}">
            <header class="video-slot-header">
                <div>
                    <h3>${escapeHtml(session.deviceName)}</h3>
                    <p id="${getVideoMetaId(session.deviceId)}">${escapeHtml(session.currentRoom || '准备连接中')}</p>
                </div>
                <button class="btn btn-danger btn-small"
                        onclick="stopViewing('${escapeJsString(session.deviceId)}')">
                    停止
                </button>
            </header>
            <div class="video-slot-body" id="${getVideoHostId(session.deviceId)}">
                <div class="placeholder">
                    <p>正在准备视频...</p>
                </div>
            </div>
            <footer class="video-slot-footer" id="${getVideoStatusId(session.deviceId)}">准备中</footer>
        </section>
    `;
}

function rehydrateSessionMedia(session) {
    if (!session.livekitRoom) {
        return;
    }

    session.livekitRoom.remoteParticipants.forEach((participant) => {
        participant.tracks.forEach((publication) => {
            if (!publication.isSubscribed || !publication.track) {
                return;
            }

            detachTrack(publication.track);
            attachTrack(session, publication.track);
        });
    });
}

function updateVideoControls() {
    const controls = document.getElementById('video-controls');
    controls.style.display = state.sessions.size > 0 ? 'flex' : 'none';
    updateIntercomControls();
}

function updateIntercomControls() {
    const startBtn = document.getElementById('btn-start-intercom');
    const stopBtn = document.getElementById('btn-stop-intercom');
    if (!startBtn || !stopBtn) {
        return;
    }

    const activeSession = state.intercomDeviceId ? state.sessions.get(state.intercomDeviceId) : null;
    startBtn.disabled = Boolean(activeSession) || !getIntercomReadySession();
    stopBtn.disabled = !activeSession;
    startBtn.textContent = activeSession ? '对讲中' : '开始对讲';
}

async function startIntercom() {
    if (state.intercomDeviceId) return;

    try {
        const session = getIntercomReadySession();
        if (!session) {
            alert('请先播放视频，待连接成功后再启动对讲');
            return;
        }

        await session.livekitRoom.localParticipant.setMicrophoneEnabled(true);

        state.intercomDeviceId = session.deviceId;
        updateIntercomControls();
        updateSessionMeta(session, '对讲中', session.currentRoom || '语音对讲已开启');
        console.log('对讲已启动');

    } catch (err) {
        console.error('启动对讲失败：', err);
        alert('启动对讲失败：' + err.message);
    }
}

async function stopIntercom() {
    const session = state.intercomDeviceId ? state.sessions.get(state.intercomDeviceId) : null;
    if (!session) return;

    try {
        if (session.livekitRoom) {
            await session.livekitRoom.localParticipant.setMicrophoneEnabled(false);
        }

        state.intercomDeviceId = null;
        updateIntercomControls();
        updateSessionMeta(session, '播放中', session.currentRoom || '实时视频');
        console.log('对讲已停止');
    } catch (err) {
        console.error('停止对讲失败：', err);
        state.intercomDeviceId = null;
        updateIntercomControls();
    }
}

function getIntercomReadySession() {
    return Array.from(state.sessions.values()).find((session) => session.livekitRoom);
}

function connectWebSocket() {
    const socket = new SockJS('/ws');
    state.stompClient = Stomp.over(socket);

    state.stompClient.connect({}, () => {
        document.getElementById('ws-status').textContent = '已连接';
        document.getElementById('ws-status').className = 'status connected';
        state.stompClient.subscribe('/topic/devices', (message) => {
            handleWebSocketMessage(JSON.parse(message.body));
        });
    }, () => {
        document.getElementById('ws-status').textContent = '未连接';
        document.getElementById('ws-status').className = 'status disconnected';
        setTimeout(connectWebSocket, 5000);
    });
}

function handleWebSocketMessage(message) {
    switch (message.type) {
        case 'device_registered':
        case 'device_updated':
            updateDeviceInList(message.data);
            syncSessionDeviceState(message.data);
            break;
        case 'device_removed':
            state.devices = state.devices.filter((device) => device.deviceId !== message.data.deviceId);
            if (state.sessions.has(message.data.deviceId)) {
                cleanupViewingSession(message.data.deviceId, { skipStopRequest: true }).catch((error) => {
                    console.error('设备移除后的清理失败:', error);
                });
            }
            break;
        default:
            break;
    }

    renderDeviceList();
    updateStats();
}

function syncSessionDeviceState(device) {
    const session = state.sessions.get(device.deviceId);
    if (!session) {
        return;
    }

    session.deviceName = device.name || device.deviceId;
    if (!device.online) {
        session.shouldStopDeviceOnExit = false;
        cleanupViewingSession(device.deviceId, { skipStopRequest: true }).catch((error) => {
            console.error('设备离线后的清理失败:', error);
        });
        return;
    }

    if (!device.isStreaming && session.awaitingStartup && device.lastStreamReason) {
        session.awaitingStartup = false;
        session.shouldStopDeviceOnExit = false;
        showSessionError(session, formatStreamReason(device.lastStreamReason));
        cleanupViewingSession(device.deviceId, { skipStopRequest: true }).catch((error) => {
            console.error('设备推流失败后的清理失败:', error);
        });
        return;
    }

    if (device.isStreaming) {
        session.awaitingStartup = false;
    }

    updateSessionMeta(session, session.livekitRoom ? '播放中' : '连接中', device.roomName || session.currentRoom || '实时视频');
}

function updateDeviceInList(device) {
    const index = state.devices.findIndex((item) => item.deviceId === device.deviceId);
    if (index !== -1) {
        state.devices[index] = device;
    } else {
        state.devices.push(device);
    }
}

function formatStreamReason(reason) {
    if (!reason) {
        return '设备推流失败';
    }

    if (reason.startsWith('stream_process_exit_code_')) {
        const exitCode = reason.replace('stream_process_exit_code_', '');
        return `推流进程异常退出，exitCode=${exitCode}`;
    }

    return reason
        .replace(/^Error:\s*/, '')
        .replace(/^❌\s*/, '')
        .trim();
}

function showSessionLoading(session, message) {
    const host = document.getElementById(getVideoHostId(session.deviceId));
    if (host) {
        host.innerHTML = `<div class="placeholder"><p>${escapeHtml(message)}</p></div>`;
    }
    updateSessionMeta(session, '连接中', message);
}

function showSessionError(session, message) {
    const host = document.getElementById(getVideoHostId(session.deviceId));
    if (host) {
        host.innerHTML = `<div class="placeholder error"><p>${escapeHtml(message)}</p></div>`;
    }
    updateSessionMeta(session, '异常', message);
}

function updateSessionMeta(session, statusText, detailText) {
    const status = document.getElementById(getVideoStatusId(session.deviceId));
    if (status) {
        status.textContent = statusText;
    }

    const meta = document.getElementById(getVideoMetaId(session.deviceId));
    if (meta) {
        meta.textContent = detailText;
    }
}

function ensureSessionActive(session) {
    if (state.sessions.get(session.deviceId) !== session) {
        throw new Error('观看请求已取消');
    }
}

function getVideoCardId(deviceId) {
    return `video-card-${sanitizeId(deviceId)}`;
}

function getVideoHostId(deviceId) {
    return `video-host-${sanitizeId(deviceId)}`;
}

function getVideoStatusId(deviceId) {
    return `video-status-${sanitizeId(deviceId)}`;
}

function getVideoMetaId(deviceId) {
    return `video-meta-${sanitizeId(deviceId)}`;
}

function sanitizeId(value) {
    return value.replace(/[^a-zA-Z0-9_-]/g, '_');
}

function escapeHtml(text) {
    const div = document.createElement('div');
    div.textContent = text;
    return div.innerHTML;
}

function escapeJsString(text) {
    return String(text).replace(/\\/g, '\\\\').replace(/'/g, "\\'");
}

window.selectDevice = selectDevice;
window.stopViewing = stopViewing;
