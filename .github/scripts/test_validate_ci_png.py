from __future__ import annotations

import binascii
import struct
import tempfile
import unittest
import zlib
from pathlib import Path

from validate_ci_png import validate_png, validate_screenshot_directory


def chunk(name: bytes, payload: bytes) -> bytes:
    checksum = binascii.crc32(name + payload) & 0xFFFFFFFF
    return struct.pack(">I", len(payload)) + name + payload + struct.pack(">I", checksum)


def one_pixel_png() -> bytes:
    header = struct.pack(">IIBBBBB", 1, 1, 8, 6, 0, 0, 0)
    pixels = zlib.compress(b"\x00\x18\x7a\xb4\xff")
    return (
        b"\x89PNG\r\n\x1a\n"
        + chunk(b"IHDR", header)
        + chunk(b"IDAT", pixels)
        + chunk(b"IEND", b"")
    )


class ValidateCiPngTest(unittest.TestCase):
    def test_accepts_complete_decodable_png(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "pixel.png"
            path.write_bytes(one_pixel_png())
            self.assertEqual((1, 1), validate_png(path))

    def test_rejects_adb_error_text_with_png_extension(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "auth-dark.png"
            path.write_text("adb: failed to run as package", encoding="utf-8")
            with self.assertRaisesRegex(ValueError, "signature"):
                validate_png(path)

    def test_rejects_bad_chunk_crc(self) -> None:
        content = bytearray(one_pixel_png())
        content[-5] ^= 0xFF
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "bad-crc.png"
            path.write_bytes(content)
            with self.assertRaisesRegex(ValueError, "CRC"):
                validate_png(path)

    def test_rejects_invalid_image_data(self) -> None:
        header = struct.pack(">IIBBBBB", 1, 1, 8, 6, 0, 0, 0)
        content = (
            b"\x89PNG\r\n\x1a\n"
            + chunk(b"IHDR", header)
            + chunk(b"IDAT", b"not-zlib")
            + chunk(b"IEND", b"")
        )
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "bad-data.png"
            path.write_bytes(content)
            with self.assertRaisesRegex(ValueError, "image data"):
                validate_png(path)

    def test_requires_every_expected_screenshot(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            Path(directory, "auth-light.png").write_bytes(one_pixel_png())
            with self.assertRaisesRegex(ValueError, "missing"):
                validate_screenshot_directory(Path(directory))

    def test_accepts_exact_complete_screenshot_set(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            for name in (
                "auth-light.png",
                "auth-dark.png",
                "auth-otp-light.png",
                "auth-otp-dark.png",
                "auth-password-error-start.png",
                "auth-password-error-middle.png",
                "auth-password-error-end.png",
                "auth-otp-error-start.png",
                "auth-otp-error-middle.png",
                "auth-otp-error-end.png",
                "dashboard-light.png",
                "dashboard-dark.png",
            ):
                Path(directory, name).write_bytes(one_pixel_png())

            results = validate_screenshot_directory(Path(directory))

        self.assertEqual(12, len(results))
        self.assertTrue(all((width, height) == (1, 1) for _, width, height in results))


if __name__ == "__main__":
    unittest.main()
