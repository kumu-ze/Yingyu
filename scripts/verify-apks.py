"""Validate signed APKs after building. Optionally compare an installed 2.x APK."""
import argparse
import hashlib
import os
from pathlib import Path
import re
import struct
import subprocess
import zipfile


def require(condition, message):
    if not condition:
        raise SystemExit(message)


def run(*args):
    result = subprocess.run(list(map(str, args)), capture_output=True, text=True, encoding="utf-8", errors="replace")
    require(result.returncode == 0, f"{args[0]} failed\n{result.stderr}\n{result.stdout[:400]}")
    return result.stdout


def certificate(apksigner, apk):
    result = run(apksigner, "verify", "--print-certs", apk)
    digest = re.search(r"Signer #1 certificate SHA-256 digest: ([a-fA-F0-9]+)", result)
    require(digest, f"{apk}: missing certificate")
    return digest[1].lower()


def load_alignments(elf):
    require(elf[:4] == b"\x7fELF" and elf[5] == 1, "Unexpected native library format")
    is64 = elf[4] == 2
    offset = struct.unpack_from("<Q" if is64 else "<I", elf, 32 if is64 else 28)[0]
    stride, count = struct.unpack_from("<HH", elf, 54 if is64 else 42)
    for i in range(count):
        entry = offset + i * stride
        if struct.unpack_from("<I", elf, entry)[0] == 1:
            yield struct.unpack_from("<Q" if is64 else "<I", elf, entry + (48 if is64 else 28))[0]


def main():
    p = argparse.ArgumentParser()
    p.add_argument("--sdk", default=os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT"))
    p.add_argument("--apk-dir", type=Path, default=Path("E:/Cache/ConnectScreen/apk"))
    p.add_argument("--previous", type=Path)
    p.add_argument("--write-sums", action="store_true")
    args = p.parse_args()
    require(args.sdk, "Use --sdk to specify the Android SDK directory")
    bins = Path(args.sdk) / "build-tools"
    tools = next((bins / v for v in ("35.0.0", "34.0.0") if (bins / v).is_dir()), None)
    require(tools, f"Install Android Build Tools 34 or 35 under {bins}")
    windows = os.name == "nt"
    aapt = tools / ("aapt.exe" if windows else "aapt")
    apksigner = tools / ("apksigner.bat" if windows else "apksigner")
    zipalign = tools / ("zipalign.exe" if windows else "zipalign")
    expected = certificate(apksigner, args.previous) if args.previous else None
    codes = set()
    sums = []
    for name in ("app-mirror-direct.apk", "app-mirror-debug.apk", "app-extend-debug.apk"):
        apk = args.apk_dir / name
        mirror = "mirror" in name
        driver = name == "app-mirror-debug.apk"
        package = "com.connect_screen." + ("mirror" if mirror else "extend")
        digest = certificate(apksigner, apk)
        if mirror:
            expected = expected or digest
            require(digest == expected, f"{name}: signer mismatch")
        info = run(aapt, "dump", "badging", apk)
        metadata = re.search(r"package: name='([^']+)' versionCode='(\d+)' versionName='([^']+)'", info)
        require(metadata and metadata[1] == package, f"{name}: incorrect package")
        label = "映屿" if mirror else "映屿·扩展"
        require(f"application-label:'{label}'" in info, f"{name}: unexpected application label")
        codes.add(metadata[2])
        if name.endswith("-direct.apk"):
            require(metadata[3].endswith("-direct") and "application-debuggable" not in info,
                    "Direct APK must be non-debuggable")
        perms = run(aapt, "dump", "permissions", apk)
        forbidden = {"RECORD_AUDIO", "FOREGROUND_SERVICE_MICROPHONE", "MANAGE_EXTERNAL_STORAGE", "QUERY_ALL_PACKAGES"}
        if mirror:
            forbidden.update({"INTERNET", "ACCESS_NETWORK_STATE", "ACCESS_WIFI_STATE", "READ_EXTERNAL_STORAGE",
                              "WRITE_EXTERNAL_STORAGE", "CHANGE_WIFI_MULTICAST_STATE"})
        for perm in forbidden:
            require(f"android.permission.{perm}'" not in perms, f"{name}: unexpected permission {perm}")
        with zipfile.ZipFile(apk) as z:
            require(z.testzip() is None, f"{name}: CRC error")
            packaged = {n for n in z.namelist() if n.lower().endswith((".spkg", ".apk"))}
            expected_files = {f"assets/{model}-release.spkg" for model in
                              ("ella-dock", "firefly-monitor", "navarro-dock", "ridge-dock")} if driver else set()
            if not mirror:
                expected_files.add("assets/moe.shizuku.privileged.api_1049.apk")
            require(packaged == expected_files, f"{name}: unexpected assets {packaged ^ expected_files}")
            libs = {n for n in z.namelist() if n.endswith(".so")}
            allowed = {f"lib/{abi}/lib{lib}.so" for abi in ("arm64-v8a", "armeabi-v7a")
                       for lib in ("AndroidDLM", "DisplayLinkManager", "usb_android")} if driver else set()
            require(libs == allowed, f"{name}: unexpected native library set {libs ^ allowed}")
            profile_found = False
            for entry in z.namelist():
                require(not re.search(r"moonlight|sunshine|\.(pem|key|p12|jks|keystore)$", entry, re.I),
                        f"{name}: unexpected file {entry}")
                if entry.endswith(".dex"):
                    dex = z.read(entry)
                    profile_found |= b"https://github.com/kumu-ze" in dex
                    require(not re.search(rb"moonlight|sunshine|gamestream", dex, re.I),
                            f"{name}: retired streaming code present")
                    require(not re.search(rb"com/connect_screen/(mirror/AboutActivity|extend/AboutFragment);"
                                          rb"|connect-screen\.com|577902537|mqqopensdkapi://", dex),
                            f"{name}: removed About screen or social link present")
            require(profile_found, f"{name}: missing maintainer profile")
            for lib in sorted(libs):
                page = min(load_alignments(z.read(lib)))
                print(f"  {lib} PT_LOAD alignment {page} bytes")
        run(zipalign, "-c", "4", apk)
        if tools.name == "35.0.0" and not driver:
            run(zipalign, "-c", "-P", "16", "4", apk)
        checksum = hashlib.sha256(apk.read_bytes()).hexdigest()
        sums.append(f"{checksum}  {name}\n")
        print(f"{name}: {metadata[3]} ({metadata[2]}) {apk.stat().st_size} bytes cert={digest}")
    require(len(codes) == 1, "APK version codes differ")
    if args.write_sums:
        (args.apk_dir / "SHA256SUMS.txt").write_bytes("".join(sums).encode("ascii"))
    print("APK verification passed")


if __name__ == "__main__":
    main()
