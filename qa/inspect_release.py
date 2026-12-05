#!/usr/bin/env python3
"""Check release outputs: per-ABI APKs carry exactly their ABI's engines, the Play
bundle has every ABI and no all-files storage permission, and (when signing is
configured) every output verifies with apksigner/jarsigner."""
import argparse
import glob
import os
from pathlib import Path
import shutil
import subprocess
import zipfile

ABIS = ("arm64-v8a", "armeabi-v7a", "x86", "x86_64")
ENGINES = ("stockfish", "rodent4", "patricia")
PERMISSION = "android.permission.MANAGE_EXTERNAL_STORAGE"


def libs(names, prefix):
    found = {}
    for name in names:
        if name.startswith(prefix) and name.endswith(".so"):
            abi, lib = name[len(prefix):].split("/", 1)
            found.setdefault(abi, set()).add(lib)
    return found


def mentions_permission(data):
    """Binary-XML (UTF-16) and protobuf (UTF-8) manifests store the name as a string."""
    return PERMISSION.encode() in data or PERMISSION.encode("utf-16-le") in data


def apksigner():
    tools = sorted(glob.glob(os.path.join(os.environ.get("ANDROID_HOME", "/opt/android-sdk"),
                                          "build-tools", "*", "apksigner")))
    return tools[-1] if tools else shutil.which("apksigner")


def check(apk_dir, bundle, signed):
    apks = sorted(Path(apk_dir).glob("*.apk"))
    assert apks, f"no APKs in {apk_dir}"
    by_abi = {}
    for apk in apks:
        with zipfile.ZipFile(apk) as z:
            found = libs(z.namelist(), "lib/")
            assert mentions_permission(z.read("AndroidManifest.xml")), \
                f"{apk.name}: GitHub release keeps optional all-files access"
        key = "universal" if "universal" in apk.name else next((a for a in ABIS if f"-{a}-" in apk.name), None)
        assert key, f"unexpected APK {apk.name}"
        by_abi[key] = found
        expected = ABIS if key == "universal" else (key,)
        assert set(found) == set(expected), f"{apk.name}: ABIs {sorted(found)} != {sorted(expected)}"
        for abi in expected:
            for engine in ENGINES:
                assert f"lib{engine}.so" in found[abi], f"{apk.name}: missing {abi} {engine}"
        print(f"{apk.name}: {', '.join(sorted(found))}")
    assert set(by_abi) == set(ABIS) | {"universal"}, f"APK set incomplete: {sorted(by_abi)}"

    with zipfile.ZipFile(bundle) as z:
        names = z.namelist()
        found = libs(names, "base/lib/")
        assert set(found) == set(ABIS), f"bundle ABIs {sorted(found)}"
        for abi in ABIS:
            for engine in ENGINES:
                assert f"lib{engine}.so" in found[abi], f"bundle: missing {abi} {engine}"
        manifest = z.read("base/manifest/AndroidManifest.xml")
        assert not mentions_permission(manifest), "Play bundle must not request all-files access"
        assert "base/assets/nn-1a298aa575a0.nnue" in names, "bundle lacks the Stockfish network"
        # Play builds the device APKs from the bundle; the network must stay
        # uncompressed there too, or the app falls back to an extracted copy.
        assert b"[nN][nN][uU][eE]" in z.read("BundleConfig.pb"), \
            "bundle config does not keep .nnue uncompressed (androidResources.noCompress)"
    print(f"{Path(bundle).name}: {', '.join(ABIS)}; no all-files access; network stored uncompressed")

    if signed:
        tool = apksigner()
        assert tool, "apksigner not found"
        for apk in apks:
            subprocess.run([tool, "verify", "--min-sdk-version", "21", str(apk)], check=True)
        subprocess.run(["jarsigner", "-verify", "-strict", str(bundle)], check=True,
                       stdout=subprocess.DEVNULL)
        print("signatures verified")
    else:
        print("unsigned build: signatures not checked")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apk-dir", required=True)
    parser.add_argument("--bundle", required=True)
    parser.add_argument("--signed", choices=["true", "false"], default="false")
    args = parser.parse_args()
    check(args.apk_dir, args.bundle, args.signed == "true")
