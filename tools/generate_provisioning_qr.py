#!/usr/bin/env python3
"""Android Enterprise 6-Tap QR Provisioning Generator for RemanLock (com.reman.lock).

Author: Ihsan
"""

from __future__ import annotations

import argparse
import base64
import hashlib
import json
import os
import sys
import tempfile
from pathlib import Path
from typing import Any

DEFAULT_ADMIN_COMPONENT = "com.reman.lock/.admin.RemanDeviceAdminReceiver"
VALID_WIFI_SECURITY = {"NONE", "WPA", "WEP", "EAP"}


def compute_bytes_checksum(data: bytes) -> str:
    """Return URL-safe Base64 SHA-256 digest without '=' padding."""
    digest = hashlib.sha256(data).digest()
    return base64.urlsafe_b64encode(digest).decode("ascii").rstrip("=")


def compute_apk_checksum(apk_path: Path) -> str:
    """Stream an APK file and return its Android provisioning SHA-256 Base64url checksum."""
    hasher = hashlib.sha256()
    with apk_path.open("rb") as handle:
        while True:
            chunk = handle.read(65536)
            if not chunk:
                break
            hasher.update(chunk)
    return base64.urlsafe_b64encode(hasher.digest()).decode("ascii").rstrip("=")


def build_provisioning_payload(
    download_url: str,
    package_checksum: str,
    admin_component: str = DEFAULT_ADMIN_COMPONENT,
    leave_all_system_apps_enabled: bool = True,
    skip_encryption: bool = False,
    wifi_ssid: str | None = None,
    wifi_password: str | None = None,
    wifi_security: str = "WPA",
    wifi_hidden: bool = False,
) -> dict[str, Any]:
    """Construct the Android Device Owner QR provisioning JSON dictionary."""
    if not download_url.startswith("https://"):
        raise ValueError("download_url must be a direct https:// URL")
    if "/" not in admin_component or not admin_component.strip():
        raise ValueError("admin_component must match 'package/.ReceiverClass'")
    if not package_checksum or any(ch in package_checksum for ch in ("=", "+", "/")):
        raise ValueError("package_checksum must be unpadded URL-safe Base64")

    payload: dict[str, Any] = {
        "android.app.extra.PROVISIONING_DEVICE_ADMIN_COMPONENT_NAME": admin_component,
        "android.app.extra.PROVISIONING_DEVICE_ADMIN_PACKAGE_DOWNLOAD_LOCATION": download_url,
        "android.app.extra.PROVISIONING_DEVICE_ADMIN_PACKAGE_CHECKSUM": package_checksum,
        "android.app.extra.PROVISIONING_LEAVE_ALL_SYSTEM_APPS_ENABLED": bool(
            leave_all_system_apps_enabled
        ),
        "android.app.extra.PROVISIONING_SKIP_ENCRYPTION": bool(skip_encryption),
    }

    if wifi_ssid:
        sec = wifi_security.upper()
        if sec not in VALID_WIFI_SECURITY:
            raise ValueError(f"wifi_security must be one of {sorted(VALID_WIFI_SECURITY)}")
        payload["android.app.extra.PROVISIONING_WIFI_SSID"] = wifi_ssid
        payload["android.app.extra.PROVISIONING_WIFI_SECURITY_TYPE"] = sec
        if wifi_hidden:
            payload["android.app.extra.PROVISIONING_WIFI_HIDDEN"] = True
        if wifi_password and sec != "NONE":
            payload["android.app.extra.PROVISIONING_WIFI_PASSWORD"] = wifi_password

    return payload


def serialize_qr_text(payload: dict[str, Any]) -> str:
    """Return compact JSON string suitable for QR encoding."""
    return json.dumps(payload, separators=(",", ":"), ensure_ascii=False)


