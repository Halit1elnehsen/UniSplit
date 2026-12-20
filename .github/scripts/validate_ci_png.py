from __future__ import annotations

import binascii
import struct
import sys
import zlib
from pathlib import Path

PNG_SIGNATURE = b"\x89PNG\r\n\x1a\n"
MAX_DIMENSION = 16_384
MAX_DECODED_BYTES = 256 * 1024 * 1024
EXPECTED_SCREENSHOTS = (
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
)
CRITICAL_CHUNKS = {b"IHDR", b"PLTE", b"IDAT", b"IEND"}
CHANNELS_BY_COLOR_TYPE = {0: 1, 2: 3, 3: 1, 4: 2, 6: 4}
VALID_BIT_DEPTHS = {
    0: {1, 2, 4, 8, 16},
    2: {8, 16},
    3: {1, 2, 4, 8},
    4: {8, 16},
    6: {8, 16},
}
ADAM7_PASSES = (
    (0, 0, 8, 8),
    (4, 0, 8, 8),
    (0, 4, 4, 8),
    (2, 0, 4, 4),
    (0, 2, 2, 4),
    (1, 0, 2, 2),
    (0, 1, 1, 2),
)


def _pass_size(full_size: int, start: int, step: int) -> int:
    if full_size <= start:
        return 0
    return (full_size - start + step - 1) // step


def _scanline_sizes(width: int, height: int, bits_per_pixel: int, interlace: int) -> list[int]:
    passes = ((0, 0, 1, 1),) if interlace == 0 else ADAM7_PASSES
    sizes = []
    for x_start, y_start, x_step, y_step in passes:
        pass_width = _pass_size(width, x_start, x_step)
        pass_height = _pass_size(height, y_start, y_step)
        if pass_width and pass_height:
            row_bytes = (pass_width * bits_per_pixel + 7) // 8
            sizes.extend([row_bytes + 1] * pass_height)
    return sizes


