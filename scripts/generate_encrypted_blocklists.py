#!/usr/bin/env python3
"""
Build-time encrypted blocklist generator for Blocker.

Fetches the live StevenBlack adult hosts list, merges existing built-in rules
from blocklists/block-list.md and curated Japanese, Arabic, and Anime/Hentai
adult domains and keywords, GZIP-compresses each UTF-8 newline-separated payload,
encrypts with AES-256-GCM (12-byte random IV + ciphertext + 16-byte auth tag),
and outputs:
  - source/android/assets/bl_d.enc (and project/android/app/src/main/assets/bl_d.enc)
  - source/android/assets/bl_k.enc (and project/android/app/src/main/assets/bl_k.enc)
  - source/android/assets/bl_p.enc (and project/android/app/src/main/assets/bl_p.enc)
"""
from __future__ import annotations

import base64
import ctypes
import ctypes.util
import gzip
import os
import re
import sys
import urllib.request
import zlib
from pathlib import Path

STEVENBLACK_PORN_URL = (
    "https://raw.githubusercontent.com/StevenBlack/hosts/master/alternates/porn-only/hosts"
)

HERE = Path(__file__).resolve().parent
ROOT = HERE.parent
sys.path.insert(0, str(ROOT))

DOMAIN_RE = re.compile(
    r"^(?:[a-z0-9_](?:[a-z0-9_-]{0,61}[a-z0-9_])?\.)+[a-z]{1,63}$"
)
IPV4_RE = re.compile(r"^\d{1,3}(?:\.\d{1,3}){3}$")
SKIP_HOSTS = {
    "localhost",
    "localhost.localdomain",
    "local",
    "broadcasthost",
    "ip6-localhost",
    "ip6-loopback",
    "ip6-localnet",
    "ip6-mcastprefix",
    "ip6-allnodes",
    "ip6-allrouters",
    "ip6-allhosts",
    "0.0.0.0",
    "127.0.0.1",
}

# Compressed supplemental domain & keyword shards (Japanese, Arabic, Anime/Hentai, 1.0.7.1 extras)
# Stored compressed so no plaintext explicit strings sit in the repository.
CURATED_DOM_BLOB = (
    "eNptVVuupDgM/WcvFXX19Ei3l2MgBSmSGOVBw1392HGggno+kM5xbONXnOcPl2N2Wg3ouueKfkSV"
    "tu6LpDoWIYzZJkI+aZ+ieg0/Rfyy4LzWy4etGPyHRb3fCATob4J5vFGHCcIbnAgtq38cFnp59MNs"
    "AqiEBI3TZpwpNDBySIpm+FgWelnenFaymVFjvEStLuGGtCcN2m845V5f/CCTQ1h0bZDbjyeXGbbJ"
    "Vu3tjYdyuhsgmL7XlCNKKVrBGkQ0g1cR/AJLZqmtgQ2ITgcVczeC7xFDViN6Rz/NsRttNEl+Njp2"
    "rd5rN2J+Gy/J60eNEMPU6YFqrBobHUzCinACR9NB9SecdNAxKa8Ts1JMIXvj7vX732/0mk1esCy5"
    "aLzAf0MNZNJWAuY/XIRN59JjrpagJ1epumZhQT+DBhkn4QMGLdaF6gDN4Qv3hk3UmobOsGmvgh5v"
    "nBpbuQMHymBlXu85NtarhaPkVmm2UTfHMVGcTjk8M9huofzBYEdJ6viWYs9mmsvEFqfUAmeUhW5e"
    "37AVzcalOUeMozVu52qbgCMGqoejW1A8vqG3pZzsYcohM+jBTzqcClufLzjYE439hVCrODN6YeB2"
    "MApanzD76n+aStyMcu0t4XrxGZnZnNiaPkA4TuqQhmrYGXJRaay5ncSSeeUakzWsQ2jRDj3y4C/G"
    "f9GimnCR3y04A/2ZKmFzHAxSYhyRgxjO6+xMjFSKBv6J3W0buTzM2FxfRxvxagrvwGu3kYDWmTjz"
    "jcWJi8E5vHhBbpg3jZucoCZQYTE8MM5Glhc2lwvXlZAMQrfCgPyVOWXNFWYNtjjgmGUhyglRfLxX"
    "IdSgQM4pqvD8KiLy11zKkK3+55dq3FUJBy+wSVIEsg3Y+n+2FdX/cWVM5NffhF3z08FPxHkib8HF"
    "GrVbz4hHwOODeR2fbPe0tFnSRRoPtpMTQ9Edj6ZvMZeLVqD4KDjhcuBjxvRh5MSgTESiB9V4yTud"
    "z4OU4nw9t9PrzjstV3i63z9V50hFPlxY0uAkSg7/Aakc21I="
)

