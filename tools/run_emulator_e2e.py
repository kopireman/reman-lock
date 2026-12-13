#!/usr/bin/env python3
"""Automated Android Emulator E2E Verification & Screenshot Suite for RemanLock.

Exercises full Device Owner provisioning, KR adaptive icon & anti-removal settings,
First-Start PIN creation, 4-tab Admin Console, ON_STOP auto-lock, and 40%/90%
battery compliance alerts, saving PNG screenshots of each state.

Author: Ihsan
"""

from __future__ import annotations

import argparse
import re
import subprocess
import time
import xml.etree.ElementTree as ET
from pathlib import Path


def run_cmd(args: list[str], check: bool = True) -> str:
    proc = subprocess.run(args, capture_output=True, text=True, check=False)
    if check and proc.returncode != 0:
        raise RuntimeError(
            f"Command failed ({proc.returncode}): {' '.join(args)}\n"
            f"STDOUT:\n{proc.stdout}\nSTDERR:\n{proc.stderr}"
        )
    return proc.stdout.strip()


def adb(*args: str, check: bool = True) -> str:
    return run_cmd(["adb", *args], check=check)


def take_screenshot(out_dir: Path, name: str) -> Path:
    out_dir.mkdir(parents=True, exist_ok=True)
    remote = f"/sdcard/{name}"
    local = out_dir / name
    adb("shell", "screencap", "-p", remote)
    adb("pull", remote, str(local))
    adb("shell", "rm", "-f", remote, check=False)
    print(f"[SCREENSHOT] Saved {local} ({local.stat().st_size} bytes)")
    return local


def dump_ui_xml() -> ET.Element:
    remote = "/sdcard/window_dump.xml"
    for attempt in range(4):
        adb("shell", "rm", "-f", remote, check=False)
        proc = subprocess.run(
            ["adb", "shell", "uiautomator", "dump", remote],
            capture_output=True,
            text=True,
            check=False,
        )
        cat = subprocess.run(
            ["adb", "shell", "cat", remote],
            capture_output=True,
            text=True,
            check=False,
        )
        xml_text = cat.stdout.strip()
        if xml_text.startswith("<?xml") and "</hierarchy>" in xml_text:
            return ET.fromstring(xml_text)
        time.sleep(1.0 + attempt * 0.5)
    raise RuntimeError(f"Failed to dump UI hierarchy via uiautomator: {proc.stdout} {proc.stderr}")


def parse_bounds(bounds_str: str) -> tuple[int, int]:
    match = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", bounds_str)
    if not match:
        raise ValueError(f"Invalid bounds: {bounds_str}")
    x1, y1, x2, y2 = (int(g) for g in match.groups())
    return (x1 + x2) // 2, (y1 + y2) // 2


def dismiss_system_dialogs_if_any() -> None:
    try:
        root = dump_ui_xml()
    except Exception:
        return
    for label in ("Wait", "Got it", "Close app"):
        for node in root.iter("node"):
            if node.attrib.get("text") == label:
                cx, cy = parse_bounds(node.attrib["bounds"])
                print(f"[INFO] Dismissing system dialog button '{label}' at ({cx}, {cy})")
                adb("shell", "input", "tap", str(cx), str(cy))
                time.sleep(1.0)
                break


def find_node_center(text_substring: str, timeout_s: float = 12.0) -> tuple[int, int]:
    deadline = time.time() + timeout_s
    target_lower = text_substring.lower()
    last_texts: list[str] = []
    while time.time() < deadline:
        dismiss_system_dialogs_if_any()
        root = dump_ui_xml()
        last_texts = []
        for node in root.iter("node"):
            txt = node.attrib.get("text", "")
            desc = node.attrib.get("content-desc", "")
            if txt:
                last_texts.append(txt)
            if target_lower in txt.lower() or target_lower in desc.lower():
                bounds = node.attrib.get("bounds", "")
                if bounds:
                    return parse_bounds(bounds)
        time.sleep(1.0)
    raise AssertionError(f"UI element '{text_substring}' not found. Visible texts: {last_texts}")


def assert_ui_contains(text_substring: str, timeout_s: float = 10.0) -> None:
    find_node_center(text_substring, timeout_s=timeout_s)
    print(f"[PASS] UI contains '{text_substring}'")


def tap_text(text_substring: str, timeout_s: float = 12.0) -> None:
    cx, cy = find_node_center(text_substring, timeout_s=timeout_s)
    adb("shell", "input", "tap", str(cx), str(cy))
    time.sleep(1.0)


