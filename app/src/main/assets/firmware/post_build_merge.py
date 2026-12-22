# post_build_merge.py
# Merges ESP32 bootloader, partitions, boot_app0, and application binary into
# a single flashable file at offset 0x0 for https://espressif.github.io/esptool-js/
Import("env")
import os
import subprocess

def merge_bin(source, target, env):
    build_dir = env.subst("$BUILD_DIR")
    env_name = env.subst("$PIOENV")
    bootloader = os.path.join(build_dir, "bootloader.bin")
    partitions = os.path.join(build_dir, "partitions.bin")
    firmware = os.path.join(build_dir, "firmware.bin")
    platform = env.PioPlatform()
    framework_dir = platform.get_package_dir("framework-arduinoespressif32")
    boot_app0 = os.path.join(framework_dir, "tools", "partitions", "boot_app0.bin")
    output = os.path.join(env.subst("$PROJECT_DIR"), f"CYD_MapMirror_{env_name}_0x0.bin")

    cmd = [
        env.subst("$PYTHONEXE"), "-m", "esptool",
        "--chip", "esp32",
        "merge_bin",
        "-o", output,
        "--flash_mode", "dio",
        "--flash_freq", "40m",
        "--flash_size", "4MB",
        "0x1000", bootloader,
        "0x8000", partitions,
        "0xe000", boot_app0,
        "0x10000", firmware,
    ]
    print(f"\n[CYD MapHUD] Merging single 0x0 binary -> {output}")
    res = subprocess.run(cmd, check=False)
    if res.returncode == 0:
        size_kb = os.path.getsize(output) // 1024
        print(f"[CYD MapHUD] SUCCESS! Flash {output} ({size_kb} KB) at address 0x0 via esptool-js")
    else:
        print("[CYD MapHUD] Merge failed. Ensure esptool is installed (pip install esptool).")

env.AddPostAction("$BUILD_DIR/${PROGNAME}.bin", merge_bin)
