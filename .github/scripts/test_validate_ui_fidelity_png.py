#!/usr/bin/env python3
"""Unit tests for validate_ui_fidelity_png.py."""

from pathlib import Path
import struct
import tempfile
import unittest

from validate_ui_fidelity_png import PNG_SIGNATURE, validate_directory, validate_png


def make_fake_png(width: int = 1080, height: int = 1920, padding: int = 4200) -> bytes:
    ihdr = struct.pack(">IIBBBBB", width, height, 8, 6, 0, 0, 0)
    ihdr_chunk = struct.pack(">I", len(ihdr)) + b"IHDR" + ihdr + b"\x00\x00\x00\x00"
    idat_chunk = struct.pack(">I", padding) + b"IDAT" + (b"\x01" * padding) + b"\x00\x00\x00\x00"
    iend_chunk = struct.pack(">I", 0) + b"IEND" + b"\x00\x00\x00\x00"
    return PNG_SIGNATURE + ihdr_chunk + idat_chunk + iend_chunk


class ValidateUiFidelityPngTest(unittest.TestCase):
    def test_accepts_valid_png(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "dashboard-light.png"
            path.write_bytes(make_fake_png())
            self.assertEqual((1080, 1920), validate_png(path))

    def test_rejects_ascii_error_output(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "dashboard-light.png"
            path.write_text("run-as: package not debuggable\n" * 200, encoding="utf-8")
            with self.assertRaises(ValueError):
                validate_png(path)

    def test_rejects_missing_file_in_directory(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            with self.assertRaises(ValueError):
                validate_directory(Path(tmp), expected=["dashboard-light.png"])

    def test_rejects_tiny_dimensions(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "tiny.png"
            path.write_bytes(make_fake_png(width=64, height=64))
            with self.assertRaises(ValueError):
                validate_png(path)


if __name__ == "__main__":
    unittest.main()
