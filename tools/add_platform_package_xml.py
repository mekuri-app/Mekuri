#!/usr/bin/env python3
"""Write an SDK package.xml for a platform directory that only ships
source.properties (the AOSP prebuilt layout).

AGP's repository manager reads package.xml when present and falls back to
parsing source.properties otherwise.  Generating package.xml makes the local
SDK look like a regular sdkmanager-installed one.

Usage: add_platform_package_xml.py [platform-dir] [api-level] [ext-level] [rev]
"""
import os
import sys

TEMPLATE = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<ns2:sdk-repository xmlns:ns2="http://schemas.android.com/sdk/android/repo/repository2/03" xmlns:ns3="http://schemas.android.com/sdk/android/repo/addon2/01" xmlns:ns4="http://schemas.android.com/repository/android/common/01" xmlns:ns5="http://schemas.android.com/sdk/android/repo/repository2/03" xmlns:ns6="http://schemas.android.com/sdk/android/repo/sys-img2/01">
  <localPackage path="platforms;android-{api}">
    <type-details xsi:type="ns5:platformDetailsType" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance">
      <api-level>{api}</api-level>
      <extension-level>{ext}</extension-level>
      <base-extension>true</base-extension>
    </type-details>
    <revision><major>{rev}</major></revision>
    <display-name>Android SDK Platform {api}</display-name>
  </localPackage>
</ns2:sdk-repository>
"""


def main() -> int:
    target = sys.argv[1] if len(sys.argv) > 1 else os.path.expanduser(
        "~/Android/Sdk/platforms/android-36")
    api = sys.argv[2] if len(sys.argv) > 2 else "36"
    ext = sys.argv[3] if len(sys.argv) > 3 else "17"
    rev = sys.argv[4] if len(sys.argv) > 4 else "1"

    out = os.path.join(target, "package.xml")
    with open(out, "w", encoding="utf-8") as fh:
        fh.write(TEMPLATE.format(api=api, ext=ext, rev=rev))
    print(f"wrote {out}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