def render_qr_png(qr_text: str, output_path: Path) -> None:
    """Lazy-import qrcode[pil] and render a high-contrast PNG QR image."""
    try:
        import qrcode  # type: ignore[import-not-found]
    except ImportError as exc:
        raise RuntimeError(
            "Rendering PNG requires 'qrcode[pil]' (run in CI: pip install qrcode[pil])"
        ) from exc

    qr = qrcode.QRCode(
        error_correction=qrcode.constants.ERROR_CORRECT_M,
        box_size=10,
        border=4,
    )
    qr.add_data(qr_text)
    qr.make(fit=True)
    image = qr.make_image(fill_color="black", back_color="white")
    output_path.parent.mkdir(parents=True, exist_ok=True)
    image.save(output_path)


def render_qr_svg(qr_text: str, output_path: Path) -> None:
    """Lazy-import qrcode SVG factory and render an SVG QR image."""
    try:
        import qrcode  # type: ignore[import-not-found]
        import qrcode.image.svg  # type: ignore[import-not-found]
    except ImportError as exc:
        raise RuntimeError(
            "Rendering SVG requires 'qrcode' (run in CI: pip install qrcode)"
        ) from exc

    qr = qrcode.QRCode(
        error_correction=qrcode.constants.ERROR_CORRECT_M,
        box_size=10,
        border=4,
    )
    qr.add_data(qr_text)
    qr.make(fit=True)
    svg_image = qr.make_image(image_factory=qrcode.image.svg.SvgPathImage)
    output_path.parent.mkdir(parents=True, exist_ok=True)
    svg_image.save(output_path)


def run_self_test() -> int:
    """Verify checksum encoding, payload rules, and file streaming with stdlib only."""
    # 1. Known NIST SHA-256 test vector for b"abc"
    abc_checksum = compute_bytes_checksum(b"abc")
    expected_abc = "ungWv48Bz-pBQUDeXa4iI7ADYaOWF3qctBD_YfIAFa0"
    assert abc_checksum == expected_abc, f"Mismatch: {abc_checksum} != {expected_abc}"
    assert len(abc_checksum) == 43
    assert "=" not in abc_checksum and "+" not in abc_checksum and "/" not in abc_checksum

    # 2. Temporary file streaming test
    temp_dir = os.environ.get("TEMP") or os.environ.get("TMP")
    if temp_dir:
        Path(temp_dir).mkdir(parents=True, exist_ok=True)

    sample_apk_bytes = b"PK\x03\x04remanlock-sample-apk-payload" * 2048
    with tempfile.NamedTemporaryFile(prefix="remanlock_", suffix=".apk", delete=False) as tmp:
        tmp.write(sample_apk_bytes)
        tmp_path = Path(tmp.name)

    try:
        file_checksum = compute_apk_checksum(tmp_path)
        assert file_checksum == compute_bytes_checksum(sample_apk_bytes)

        url = "https://github.com/example/reman-lock/releases/download/v1.0.0/remanlock-release.apk"
        payload = build_provisioning_payload(
            download_url=url,
            package_checksum=file_checksum,
            wifi_ssid="CorpTabletWiFi",
            wifi_password="ExamplePassword123",
            wifi_security="WPA",
        )
        assert (
            payload["android.app.extra.PROVISIONING_DEVICE_ADMIN_COMPONENT_NAME"]
            == DEFAULT_ADMIN_COMPONENT
        )
        assert (
            payload["android.app.extra.PROVISIONING_DEVICE_ADMIN_PACKAGE_DOWNLOAD_LOCATION"]
            == url
        )
        assert (
            payload["android.app.extra.PROVISIONING_DEVICE_ADMIN_PACKAGE_CHECKSUM"]
            == file_checksum
        )
        assert payload["android.app.extra.PROVISIONING_LEAVE_ALL_SYSTEM_APPS_ENABLED"] is True
        assert payload["android.app.extra.PROVISIONING_WIFI_SSID"] == "CorpTabletWiFi"

        qr_text = serialize_qr_text(payload)
        decoded = json.loads(qr_text)
        assert decoded == payload
        assert len(qr_text) < 1024, "QR payload unexpectedly large"

        # 3. Reject insecure HTTP URLs
        try:
            build_provisioning_payload("http://insecure.example.com/app.apk", file_checksum)
            raise AssertionError("Expected ValueError for non-HTTPS URL")
        except ValueError:
            pass
    finally:
        tmp_path.unlink(missing_ok=True)

    print("SELF-TEST PASSED: RemanLock QR provisioning generator verified.")
    return 0