def tap_exact_text(exact_label: str, timeout_s: float = 12.0) -> None:
    deadline = time.time() + timeout_s
    last_texts: list[str] = []
    while time.time() < deadline:
        dismiss_system_dialogs_if_any()
        root = dump_ui_xml()
        last_texts = []
        for node in root.iter("node"):
            txt = node.attrib.get("text", "").strip()
            if txt:
                last_texts.append(txt)
            if txt == exact_label:
                bounds = node.attrib.get("bounds", "")
                if bounds:
                    cx, cy = parse_bounds(bounds)
                    adb("shell", "input", "tap", str(cx), str(cy))
                    time.sleep(0.35)
                    return
        time.sleep(0.8)
    raise AssertionError(f"Exact UI element '{exact_label}' not found. Visible texts: {last_texts}")


def wait_for_package_Ready() -> None:
    adb("wait-for-device")
    for _ in range(30):
        boot = adb("shell", "getprop", "sys.boot_completed", check=False)
        if boot.strip() == "1":
            break
        time.sleep(2.0)
    # Keep screen awake and unlocked during test
    adb("shell", "svc", "power", "stayon", "true", check=False)
    adb("shell", "input", "keyevent", "82", check=False)
    adb("shell", "wm", "dismiss-keyguard", check=False)
    time.sleep(2.0)
    dismiss_system_dialogs_if_any()


def tap_edit_text(index: int, timeout_s: float = 10.0) -> None:
    deadline = time.time() + timeout_s
    while time.time() < deadline:
        root = dump_ui_xml()
        edits = [n for n in root.iter("node") if n.attrib.get("class") == "android.widget.EditText"]
        if len(edits) > index:
            cx, cy = parse_bounds(edits[index].attrib["bounds"])
            adb("shell", "input", "tap", str(cx), str(cy))
            time.sleep(0.6)
            return
        time.sleep(0.8)
    raise AssertionError(f"EditText[{index}] not found on screen")


def hide_keyboard_if_shown() -> None:
    ime_dump = adb("shell", "dumpsys", "input_method", check=False)
    if "mInputShown=true" in ime_dump:
        adb("shell", "input", "keyevent", "4", check=False)
        time.sleep(0.8)


