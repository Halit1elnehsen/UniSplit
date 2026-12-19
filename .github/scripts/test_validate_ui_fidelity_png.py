#!/usr/bin/env python3
"""Regression unit tests for validate_ui_fidelity_png.py (CRC32, zlib, scanlines, motion)."""

from __future__ import annotations

import binascii
from pathlib import Path
import struct
import tempfile
import unittest
import zlib

from validate_ui_fidelity_png import (
    PNG_SIGNATURE,
    decode_and_validate_png,
    validate_animation_sequences,
    validate_directory,
    validate_png,
)


def _chunk(chunk_type: bytes, data: bytes) -> bytes:
    crc = binascii.crc32(chunk_type + data) & 0xFFFFFFFF
    return struct.pack(">I", len(data)) + chunk_type + data + struct.pack(">I", crc)


def make_valid_png(
    width: int = 8,
    height: int = 8,
    fill_byte: int = 0x20,
    filter_byte: int = 0,
) -> bytes:
    ihdr = struct.pack(">IIBBBBB", width, height, 8, 6, 0, 0, 0)
    row = bytes([filter_byte]) + bytes([fill_byte]) * (width * 4)
    raw = row * height
    compressed = zlib.compress(raw)
    return PNG_SIGNATURE + _chunk(b"IHDR", ihdr) + _chunk(b"IDAT", compressed) + _chunk(b"IEND", b"")


class ValidateUiFidelityPngTest(unittest.TestCase):
    def test_accepts_valid_png(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "dashboard-light.png"
            path.write_bytes(make_valid_png(16, 24))
            self.assertEqual((16, 24), validate_png(path))

    def test_rejects_ascii_error_output(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "dashboard-light.png"
            path.write_text("run-as: package not debuggable\n", encoding="utf-8")
            with self.assertRaisesRegex(ValueError, "invalid PNG signature"):
                validate_png(path)

    def test_rejects_bad_crc(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            raw = bytearray(make_valid_png())
            raw[20] ^= 0xFF
            path = Path(tmp) / "bad-crc.png"
            path.write_bytes(bytes(raw))
            with self.assertRaisesRegex(ValueError, "invalid CRC"):
                validate_png(path)

    def test_rejects_corrupted_zlib_idat(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            ihdr = struct.pack(">IIBBBBB", 8, 8, 8, 6, 0, 0, 0)
            bad_png = (
                PNG_SIGNATURE
                + _chunk(b"IHDR", ihdr)
                + _chunk(b"IDAT", b"not-a-valid-zlib-stream")
                + _chunk(b"IEND", b"")
            )
            path = Path(tmp) / "bad-idat.png"
            path.write_bytes(bad_png)
            with self.assertRaisesRegex(ValueError, "invalid PNG image data"):
                validate_png(path)

    def test_rejects_invalid_scanline_filter(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "bad-filter.png"
            path.write_bytes(make_valid_png(filter_byte=9))
            with self.assertRaisesRegex(ValueError, "invalid PNG scanline filter"):
                validate_png(path)

    def test_rejects_trailing_bytes_after_iend(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "trailing.png"
            path.write_bytes(make_valid_png() + b"extra")
            with self.assertRaisesRegex(ValueError, "trailing bytes after IEND"):
                validate_png(path)

    def test_rejects_missing_or_unexpected_files(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            tmp_path = Path(tmp)
            (tmp_path / "extra.png").write_bytes(make_valid_png())
            with self.assertRaisesRegex(ValueError, "invalid screenshot set"):
                validate_directory(tmp_path, expected=["dashboard-light.png"], check_animations=False)

    def test_animation_sequence_requires_visual_motion(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            tmp_path = Path(tmp)
            a = tmp_path / "a.png"
            b = tmp_path / "b.png"
            c = tmp_path / "c.png"
            a.write_bytes(make_valid_png(fill_byte=10))
            b.write_bytes(make_valid_png(fill_byte=10))
            c.write_bytes(make_valid_png(fill_byte=90))
            _, _, dec_a = decode_and_validate_png(a)
            _, _, dec_b = decode_and_validate_png(b)
            _, _, dec_c = decode_and_validate_png(c)
            with self.assertRaisesRegex(ValueError, "visually identical"):
                validate_animation_sequences({"a.png": dec_a, "b.png": dec_b}, (("a.png", "b.png"),))
            notes = validate_animation_sequences(
                {"a.png": dec_a, "c.png": dec_c}, (("a.png", "c.png"),)
            )
            self.assertEqual(1, len(notes))


if __name__ == "__main__":
    unittest.main()