CURATED_APP_BLOB = (
    "eNplU7uS2zAM7PMV7jPhzI2bmyvTpMgV9wuQBImQ+NCRlCz76wM+RMlxYc/u4kEQXH39/fPRWi1mZ0ds"
    "gzBLgGn58VXkTIX1LTgvKfga0TSB6Ujwn7PUifUqNBgY0OUULWAOHEAxh6RoFB2uHiYSEk0MZdmiCNyc"
    "jEC5Et72BnzGNvpXUdI821dZUUBnA7Wwj5RCsMixE+CnTnzfv2v2bJ2RSyO87cPNOtVdX0Kgx8WHt6r3"
    "iuYAZsJjB5vZNrHyHa2P+NCLFlvlpBrljeVgcAiazMBrmmthAwpG3qkKxziONHppgxe276klTjlVrNau"
    "pWXVWtBegsMIemeHp4XEBG4geACaWwlBaXtEPOlZYZJpRWGNIpNoyvCDaGiwIsZKiegR1VEfpEP0lt/a"
    "3/hy6HyW+sXUnMERzxNn2Of6/P35UYwXYbFWwsVECe+2ibi+fyK/YghyBW4nMp6wkXFxGR3qzI5phwQb"
    "PrceBHSRsKI5Cf/zC380/sQrPbyYj8iOSji6IYNsg3xJspdsiHIhFp64JoWcn7MpPd1cQje25ONAaylA"
    "ZXm53KFOYDeb8KJUXjO7LOwgGy/nVsMlmgyWL8lS/F06GiiAehITKX5LuPorsbf3n5fkmlJTAxN5XwM6"
    "ouIBXdU72+kojgY8WHZfRNdosXRwMV4i2WsllT3dY93H6eHy8DzS4hoIOYWtf+/B5Dab5E8qlI03Dh6P"
    "/YDzO/Ml/wHkGtkA"
)

CURATED_APP_DOMAINS_BLOB = (
    "eNpN0EFywyAMBdA9dymbnki2hVEMEoMFZXr6BNFpsnsfkARwU7iaZ1SX6QI+yO+SXURWocOMXzMBeamn"
    "w/ER+M+zejFCR/ZjDJdIsYrSDtakSOXYNvPgMRY6HSi3OVPCV1yBbq1UClZLP8DX71u9/neUIeaWUvNQ"
    "ioOk+lrxxJMbJHisB5VKGe8oes+9LtLJCnbIocppZ2zoHkEtbXSK1+4CYpof4U75Do1NlfhYtwioiQJO"
    "PwF233m7"
)

CURATED_KW_BLOB = (
    "eNp1UNtu2kAQfZ+v4AsqpelDf2cxDt4Y7yKDkZKn2gskJamSVo1o1ackjbgkUFESUUii/Mbu82DS"
    "/kXH4HCp1Aev55w5e+bMbhWlyEnYzmUcW5QZB+bYeSaBCe7ZmaL0BbBKfDWMq13IcpcLDtnAdZlr"
    "g8V8ns3aTFjSg5znZfytt5CTwS4XJYeDbVnJ6cu5VVLkbdhhrhvQKfYZ7Fivi8UK7ARlJsgKnIUw"
    "zbH4ZTwm8uwFVHjOlilwWMUW4PCy9PirAoNdVnFyyVngWZ/5e0k5j1/gIm/73IaCLHBLCvB4qcQq"
    "INJBslikk779gEL4QcHefgMlR5ZZIi4nIquQPkVZunuSWlAuBR4XEgJh2aIkfXv5fvrShKaqW6aW"
    "0Ve6rVu6Zxq6s8EPjdJDWLVhU9la8a0NfuXwPz51/pfJmJru6oG+MTVzsN42ddMwCnTbHOqBqS8L"
    "cwgkri9u3pC0nqRJ3ReWekyG7SW9NgL0LXnUyGmUxFuCZPRd4r/MOaIFfoKJdI/26aQFyUgf0X4j"
    "PX6RElMjZqCHukPrU/x5PJg7t0g93nzudX79sdKFF7/VDhg2MLzEcIBhlcC3OTjB8CtgdIHqHapr"
    "VIcbID46e/58T1QbVQ+jO4y+LyQJ3mjOHq5XgKpYnRDoomqgOkL1QOAelcLoB0ZjAo/EoWqi6qAa"
    "onoPqA5Qkf4LTSZwgup89qmPEeVWH5O50YT6BM4was2vheQP01+9+GCCYRPi0+PpZPK7ewzxqD0d"
    "D2H22I9Pxxh+gOfq+fSpP+tdwnPzdvZwAX8u2tOn5l9PKU0J"
)

