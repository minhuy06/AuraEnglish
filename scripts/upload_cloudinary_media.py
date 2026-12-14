#!/usr/bin/env python3
"""Upload sample-data media to Cloudinary and rewrite JSON URLs (keep original filenames)."""

from __future__ import annotations

import hashlib
import json
import os
import time
import urllib.error
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]


def _load_local_env() -> None:
    env_path = Path(__file__).resolve().parent / "cloudinary.local.env"
    if not env_path.exists():
        return
    for line in env_path.read_text(encoding="utf-8").splitlines():
        line = line.strip()
        if not line or line.startswith("#") or "=" not in line:
            continue
        key, value = line.split("=", 1)
        os.environ.setdefault(key.strip(), value.strip().strip('"').strip("'"))


_load_local_env()

CLOUD_NAME = os.environ.get("CLOUDINARY_CLOUD_NAME", "vh1bkmoi")
API_KEY = os.environ.get("CLOUDINARY_API_KEY", "").strip()
API_SECRET = os.environ.get("CLOUDINARY_API_SECRET", "").strip()
UNSIGNED_PRESET = os.environ.get("CLOUDINARY_UPLOAD_PRESET", "auraenglish_image")

SETS = [
    {
        "folder": "auraenglish/exams/de1",
        "media_dir": ROOT / "sample-data" / "de1",
        "json_path": ROOT / "sample-data" / "de1" / "toeic_full_7parts_de1.json",
    },
    {
        "folder": "auraenglish/exams/de_mau",
        "media_dir": ROOT / "sample-data" / "de mau",
        "json_path": ROOT / "sample-data" / "de mau" / "toeic_full_7parts_de_mau.json",
    },
]


def multipart(fields: dict[str, str], file_field: str, filename: str, content: bytes, mime: str) -> tuple[bytes, str]:
    boundary = "----AuraCloudinaryBoundary7MA4YWxk"
    chunks: list[bytes] = []
    for name, value in fields.items():
        chunks.append(
            f"--{boundary}\r\nContent-Disposition: form-data; name=\"{name}\"\r\n\r\n{value}\r\n".encode()
        )
    chunks.append(
        (
            f"--{boundary}\r\n"
            f'Content-Disposition: form-data; name="{file_field}"; filename="{filename}"\r\n'
            f"Content-Type: {mime}\r\n\r\n"
        ).encode()
        + content
        + b"\r\n"
    )
    chunks.append(f"--{boundary}--\r\n".encode())
    return b"".join(chunks), boundary


def sign_params(params: dict[str, str], secret: str) -> str:
    # Cloudinary: sort keys, join as key=value&..., append secret, sha1
    items = [f"{k}={params[k]}" for k in sorted(params.keys()) if params[k] != ""]
    to_sign = "&".join(items) + secret
    return hashlib.sha1(to_sign.encode("utf-8")).hexdigest()


