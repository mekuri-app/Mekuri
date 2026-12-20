#!/usr/bin/env python3
"""Summarize Android instrumentation XML for a single Macrobenchmark invocation."""

from __future__ import annotations

import argparse
import sys
import xml.etree.ElementTree as ET
from pathlib import Path


def inspect_reports(root: Path, expected_class: str, expected_method: str) -> tuple[int, list[str]]:
    reports = sorted(root.rglob("*.xml")) if root.exists() else []
    details: list[str] = []
    matching: list[tuple[Path, ET.Element]] = []

    for report in reports:
        try:
            tree = ET.parse(report)
        except ET.ParseError as error:
            details.append(f"Malformed XML report {report}: {error}")
            continue

        for suite in tree.iter("testsuite"):
            for case in suite.iter("testcase"):
                class_name = case.get("classname", suite.get("name", ""))
                case_name = case.get("name", "")
                details.append(f"{report}: {class_name}#{case_name}")
                for result in case:
                    if result.tag in {"failure", "error"}:
                        message = result.get("message", "").strip()
                        trace = (result.text or "").strip()
                        details.append(
                            f"{result.tag.upper()} {class_name}#{case_name}: {message}\n{trace[:8000]}"
                        )
                if class_name == expected_class and case_name == expected_method:
                    matching.append((report, case))

    if not reports:
        details.append(f"No instrumentation XML reports found under {root}")

    if not matching:
        details.append(f"Expected test not recorded: {expected_class}#{expected_method}")
        return 1, details

    if any(case.find("failure") is not None or case.find("error") is not None for _, case in matching):
        details.append(f"Expected test reported a failure: {expected_class}#{expected_method}")
        return 1, details

    if all(case.find("skipped") is not None for _, case in matching):
        details.append(f"Expected test was skipped: {expected_class}#{expected_method}")
        return 1, details

    details.append(f"Confirmed instrumentation test passed: {expected_class}#{expected_method}")
    return 0, details


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", type=Path, required=True)
    parser.add_argument("--class-name", required=True)
    parser.add_argument("--method", required=True)
    parser.add_argument("--output", type=Path)
    args = parser.parse_args()

    status, details = inspect_reports(args.root, args.class_name, args.method)
    text = "\n".join(details) + "\n"
    if args.output:
        args.output.parent.mkdir(parents=True, exist_ok=True)
        args.output.write_text(text, encoding="utf-8")
    print(text, end="")
    return status


if __name__ == "__main__":
    sys.exit(main())
