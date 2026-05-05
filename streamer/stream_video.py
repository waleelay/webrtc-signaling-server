#!/usr/bin/env python3
"""
机器狗视频推流模拟器
使用 FFmpeg 通过 WHIP 向 LiveKit 推送视频
"""

import base64
import hashlib
import hmac
import json
import os
import shutil
import subprocess
import sys
import time
from pathlib import Path
from urllib.parse import urlencode


LIVEKIT_URL = os.getenv("LIVEKIT_URL", "http://192.168.124.204:7880")
LIVEKIT_INGRESS_URL = os.getenv("LIVEKIT_INGRESS_URL", LIVEKIT_URL)
API_KEY = os.getenv("LIVEKIT_API_KEY", "devkey")
API_SECRET = os.getenv("LIVEKIT_API_SECRET", "secret")


def normalize_livekit_http_url(url: str) -> str:
    if url.startswith("ws://"):
        return "http://" + url[len("ws://"):]
    if url.startswith("wss://"):
        return "https://" + url[len("wss://"):]
    return url.rstrip("/")


def b64url_encode(raw: bytes) -> str:
    return base64.urlsafe_b64encode(raw).rstrip(b"=").decode("ascii")


def generate_token(device_id: str, device_name: str, room_name: str) -> str:
    now = int(time.time())
    payload = {
        "iss": API_KEY,
        "sub": device_id,
        "nbf": now,
        "exp": now + 3600,
        "name": device_name,
        "video": {
            "roomJoin": True,
            "room": room_name,
            "canPublish": True,
            "canSubscribe": True,
            "canPublishData": True,
        },
    }
    header = {"alg": "HS256", "typ": "JWT"}

    signing_input = ".".join(
        [
            b64url_encode(json.dumps(header, separators=(",", ":")).encode("utf-8")),
            b64url_encode(json.dumps(payload, separators=(",", ":")).encode("utf-8")),
        ]
    )
    signature = hmac.new(API_SECRET.encode("utf-8"), signing_input.encode("ascii"), hashlib.sha256).digest()
    return signing_input + "." + b64url_encode(signature)


def check_ffmpeg() -> bool:
    if shutil.which("ffmpeg") is None:
        print("❌ FFmpeg 未安装或不在 PATH 中")
        return False

    result = subprocess.run(["ffmpeg", "-version"], capture_output=True, text=True)
    if result.returncode == 0:
        print("✅ FFmpeg 已安装")
        return True

    print("❌ FFmpeg 不可用")
    return False


def build_whip_url(room_name: str, token: str) -> str:
    base_url = normalize_livekit_http_url(LIVEKIT_INGRESS_URL)
    return f"{base_url}/whip?{urlencode({'room': room_name})}"


def build_ffmpeg_command(video_path: Path, whip_url: str) -> list[str]:
    if video_path.exists():
        return [
                    "ffmpeg",
                    "-re",
                    "-stream_loop",
                    "-1",
                    "-i",
                    str(video_path),
                    "-c:v",
                    "libx264",
                    "-preset",
                    "superfast",  # 比ultrafast更省内存
                    "-tune",
                    "zerolatency",
                    "-g",
                    "60",  # 增大GOP，减少编码压力
                    "-mem_limit", "1024M",  # 新增：限制内存
                    "-threads", "2",        # 新增：限制线程
                    "-an",
                    "-f",
                    "whip",  # 移除多余的"-f webm"（WHIP协议不需要）
                    "-y",
                ]

    return [
        "ffmpeg",
        "-f",
        "lavfi",
        "-i",
        "testsrc=size=1280x720:rate=30",
        "-c:v",
        "libx264",
        "-preset",
        "ultrafast",
        "-tune",
        "zerolatency",
        "-g",
        "30",
        "-an",
        "-f",
        "whip",
        "-y",
    ]


def stream_video(video_path: Path, room_name: str, device_id: str, device_name: str) -> int:
    if not check_ffmpeg():
        return 1

    token = generate_token(device_id, device_name, room_name)
    whip_url = build_whip_url(room_name, token)
    cmd = build_ffmpeg_command(video_path, whip_url)
    cmd.extend(["-authorization", token, whip_url])

    print("=" * 50)
    print("   机器狗视频推流模拟器")
    print("=" * 50)
    print(f"设备ID: {device_id}")
    print(f"设备名称: {device_name}")
    print(f"房间名称: {room_name}")
    print(f"视频文件: {video_path}")
    print(f"WHIP 地址: {whip_url}")
    print("")
    if video_path.exists():
        print("✅ 使用本地 MP4 推流")
    else:
        print("⚠️ 视频文件不存在，使用测试画面推流")
    print("")

    process = subprocess.Popen(cmd, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)

    try:
        assert process.stdout is not None
        for line in process.stdout:
            print(line, end="")
    except KeyboardInterrupt:
        process.terminate()
    finally:
        try:
            process.wait(timeout=5)
        except subprocess.TimeoutExpired:
            process.kill()

    return process.returncode


def main() -> int:
    device_id = sys.argv[1] if len(sys.argv) > 1 else "device-001"
    device_name = sys.argv[2] if len(sys.argv) > 2 else f"机器狗-{device_id}"
    video_path = Path(sys.argv[3]) if len(sys.argv) > 3 else Path("src/main/resources/mp4/机器狗监区巡检测试视频生成.mp4")
    room_name = sys.argv[4] if len(sys.argv) > 4 else f"room-{device_id}"

    return stream_video(video_path, room_name, device_id, device_name)


if __name__ == "__main__":
    raise SystemExit(main())
