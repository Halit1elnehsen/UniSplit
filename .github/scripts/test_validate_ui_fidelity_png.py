#!/usr/bin/env python3
"""Regression unit tests for validate_ui_fidelity_png.py (CRC32, zlib, unfiltering, motion)."""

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
    bpp = 4
    row_bytes = width * bpp
    plain_row = bytes([fill_byte]) * row_bytes
    rows_out = bytearray()
    prev_row = bytes(row_bytes)
    for _ in range(height):
        rows_out.append(filter_byte)
        if filter_byte == 0:
            rows_out.extend(plain_row)
        elif filter_byte == 1:
            for i in range(row_bytes):
                left = plain_row[i - bpp] if i >= bpp else 0
                rows_out.append((plain_row[i] - left) & 0xFF)
        elif filter_byte == 2:
            for i in range(row_bytes):
                rows_out.append((plain_row[i] - prev_row[i]) & 0xFF)
        else:
            rows_out.extend(plain_row)
        prev_row = plain_row
    compressed = zlib.compress(bytes(rows_out))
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

    def test_same_image_with_different_png_filters_is_not_motion(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            tmp_path = Path(tmp)
            filter_none = tmp_path / "f0.png"
            filter_sub = tmp_path / "f1.png"
            filter_up = tmp_path / "f2.png"
            raw_f0 = make_valid_png(fill_byte=0x55, filter_byte=0)
            raw_f1 = make_valid_png(fill_byte=0x55, filter_byte=1)
            raw_f2 = make_valid_png(fill_byte=0x55, filter_byte=2)
            self.assertNotEqual(raw_f0, raw_f1)
            self.assertNotEqual(raw_f0, raw_f2)
            filter_none.write_bytes(raw_f0)
            filter_sub.write_bytes(raw_f1)
            filter_up.write_bytes(raw_f2)

            _, _, pix0 = decode_and_validate_png(filter_none)
            _, _, pix1 = decode_and_validate_png(filter_sub)
            _, _, pix2 = decode_and_validate_png(filter_up)
            self.assertEqual(pix0, pix1)
            self.assertEqual(pix0, pix2)
            with self.assertRaisesRegex(ValueError, "visually identical"):
                validate_animation_sequences(
                    {"f0.png": pix0, "f1.png": pix1, "f2.png": pix2},
                    (("f0.png", "f1.png", "f2.png"),),
                )

    def test_animation_sequence_requires_every_keyframe_distinct(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            tmp_path = Path(tmp)
            a = tmp_path / "a.png"
            b = tmp_path / "b.png"
            c = tmp_path / "c.png"
            a.write_bytes(make_valid_png(fill_byte=10))
            b.write_bytes(make_valid_png(fill_byte=50))
            c.write_bytes(make_valid_png(fill_byte=90))
            _, _, dec_a = decode_and_validate_png(a)
            _, _, dec_b = decode_and_validate_png(b)
            _, _, dec_c = decode_and_validate_png(c)
            notes = validate_animation_sequences(
                {"a.png": dec_a, "b.png": dec_b, "c.png": dec_c},
                (("a.png", "b.png", "c.png"),),
            )
            self.assertEqual(1, len(notes))
            with self.assertRaisesRegex(ValueError, "visually identical"):
                validate_animation_sequences(
                    {"a.png": dec_a, "b.png": dec_a, "c.png": dec_c},
                    (("a.png", "b.png", "c.png"),),
                )


if __name__ == "__main__":
    unittest.main()