def upload_file(path: Path, folder: str) -> str:
    ext = path.suffix.lower()
    is_image = ext in {".png", ".jpg", ".jpeg", ".webp", ".gif"}
    resource = "image" if is_image else "video"
    mime = {
        ".png": "image/png",
        ".jpg": "image/jpeg",
        ".jpeg": "image/jpeg",
        ".webp": "image/webp",
        ".mp3": "audio/mpeg",
        ".m4a": "audio/mp4",
        ".wav": "audio/wav",
    }.get(ext, "application/octet-stream")

    public_id = f"{folder}/{path.stem}"
    content = path.read_bytes()
    url = f"https://api.cloudinary.com/v1_1/{CLOUD_NAME}/{resource}/upload"

    if API_KEY and API_SECRET:
        timestamp = str(int(time.time()))
        sign_payload = {
            "folder": folder,
            "overwrite": "true",
            "public_id": path.stem,
            "timestamp": timestamp,
            "use_filename": "true",
            "unique_filename": "false",
        }
        # When public_id is relative stem + folder separately:
        # Cloudinary expects public_id without folder if folder param is set.
        signature = sign_params(sign_payload, API_SECRET)
        fields = {
            **sign_payload,
            "api_key": API_KEY,
            "signature": signature,
        }
    else:
        # Unsigned: chỉ preset + public_id (giữ tên). Không gửi api_key.
        fields = {
            "upload_preset": UNSIGNED_PRESET,
            "public_id": public_id,
        }

    body, boundary = multipart(fields, "file", path.name, content, mime)
    req = urllib.request.Request(url, data=body, method="POST")
    req.add_header("Content-Type", f"multipart/form-data; boundary={boundary}")
    try:
        with urllib.request.urlopen(req, timeout=120) as resp:
            payload = json.loads(resp.read().decode("utf-8"))
    except urllib.error.HTTPError as exc:
        detail = exc.read().decode("utf-8", errors="replace")
        raise RuntimeError(f"Upload failed {path.name}: {detail}") from exc

    secure = payload.get("secure_url") or ""
    if not secure:
        raise RuntimeError(f"No secure_url for {path.name}: {payload}")

    # Prefer transformed image URL like app does
    if is_image and "/image/upload/" in secure:
        secure = secure.replace("/image/upload/", "/image/upload/f_auto,q_auto,w_900/")
    return secure


def rewrite_json(json_path: Path, url_by_name: dict[str, str]) -> int:
    text = json_path.read_text(encoding="utf-8")
    original = text
    for name, url in url_by_name.items():
        # Replace any previous cloudinary URL that ends with this filename (with optional random suffix)
        # and also plain local-style names if present.
        import re

        stem = Path(name).stem
        ext = Path(name).suffix
        pattern = re.compile(
            rf"https://res\.cloudinary\.com/[^\"\\s]+/{re.escape(stem)}(?:_[a-z0-9]+)?{re.escape(ext)}"
        )
        text = pattern.sub(url, text)
        # Also replace example.com placeholders matching name
        text = text.replace(f"https://example.com/toeic/{name}", url)
    if text != original:
        json_path.write_text(text, encoding="utf-8")
        return 1
    return 0


def main() -> None:
    print(f"Cloud: {CLOUD_NAME}")
    print(f"Mode: {'SIGNED' if API_KEY and API_SECRET else f'UNSIGNED preset={UNSIGNED_PRESET}'}")
    total = 0
    for item in SETS:
        media_dir: Path = item["media_dir"]
        folder: str = item["folder"]
        json_path: Path = item["json_path"]
        print(f"\n== {media_dir.name} -> {folder} ==")
        mapping: dict[str, str] = {}
        files = sorted(
            [
                *media_dir.glob("*.png"),
                *media_dir.glob("*.jpg"),
                *media_dir.glob("*.jpeg"),
                *media_dir.glob("*.mp3"),
            ]
        )
        for f in files:
            print(f"Uploading {f.name} ...")
            url = upload_file(f, folder)
            mapping[f.name] = url
            print(f"  -> {url}")
            total += 1
        changed = rewrite_json(json_path, mapping)
        print(f"JSON updated: {json_path} ({'yes' if changed else 'no change detected; applying direct field rewrite'})")
        # Always rewrite by scanning questions for known basenames
        data = json.loads(json_path.read_text(encoding="utf-8"))
        for q in data.get("questions", []):
            for key in ("imageUrl", "audioUrl"):
                val = (q.get(key) or "").strip()
                if not val:
                    continue
                base = Path(val.split("?")[0]).name
                # strip cloudinary random suffix: name_xxxxx.ext -> try exact then stem match
                if base in mapping:
                    q[key] = mapping[base]
                    continue
                stem = Path(base).stem
                # voice_part1_1_rtpvpi -> voice_part1_1
                for name, url in mapping.items():
                    if stem == Path(name).stem or stem.startswith(Path(name).stem + "_"):
                        q[key] = url
                        break
        json_path.write_text(json.dumps(data, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
        print(f"Wrote {json_path}")
    print(f"\nDone. Uploaded {total} files.")


if __name__ == "__main__":
    main()