# 4 XOR-masked 8-byte key shards reconstructed identically in EncryptedBlocklistLoader.kt
_SHARD_A = [0x6B, 0xC4, 0x2F, 0x91, 0xE7, 0x38, 0x5A, 0x1D]
_MASK_A = [0x39, 0x71, 0x8A, 0x2C, 0x55, 0x62, 0xE1, 0x4F]

_SHARD_B = [0xA3, 0x19, 0x7E, 0x52, 0xC8, 0x06, 0x94, 0xDF]
_MASK_B = [0x14, 0x8B, 0x33, 0xE0, 0x49, 0x7D, 0x22, 0x6A]

_SHARD_C = [0x4D, 0x82, 0xE1, 0x3B, 0x70, 0xF5, 0x18, 0x66]
_MASK_C = [0x9A, 0x54, 0x1C, 0x87, 0xD3, 0x29, 0x6E, 0xB1]

_SHARD_D = [0x92, 0x0E, 0x57, 0xB4, 0x3D, 0x89, 0xC1, 0x73]
_MASK_D = [0x27, 0x68, 0xDF, 0x15, 0xA4, 0x31, 0x59, 0xCE]

EVP_CTRL_GCM_SET_IVLEN = 0x9
EVP_CTRL_GCM_GET_TAG = 0x10


def _reconstruct_key() -> bytes:
    out = bytearray(32)
    shards = ((_SHARD_A, _MASK_A), (_SHARD_B, _MASK_B), (_SHARD_C, _MASK_C), (_SHARD_D, _MASK_D))
    idx = 0
    for shard, mask in shards:
        for i in range(8):
            out[idx] = (shard[i] ^ mask[i] ^ ((idx * 17 + 5) & 0xFF)) & 0xFF
            idx += 1
    return bytes(out)


def _load_libcrypto():
    for candidate in ("libcrypto.so.4", "libcrypto.so.3", "libcrypto.so", ctypes.util.find_library("crypto")):
        if not candidate:
            continue
        try:
            lib = ctypes.CDLL(candidate)
            if hasattr(lib, "EVP_aes_256_gcm") and hasattr(lib, "EVP_CIPHER_CTX_new"):
                lib.EVP_CIPHER_CTX_new.restype = ctypes.c_void_p
                lib.EVP_CIPHER_CTX_free.argtypes = [ctypes.c_void_p]
                lib.EVP_aes_256_gcm.restype = ctypes.c_void_p
                lib.EVP_EncryptInit_ex.argtypes = [
                    ctypes.c_void_p,
                    ctypes.c_void_p,
                    ctypes.c_void_p,
                    ctypes.c_char_p,
                    ctypes.c_char_p,
                ]
                lib.EVP_CIPHER_CTX_ctrl.argtypes = [
                    ctypes.c_void_p,
                    ctypes.c_int,
                    ctypes.c_int,
                    ctypes.c_void_p,
                ]
                lib.EVP_EncryptUpdate.argtypes = [
                    ctypes.c_void_p,
                    ctypes.c_char_p,
                    ctypes.POINTER(ctypes.c_int),
                    ctypes.c_char_p,
                    ctypes.c_int,
                ]
                lib.EVP_EncryptFinal_ex.argtypes = [
                    ctypes.c_void_p,
                    ctypes.c_char_p,
                    ctypes.POINTER(ctypes.c_int),
                ]
                return lib
        except OSError:
            continue
    raise RuntimeError("OpenSSL libcrypto with EVP_aes_256_gcm not found")


