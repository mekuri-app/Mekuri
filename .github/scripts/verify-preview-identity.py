#!/usr/bin/env python3
"""Verify the built R7 preview APK exposes the expected Android package identity."""

import os
import re
import subprocess
import sys
from pathlib import Path


def main() -> int:
    sdk = Path(os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT", ""))
    if not sdk.is_dir():
        raise SystemExit("ANDROID_HOME/ANDROID_SDK_ROOT is not set to an installed SDK")

    build_tools = [path for path in (sdk / "build-tools").glob("*") if path.name[0].isdigit()]
    latest_build_tools = max(build_tools, key=lambda path: tuple(map(int, re.findall(r"\d+", path.name))), default=None)
    aapt = latest_build_tools / "aapt" if latest_build_tools is not None else None
    if aapt is not None and not aapt.is_file():
        aapt = None
    if aapt is None:
        raise SystemExit(f"No aapt executable found under {sdk / 'build-tools'}")

    apks = sorted(Path("app/build/outputs/apk/preview").glob("*.apk"))
    if not apks:
        raise SystemExit("No preview APKs found; assemblePreview must run first")

    for apk in apks:
        output = subprocess.check_output([str(aapt), "dump", "badging", str(apk)], text=True)
        match = re.search(
            r"^package: name='([^']+)' versionCode='([^']+)' versionName='([^']*)'",
            output,
            re.MULTILINE,
        )
        if match is None:
            raise SystemExit(f"Could not read package identity from {apk}")

        package_name, version_code, version_name = match.groups()
        if package_name != "app.mekka.beta":
            raise SystemExit(f"Unexpected preview package id in {apk}: {package_name}")
        if version_code != "7":
            raise SystemExit(f"Expected preview versionCode 7 in {apk}, got {version_code}")
        if version_name.split("-", maxsplit=1)[0] != "0.1.7":
            raise SystemExit(f"Expected preview versionName base 0.1.7 in {apk}, got {version_name}")
        print(f"{apk}: {package_name}, versionCode={version_code}, versionName={version_name}; About label: Beta v0.1.7")

    return 0


if __name__ == "__main__":
    sys.exit(main())