def validate_png(path: Path) -> tuple[int, int]:
    try:
        data = path.read_bytes()
    except OSError as error:
        raise ValueError(f"cannot read {path.name}: {error}") from error
    if not data.startswith(PNG_SIGNATURE):
        raise ValueError(f"{path.name}: invalid PNG signature")

    offset = len(PNG_SIGNATURE)
    width = height = bit_depth = color_type = interlace = None
    palette_length = None
    idat_chunks = []
    seen_ihdr = False
    seen_idat = False
    idat_closed = False
    seen_iend = False

    while offset < len(data):
        if offset + 8 > len(data):
            raise ValueError(f"{path.name}: truncated chunk header")
        chunk_length = struct.unpack_from(">I", data, offset)[0]
        chunk_type = data[offset + 4 : offset + 8]
        chunk_start = offset + 8
        chunk_end = chunk_start + chunk_length
        if chunk_end + 4 > len(data):
            raise ValueError(f"{path.name}: truncated {chunk_type!r} chunk")
        chunk_data = data[chunk_start:chunk_end]
        expected_crc = struct.unpack_from(">I", data, chunk_end)[0]
        actual_crc = binascii.crc32(chunk_type + chunk_data) & 0xFFFFFFFF
        if actual_crc != expected_crc:
            raise ValueError(f"{path.name}: invalid CRC in {chunk_type.decode('ascii', 'replace')} chunk")

        if not seen_ihdr and chunk_type != b"IHDR":
            raise ValueError(f"{path.name}: IHDR is not the first chunk")
        if chunk_type not in CRITICAL_CHUNKS and not (chunk_type[0] & 0x20):
            raise ValueError(f"{path.name}: unknown critical chunk {chunk_type!r}")

        if chunk_type == b"IHDR":
            if seen_ihdr or chunk_length != 13:
                raise ValueError(f"{path.name}: invalid IHDR chunk")
            width, height, bit_depth, color_type, compression, filter_method, interlace = struct.unpack(
                ">IIBBBBB", chunk_data
            )
            if not 0 < width <= MAX_DIMENSION or not 0 < height <= MAX_DIMENSION:
                raise ValueError(f"{path.name}: invalid image dimensions {width}x{height}")
            if bit_depth not in VALID_BIT_DEPTHS.get(color_type, set()):
                raise ValueError(f"{path.name}: invalid bit depth/color type")
            if compression != 0 or filter_method != 0 or interlace not in (0, 1):
                raise ValueError(f"{path.name}: unsupported PNG encoding method")
            seen_ihdr = True
        elif chunk_type == b"PLTE":
            if seen_idat or palette_length is not None or not 3 <= chunk_length <= 768 or chunk_length % 3:
                raise ValueError(f"{path.name}: invalid PLTE chunk")
            if color_type in (0, 4):
                raise ValueError(f"{path.name}: PLTE is forbidden for this color type")
            palette_length = chunk_length // 3
            if color_type == 3 and palette_length > (1 << bit_depth):
                raise ValueError(f"{path.name}: palette exceeds bit depth")
        elif chunk_type == b"IDAT":
            if idat_closed:
                raise ValueError(f"{path.name}: non-contiguous IDAT chunks")
            seen_idat = True
            idat_chunks.append(chunk_data)
        elif chunk_type == b"IEND":
            if chunk_length != 0 or not seen_idat:
                raise ValueError(f"{path.name}: invalid IEND chunk")
            seen_iend = True
            offset = chunk_end + 4
            if offset != len(data):
                raise ValueError(f"{path.name}: trailing bytes after IEND")
            break
        elif seen_idat:
            idat_closed = True

        if seen_idat and chunk_type != b"IDAT":
            idat_closed = True
        offset = chunk_end + 4

    if not seen_ihdr or not seen_idat or not seen_iend:
        raise ValueError(f"{path.name}: missing required PNG chunk")
    if color_type == 3 and palette_length is None:
        raise ValueError(f"{path.name}: indexed PNG is missing PLTE")

    scanline_sizes = _scanline_sizes(
        width,
        height,
        CHANNELS_BY_COLOR_TYPE[color_type] * bit_depth,
        interlace,
    )
    expected_decoded_size = sum(scanline_sizes)
    if expected_decoded_size > MAX_DECODED_BYTES:
        raise ValueError(f"{path.name}: decoded image exceeds size limit")

    try:
        inflater = zlib.decompressobj()
        decoded = inflater.decompress(b"".join(idat_chunks), MAX_DECODED_BYTES + 1)
        if len(decoded) > MAX_DECODED_BYTES or inflater.unconsumed_tail:
            raise ValueError(f"{path.name}: decoded image exceeds size limit")
        decoded += inflater.flush()
    except zlib.error as error:
        raise ValueError(f"{path.name}: invalid PNG image data") from error
    if not inflater.eof or inflater.unused_data or inflater.unconsumed_tail:
        raise ValueError(f"{path.name}: incomplete or trailing PNG image data")
    if len(decoded) != expected_decoded_size:
        raise ValueError(f"{path.name}: invalid PNG image data length")

    cursor = 0
    for row_size in scanline_sizes:
        if decoded[cursor] > 4:
            raise ValueError(f"{path.name}: invalid PNG scanline filter")
        cursor += row_size
    return width, height


def validate_screenshot_directory(directory: Path) -> list[tuple[str, int, int]]:
    if not directory.is_dir():
        raise ValueError(f"screenshot directory does not exist: {directory}")
    actual_names = {item.name for item in directory.glob("*.png") if item.is_file()}
    expected_names = set(EXPECTED_SCREENSHOTS)
    missing = sorted(expected_names - actual_names)
    unexpected = sorted(actual_names - expected_names)
    if missing or unexpected:
        details = []
        if missing:
            details.append(f"missing {', '.join(missing)}")
        if unexpected:
            details.append(f"unexpected {', '.join(unexpected)}")
        raise ValueError("invalid screenshot set: " + "; ".join(details))

    results = []
    for name in EXPECTED_SCREENSHOTS:
        width, height = validate_png(directory / name)
        results.append((name, width, height))
    return results


def main() -> int:
    if len(sys.argv) != 2:
        print("usage: validate_ci_png.py SCREENSHOT_DIRECTORY", file=sys.stderr)
        return 2
    try:
        for name, width, height in validate_screenshot_directory(Path(sys.argv[1])):
            print(f"valid PNG: {name} ({width}x{height})")
    except ValueError as error:
        print(f"PNG validation failed: {error}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