def run_e2e(apk_path: Path, out_dir: Path) -> int:
    print("=== Step 1: Prepare emulator & install APK ===")
    wait_for_package_Ready()
    # Disable soft keyboard popup so Gboard never covers buttons during automated input
    imes = [line.strip() for line in adb("shell", "ime", "list", "-s", check=False).splitlines() if line.strip()]
    for ime in imes:
        adb("shell", "ime", "disable", ime, check=False)
    # Emulators default to 100% AC-plugged, which immediately triggers RemanLock's >=90% unplug alarm!
    # Start in the normal 40%-89% range for UI setup steps, then test 35% and 92% alerts in Steps 7-10.
    adb("shell", "dumpsys", "battery", "unplug")
    adb("shell", "dumpsys", "battery", "set", "level", "65")
    adb("install", "-r", str(apk_path))

    print("=== Step 2: Grant Device Owner via dpm ===")
    dpm_out = adb("shell", "dpm", "set-device-owner", "com.reman.lock/.admin.RemanDeviceAdminReceiver")
    print(f"[DPM] {dpm_out}")
    policy_dump = adb("shell", "dumpsys", "device_policy")
    assert "com.reman.lock" in policy_dump, "com.reman.lock not listed as Device Owner"
    print("[PASS] Device Owner active in dumpsys device_policy")

    # Allow overlay in emulator so background service can also pop full-screen activity over unlocked home
    adb("shell", "appops", "set", "com.reman.lock", "SYSTEM_ALERT_WINDOW", "allow", check=False)

    print("=== Step 3: Verify App Info (KR icon + Uninstall/Force Stop disabled) ===")
    adb(
        "shell",
        "am",
        "start",
        "-a",
        "android.settings.APPLICATION_DETAILS_SETTINGS",
        "-d",
        "package:com.reman.lock",
    )
    time.sleep(3.0)
    dismiss_system_dialogs_if_any()
    take_screenshot(out_dir, "01_android_settings_kr_icon_and_locked_buttons.png")

    print("=== Step 4: First-Start Create Admin PIN ===")
    adb("shell", "am", "start", "-W", "-n", "com.reman.lock/.MainActivity")
    time.sleep(2.0)
    assert_ui_contains("Create Admin PIN")
    take_screenshot(out_dir, "02_first_start_create_pin.png")

    for digit in "2580":
        tap_exact_text(digit)
    tap_exact_text("Next")

    for digit in "2580":
        tap_exact_text(digit)
    tap_exact_text("Create PIN")
    time.sleep(1.5)

    print("=== Step 5: Verify Unlocked 4-Tab Admin Console ===")
    assert_ui_contains("ACTIVE (Device Owner)")
    take_screenshot(out_dir, "03_console_status_tab_device_owner_active.png")

    tap_text("Installers")
    assert_ui_contains("Hide Play Store from employees")
    take_screenshot(out_dir, "04_console_installers_tab.png")

    tap_text("Hide / Remove")
    assert_ui_contains("Hide / Remove Apps")
    take_screenshot(out_dir, "05_console_bloatware_tab.png")

    tap_text("Battery")
    assert_ui_contains("Battery Enforcer (Unstoppable)")
    take_screenshot(out_dir, "06_console_battery_tab.png")

    print("=== Step 6: Verify ON_STOP Auto-Relock on Home -> Reopen ===")
    adb("shell", "input", "keyevent", "3")  # HOME
    time.sleep(1.5)
    adb("shell", "am", "start", "-W", "-n", "com.reman.lock/.MainActivity")
    time.sleep(1.5)
    assert_ui_contains("Enter Admin PIN")
    take_screenshot(out_dir, "07_reopened_app_locked_behind_pin.png")

    print("=== Step 7: Simulate < 40% Unplugged (35%) Battery Alert ===")
    try:
        # Put tablet to lockscreen first so Android 14 triggers fullScreenIntent + turnScreenOn
        adb("shell", "input", "keyevent", "223", check=False)
        time.sleep(1.5)
        adb("shell", "dumpsys", "battery", "unplug")
        adb("shell", "dumpsys", "battery", "set", "level", "35")
        time.sleep(4.0)
        adb("shell", "input", "keyevent", "224", check=False)  # Ensure display awake for screencap
        time.sleep(1.0)

        notif_dump = adb("shell", "dumpsys", "notification", "--noredact")
        assert "Plug In Charger (35%)" in notif_dump, "Expected 35% charge alarm notification not posted"
        print("[PASS] 35% ongoing charge alarm notification verified")

        try:
            assert_ui_contains("PLUG IN CHARGER NOW", timeout_s=4.0)
        except AssertionError:
            adb("shell", "cmd", "statusbar", "expand-notifications", check=False)
            time.sleep(1.5)
            assert_ui_contains("Plug In Charger (35%)", timeout_s=6.0)
        take_screenshot(out_dir, "08_battery_35_unplugged_must_charge_alert.png")
        adb("shell", "cmd", "statusbar", "collapse", check=False)

        print("=== Step 8: Plug in Charger -> Verify Instant Dismissal ===")
        adb("shell", "dumpsys", "battery", "set", "ac", "1")
        time.sleep(2.5)
        notif_after_plug = adb("shell", "dumpsys", "notification", "--noredact")
        assert "Plug In Charger" not in notif_after_plug, "Charge alert should clear immediately when plugged in"
        print("[PASS] Charge alert cleared immediately upon plugging in")

        print("=== Step 9: Simulate >= 90% Plugged In (92%) Unplug Alert ===")
        adb("shell", "input", "keyevent", "223", check=False)
        time.sleep(1.5)
        adb("shell", "dumpsys", "battery", "set", "level", "92")
        time.sleep(4.0)
        adb("shell", "input", "keyevent", "224", check=False)
        time.sleep(1.0)

        notif_high = adb("shell", "dumpsys", "notification", "--noredact")
        assert "Unplug Charger (92%)" in notif_high, "Expected 92% unplug alarm notification not posted"
        print("[PASS] 92% ongoing unplug alarm notification verified")

        try:
            assert_ui_contains("UNPLUG CHARGER NOW", timeout_s=4.0)
        except AssertionError:
            adb("shell", "cmd", "statusbar", "expand-notifications", check=False)
            time.sleep(1.5)
            assert_ui_contains("Unplug Charger (92%)", timeout_s=6.0)
        take_screenshot(out_dir, "09_battery_92_plugged_must_unplug_alert.png")
        adb("shell", "cmd", "statusbar", "collapse", check=False)

        print("=== Step 10: Unplug Charger -> Verify Instant Dismissal ===")
        adb("shell", "dumpsys", "battery", "unplug")
        time.sleep(2.5)
        notif_after_unplug = adb("shell", "dumpsys", "notification", "--noredact")
        assert "Unplug Charger" not in notif_after_unplug, "Unplug alert should clear immediately when unplugged"
        print("[PASS] Unplug alert cleared immediately upon unplugging")
    finally:
        adb("shell", "dumpsys", "battery", "reset", check=False)
        for ime in imes:
            adb("shell", "ime", "enable", ime, check=False)

    print("\nALL EMULATOR E2E CHECKS PASSED.")
    return 0


def main() -> int:
    parser = argparse.ArgumentParser(description="Run RemanLock Android Emulator E2E suite.")
    parser.add_argument("--apk", type=Path, required=True, help="Path to APK under test.")
    parser.add_argument("--out-dir", type=Path, default=Path("emulator-screenshots"), help="Screenshot directory.")
    args = parser.parse_args()
    if not args.apk.is_file():
        raise FileNotFoundError(f"APK not found: {args.apk}")
    return run_e2e(args.apk, args.out_dir)


if __name__ == "__main__":
    raise SystemExit(main())
