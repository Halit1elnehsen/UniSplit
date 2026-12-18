#!/usr/bin/env python3
"""Validates that all expected UI Fidelity Compose screenshots are real PNG images."""

from pathlib import Path
import struct
import sys

PNG_SIGNATURE = b"\x89PNG\r\n\x1a\n"
MIN_BYTES = 4096
MIN_WIDTH = 300
MIN_HEIGHT = 500

EXPECTED_FILES = [
    "house-none-light.png",
    "house-none-dark.png",
    "house-create-light.png",
    "house-create-dark.png",
    "house-join-light.png",
    "house-join-dark.png",
    "house-manage-light.png",
    "house-manage-dark.png",
    "dashboard-light.png",
    "dashboard-dark.png",
    "dashboard-ar-rtl-light.png",
    "expenses-list-light.png",
    "expenses-list-dark.png",
    "expense-form-light.png",
    "expense-form-dark.png",
    "expense-form-ar-rtl-light.png",
    "expense-detail-light.png",
    "expense-detail-dark.png",
    "debts-list-light.png",
    "debts-list-dark.png",
    "debts-list-ar-rtl-light.png",
    "debt-detail-light.png",
    "debt-detail-dark.png",
    "payments-list-light.png",
    "payments-list-dark.png",
    "payment-form-light.png",
    "payment-form-dark.png",
    "payment-correction-light.png",
    "payment-correction-dark.png",
    "reports-light.png",
    "reports-dark.png",
    "notifications-light.png",
    "notifications-dark.png",
    "profile-light.png",
    "profile-dark.png",
    "profile-ar-rtl-light.png",
    "skeleton-light.png",
    "skeleton-dark.png",
]


def validate_png(path: Path) -> tuple[int, int]:
    if not path.is_file():
        raise ValueError(f"Missing screenshot: {path.name}")
    data = path.read_bytes()
    if len(data) < MIN_BYTES:
        raise ValueError(f"{path.name}: file too small ({len(data)} bytes)")
    if not data.startswith(PNG_SIGNATURE):
        raise ValueError(f"{path.name}: invalid PNG signature")
    if len(data) < 24 or data[12:16] != b"IHDR":
        raise ValueError(f"{path.name}: missing IHDR chunk")
    width, height = struct.unpack(">II", data[16:24])
    if width < MIN_WIDTH or height < MIN_HEIGHT:
        raise ValueError(f"{path.name}: unexpected dimensions {width}x{height}")
    if b"IEND" not in data[-16:]:
        raise ValueError(f"{path.name}: missing IEND trailer")
    return width, height


def validate_directory(directory: Path, expected: list[str] | None = None) -> list[str]:
    names = expected if expected is not None else EXPECTED_FILES
    results = []
    for name in names:
        w, h = validate_png(directory / name)
        results.append(f"valid PNG: {name} ({w}x{h})")
    return results


def main(argv: list[str]) -> int:
    if len(argv) != 2:
        print("Usage: validate_ui_fidelity_png.py <screenshots_dir>", file=sys.stderr)
        return 2
    directory = Path(argv[1])
    for line in validate_directory(directory):
        print(line)
    return 0


if __name__ == "__main__":
    raise SystemExit(main(sys.argv))