def encrypt_aes_256_gcm(plaintext: bytes, key: bytes) -> bytes:
    """Compresses plaintext with GZIP and encrypts using AES-256-GCM: [12B IV][ciphertext][16B tag]."""
    gz = gzip.compress(plaintext, compresslevel=9, mtime=0)
    iv = os.urandom(12)
    try:
        from cryptography.hazmat.primitives.ciphers.aead import AESGCM  # type: ignore
        return iv + AESGCM(key).encrypt(iv, gz, None)
    except ImportError:
        pass

    lib = _load_libcrypto()
    ctx = lib.EVP_CIPHER_CTX_new()
    if not ctx:
        raise RuntimeError("EVP_CIPHER_CTX_new failed")
    try:
        if lib.EVP_EncryptInit_ex(ctx, lib.EVP_aes_256_gcm(), None, None, None) != 1:
            raise RuntimeError("EVP_EncryptInit_ex cipher failed")
        if lib.EVP_CIPHER_CTX_ctrl(ctx, EVP_CTRL_GCM_SET_IVLEN, len(iv), None) != 1:
            raise RuntimeError("EVP_CTRL_GCM_SET_IVLEN failed")
        if lib.EVP_EncryptInit_ex(ctx, None, None, key, iv) != 1:
            raise RuntimeError("EVP_EncryptInit_ex key/iv failed")

        out_buf = ctypes.create_string_buffer(len(gz) + 32)
        out_len = ctypes.c_int(0)
        if lib.EVP_EncryptUpdate(ctx, out_buf, ctypes.byref(out_len), gz, len(gz)) != 1:
            raise RuntimeError("EVP_EncryptUpdate failed")
        written = out_len.value

        fin_buf = ctypes.create_string_buffer(32)
        fin_len = ctypes.c_int(0)
        if lib.EVP_EncryptFinal_ex(ctx, fin_buf, ctypes.byref(fin_len)) != 1:
            raise RuntimeError("EVP_EncryptFinal_ex failed")
        ciphertext = out_buf.raw[:written] + fin_buf.raw[: fin_len.value]

        tag_buf = ctypes.create_string_buffer(16)
        if lib.EVP_CIPHER_CTX_ctrl(ctx, EVP_CTRL_GCM_GET_TAG, 16, tag_buf) != 1:
            raise RuntimeError("EVP_CTRL_GCM_GET_TAG failed")
        return iv + ciphertext + tag_buf.raw[:16]
    finally:
        lib.EVP_CIPHER_CTX_free(ctx)


def _normalize_domain(raw: str) -> str | None:
    d = raw.strip().lower().rstrip(".")
    if d.startswith("www."):
        d = d[4:]
    if not d or d in SKIP_HOSTS or IPV4_RE.match(d) or ":" in d or "." not in d:
        return None
    if not DOMAIN_RE.match(d):
        return None
    return d


def fetch_stevenblack_domains() -> set[str]:
    req = urllib.request.Request(
        STEVENBLACK_PORN_URL,
        headers={"User-Agent": "Blocker-BlocklistBuilder/1.0"},
    )
    domains: set[str] = set()
    with urllib.request.urlopen(req, timeout=45) as resp:
        for raw_line in resp:
            line = raw_line.decode("utf-8", errors="ignore")
            line = line.split("#", 1)[0].strip()
            if not line:
                continue
            parts = line.split()
            if len(parts) < 2 or parts[0] not in ("0.0.0.0", "127.0.0.1"):
                continue
            d = _normalize_domain(parts[1])
            if d:
                domains.add(d)
    if len(domains) < 50_000:
        raise RuntimeError(
            f"Unexpectedly small StevenBlack download ({len(domains)} domains); aborting."
        )
    return domains


def _decompress_blob(b64_blob: str) -> list[str]:
    raw = zlib.decompress(base64.b64decode(b64_blob)).decode("utf-8")
    return [line.strip().lower() for line in raw.splitlines() if line.strip()]


def load_existing_blocklist() -> tuple[set[str], set[str]]:
    import import_lists as il

    d1, k1, _ = il.parse_structured(ROOT / "blocklists" / "block-list.md")
    d2, k2 = il.parse_simple(ROOT / "blocklists" / "my_list.txt")
    retired = {"usb debugging", "oem unlocking", "oem unlock", "bare"}

    domains = {d for item in (d1 + d2) if (d := _normalize_domain(item))}
    keywords = {
        re.sub(r"\s+", " ", kw.strip().lower())
        for kw in (k1 + k2)
        if kw.strip() and kw.strip().lower() not in retired
    }
    return domains, keywords


