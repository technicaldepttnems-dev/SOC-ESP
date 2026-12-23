# post_build_merge.py
# Merges ESP32 bootloader, partitions, boot_app0, and application binary into
# a single flashable file at offset 0x0 for https://espressif.github.io/esptool-js/
Import("env")
import os
import shutil
import subprocess

def merge_bin(source, target, env):
    build_dir = env.subst("$BUILD_DIR")
    env_name = env.subst("$PIOENV")
    project_dir = env.subst("$PROJECT_DIR")
    bootloader = os.path.join(build_dir, "bootloader.bin")
    partitions = os.path.join(build_dir, "partitions.bin")
    firmware = os.path.join(build_dir, "firmware.bin")
    platform = env.PioPlatform()
    framework_dir = platform.get_package_dir("framework-arduinoespressif32")
    boot_app0 = os.path.join(framework_dir, "tools", "partitions", "boot_app0.bin")
    output_0x0 = os.path.join(project_dir, f"CYD_MapMirror_{env_name}_0x0.bin")
    output_ota = os.path.join(project_dir, f"CYD_MapMirror_{env_name}_ota.bin")

    # 1. Copy app-only firmware for wireless BLE OTA updates from the phone
    if os.path.exists(firmware):
        shutil.copy2(firmware, output_ota)
        ota_kb = os.path.getsize(output_ota) // 1024
        print(f"\n[CYD MapHUD] OTA binary ready -> {output_ota} ({ota_kb} KB)")

    # 2. Merge single 0x0 image (flash once via esptool-js to install min_spiffs dual-OTA layout)
    cmd = [
        env.subst("$PYTHONEXE"), "-m", "esptool",
        "--chip", "esp32",
        "merge_bin",
        "-o", output_0x0,
        "--flash_mode", "dio",
        "--flash_freq", "40m",
        "--flash_size", "4MB",
        "0x1000", bootloader,
        "0x8000", partitions,
        "0xe000", boot_app0,
        "0x10000", firmware,
    ]
    print(f"[CYD MapHUD] Merging single 0x0 binary -> {output_0x0}")
    res = subprocess.run(cmd, check=False)
    if res.returncode == 0:
        size_kb = os.path.getsize(output_0x0) // 1024
        print(f"[CYD MapHUD] SUCCESS! Flash {output_0x0} ({size_kb} KB) at 0x0 once, then use *_ota.bin over BLE!")
    else:
        print("[CYD MapHUD] Merge failed. Ensure esptool is installed (pip install esptool).")

env.AddPostAction("$BUILD_DIR/${PROGNAME}.bin", merge_bin)