def parse_args(argv: list[str]) -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description="Generate Android 6-tap Device Owner QR provisioning assets for com.reman.lock."
    )
    parser.add_argument("--self-test", action="store_true", help="Run stdlib self-tests and exit.")
    parser.add_argument("--apk", type=Path, help="Path to signed remanlock-release.apk.")
    parser.add_argument("--checksum", help="Precomputed Base64url SHA-256 APK checksum.")
    parser.add_argument("--url", help="Direct HTTPS download URL for remanlock-release.apk.")
    parser.add_argument(
        "--component",
        default=DEFAULT_ADMIN_COMPONENT,
        help=f"DeviceAdminReceiver component (default: {DEFAULT_ADMIN_COMPONENT}).",
    )
    parser.add_argument("--wifi-ssid", help="Optional Wi-Fi SSID for zero-touch setup.")
    parser.add_argument("--wifi-password", help="Optional Wi-Fi password.")
    parser.add_argument(
        "--wifi-security",
        default="WPA",
        choices=sorted(VALID_WIFI_SECURITY),
        help="Wi-Fi security type (default: WPA).",
    )
    parser.add_argument("--wifi-hidden", action="store_true", help="Mark Wi-Fi SSID as hidden.")
    parser.add_argument("--json", type=Path, help="Write formatted provisioning JSON to file.")
    parser.add_argument("--png", type=Path, help="Render QR code PNG (requires qrcode[pil]).")
    parser.add_argument("--svg", type=Path, help="Render QR code SVG (requires qrcode).")
    parser.add_argument(
        "--print-checksum",
        action="store_true",
        help="Print only the Base64url SHA-256 checksum of --apk and exit.",
    )
    return parser.parse_args(argv)


def main(argv: list[str] | None = None) -> int:
    args = parse_args(argv if argv is not None else sys.argv[1:])

    if args.self_test:
        return run_self_test()

    if args.print_checksum:
        if not args.apk or not args.apk.is_file():
            print("ERROR: --print-checksum requires an existing --apk file.", file=sys.stderr)
            return 2
        print(compute_apk_checksum(args.apk))
        return 0

    if not args.url:
        print("ERROR: --url is required (or pass --self-test).", file=sys.stderr)
        return 2

    if args.apk:
        if not args.apk.is_file():
            print(f"ERROR: APK file not found: {args.apk}", file=sys.stderr)
            return 2
        checksum = compute_apk_checksum(args.apk)
    elif args.checksum:
        checksum = args.checksum.strip()
    else:
        print("ERROR: Provide either --apk or --checksum.", file=sys.stderr)
        return 2

    try:
        payload = build_provisioning_payload(
            download_url=args.url.strip(),
            package_checksum=checksum,
            admin_component=args.component.strip(),
            wifi_ssid=args.wifi_ssid,
            wifi_password=args.wifi_password,
            wifi_security=args.wifi_security,
            wifi_hidden=args.wifi_hidden,
        )
    except ValueError as exc:
        print(f"ERROR: {exc}", file=sys.stderr)
        return 2

    qr_text = serialize_qr_text(payload)

    if args.json:
        args.json.parent.mkdir(parents=True, exist_ok=True)
        args.json.write_text(json.dumps(payload, indent=2) + "\n", encoding="utf-8")

    try:
        if args.png:
            render_qr_png(qr_text, args.png)
        if args.svg:
            render_qr_svg(qr_text, args.svg)
    except RuntimeError as exc:
        print(f"ERROR: {exc}", file=sys.stderr)
        return 3

    if not (args.json or args.png or args.svg):
        print(json.dumps(payload, indent=2))

    return 0


if __name__ == "__main__":
    raise SystemExit(main())