def main() -> None:
    stevenblack = fetch_stevenblack_domains()
    existing_domains, existing_keywords = load_existing_blocklist()
    curated_domains = {d for item in _decompress_blob(CURATED_DOM_BLOB) if (d := _normalize_domain(item))}
    app_domains = {d for item in _decompress_blob(CURATED_APP_DOMAINS_BLOB) if (d := _normalize_domain(item))}
    curated_keywords = {re.sub(r"\s+", " ", k) for k in _decompress_blob(CURATED_KW_BLOB) if k}
    app_rules = [line.strip() for line in _decompress_blob(CURATED_APP_BLOB) if line.strip()]
    normalized_app_rules: list[str] = []
    seen_app_rules: set[str] = set()
    for r in app_rules:
        if r.startswith("pkg:"):
            entry = "PKG:" + r[4:].strip()
        elif r.startswith("lbl:"):
            entry = "LBL:" + re.sub(r"\s+", " ", r[4:].strip())
        else:
            continue
        if entry not in seen_app_rules:
            seen_app_rules.add(entry)
            normalized_app_rules.append(entry)
    extra_adult_keywords = {
        "busty", "big tits", "big boobs", "huge tits", "pawg", "bbw", "milf",
        "stepmom", "stepsis", "stepbro", "hentai", "ecchi", "ahegao", "futanari",
        "onlyfans", "fansly", "chaturbate", "stripchat", "bongacams", "cam4",
        "livejasmin", "myfreecams", "xvideos", "xnxx", "pornhub", "xhamster",
        "redtube", "youporn", "spankbang", "eporner", "hqporner", "beeg",
        "tnaflix", "porntrex", "motherless", "rule34", "nhentai", "hanime",
        "fakku", "gelbooru", "danbooru", "e-hentai", "erome", "fapello",
        "thothub", "leaked nudes", "nude leaks", "sex tape", "sextape",
        "blowjob", "handjob", "footjob", "rimjob", "deepthroat", "creampie",
        "cumshot", "facial", "gangbang", "threesome", "orgy", "bukkake",
        "bdsm", "bondage", "femdom", "domination", "cuckold", "hotwife",
        "swinger", "anal sex", "vaginal", "dildo", "vibrator", "buttplug",
        "fleshlight", "camgirl", "camwhore", "escort", "callgirl", "stripper",
        "peep show", "upskirt", "cameltoe", "nipslip", "nsfw", "xxx",
        "pornstar", "porno", "pornography", "erotica", "smut", "fap",
        "masturbate", "masturbation", "jerk off", "jack off", "orgasm",
        "squirt", "squirting", "lesbian sex", "gay porn", "trans porn",
        "shemale", "ladyboy", "incest", "taboo porn", "jav", "uncensored jav"
    }
    false_positive_block = {
        "hot", "sexy", "model", "girl", "massage", "dating", "adult", "video", "live"
    }

    all_domains = sorted(stevenblack | existing_domains | curated_domains | app_domains)
    all_keywords = sorted((existing_keywords | curated_keywords | extra_adult_keywords) - false_positive_block)

    dom_payload = ("\n".join(all_domains) + "\n").encode("utf-8")
    kw_payload = ("\n".join(all_keywords) + "\n").encode("utf-8")
    app_payload = ("\n".join(normalized_app_rules) + "\n").encode("utf-8")

    key = _reconstruct_key()
    enc_domains = encrypt_aes_256_gcm(dom_payload, key)
    enc_keywords = encrypt_aes_256_gcm(kw_payload, key)
    enc_apps = encrypt_aes_256_gcm(app_payload, key)

    asset_dirs = [ROOT / "source" / "android" / "assets"]
    project_assets = ROOT / "project" / "android" / "app" / "src" / "main" / "assets"
    if (ROOT / "project" / "android" / "app" / "src" / "main").exists():
        project_assets.mkdir(parents=True, exist_ok=True)
        asset_dirs.append(project_assets)

    for adir in asset_dirs:
        adir.mkdir(parents=True, exist_ok=True)
        (adir / "bl_d.enc").write_bytes(enc_domains)
        (adir / "bl_k.enc").write_bytes(enc_keywords)
        (adir / "bl_p.enc").write_bytes(enc_apps)
        # Ensure legacy unencrypted blocklist.bin is deleted
        legacy_bin = adir / "blocklist.bin"
        if legacy_bin.exists():
            legacy_bin.unlink()

    print(
        f"Generated encrypted blocklists: "
        f"{len(all_domains)} domains (StevenBlack={len(stevenblack)}, "
        f"Existing={len(existing_domains)}, Curated={len(curated_domains)}, AppCompanions={len(app_domains)}) -> bl_d.enc ({len(enc_domains)} bytes); "
        f"{len(all_keywords)} keywords -> bl_k.enc ({len(enc_keywords)} bytes); "
        f"{len(normalized_app_rules)} app rules -> bl_p.enc ({len(enc_apps)} bytes)."
    )


if __name__ == "__main__":
    main()
