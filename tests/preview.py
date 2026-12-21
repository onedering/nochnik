"""Check the signed release candidate against the CI build without sharing a signing key."""
import argparse
from hashlib import sha256
import json
import os
from pathlib import Path
import re
import subprocess
from zipfile import ZipFile

# Public certificate of the existing Preview installation.
CERT = "429472041518ce04b6198f4bac952fdf4356b99398ca35fad90b2d98635516ea"
DOWNLOADS = Path("downloads")
BUILD = Path("app/build/outputs/apk")


def release_filename(version, code, tv):
    if not re.fullmatch(r"[0-9]+\.[0-9]+\.[0-9]+", version):
        raise ValueError("Unexpected APK version")
    major, minor, patch = map(int, version.split("."))
    number = code % 100
    expected = (major * 1000000 + minor * 1000 + patch) * 100 + number
    if not number or expected != code:
        raise ValueError("Unexpected APK version")
    prefix = "Torsher-Touch-TV" if tv else "Torsher-Touch"
    suffix = "" if number == 99 else f"-preview{number}"
    return f"{prefix}-{version}{suffix}.apk"


def identity(badging, filename):
    """Audit the merged APK, including permissions added by dependencies."""
    header = re.match(r"package: name='([^']+)' versionCode='(\d+)' versionName='([\d.]+)'", badging)
    if not header:
        raise ValueError("Missing APK identity")
    package, raw_code, version = header.groups()
    code = int(raw_code)
    tv = package == "local.torsher.touch.tv"
    if not tv and package != "local.torsher.touch":
        raise ValueError("Unexpected package")
    if filename != release_filename(version, code, tv):
        raise ValueError("Unexpected APK version")
    if "application-debuggable" in badging:
        raise ValueError("Debuggable APK")
    permissions = set(re.findall(r"^uses-permission[^:\n]*: name='([^']+)'", badging, re.M))
    allowed = {"android.permission.INTERNET", "android.permission.ACCESS_NETWORK_STATE",
               "android.permission.WAKE_LOCK", f"{package}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"}
    if "android.permission.INTERNET" not in permissions or permissions - allowed:
        raise ValueError(f"Review merged APK permissions: {sorted(permissions)}")
    sdk = dict(re.findall(r"^(sdkVersion|targetSdkVersion):'(\d+)'", badging, re.M))
    return {"package": package, "versionName": version, "versionCode": code,
            "minSdk": int(sdk["sdkVersion"]), "targetSdk": int(sdk["targetSdkVersion"]),
            "permissions": sorted(permissions)}


def verify_preview(apk, digest):
    if sha256(apk.read_bytes()).hexdigest() != digest:
        raise ValueError("APK SHA-256 mismatch")
    tools = Path(os.environ["ANDROID_HOME"]) / "build-tools/37.0.0"
    certs = subprocess.check_output([tools / "apksigner", "verify", "--print-certs", apk], text=True)
    if set(re.findall(r"certificate SHA-256 digest: ([0-9a-f]{64})", certs)) != {CERT}:
        raise ValueError("APK certificate changed")
    badging = subprocess.check_output([tools / "aapt", "dump", "badging", apk], text=True)
    return {**identity(badging, apk.name), "filename": apk.name, "apkSHA256": digest,
            "previewCertificateSHA256": CERT}


def review(apk):
    entries = [line.split() for line in (DOWNLOADS / "SHA256SUMS.txt").read_text().splitlines() if line.strip()]
    matches = [digest for digest, name in entries if name == apk.name]
    if len(matches) != 1:
        raise ValueError("Need one exact filename in downloads/SHA256SUMS.txt")
    return verify_preview(apk, matches[0])


def payload(apk):
    """AGP adds checkout-specific VCS metadata. Compare all other entries after decompression."""
    with ZipFile(apk) as archive:
        entries = archive.infolist()
        if len(entries) != len(set(archive.namelist())):
            raise ValueError(f"Duplicate APK entries in {apk}")
        return {entry.filename: sha256(archive.read(entry)).digest() for entry in entries
                if entry.filename != "META-INF/version-control-info.textproto"}


def candidate(build, entry, tv=False):
    build = build / ("tvPreview" if tv else "preview")
    metadata = json.loads((build / "output-metadata.json").read_text())
    element, = metadata["elements"]
    digest, filename = entry.split()
    package = "local.torsher.touch.tv" if tv else "local.torsher.touch"
    if metadata["applicationId"] != package or filename != release_filename(
        element["versionName"], element["versionCode"], tv
    ):
        raise ValueError(f"Manifest entry does not match the built {package} version")
    apk = DOWNLOADS / filename
    details = verify_preview(apk, digest)
    if details["versionCode"] != element["versionCode"]:
        raise ValueError("Signed versionCode differs from the CI build")
    built = payload(build / element["outputFile"])
    signed = payload(apk)
    changed = sorted(name for name in built.keys() | signed.keys() if built.get(name) != signed.get(name))
    if changed:
        raise ValueError(f"Signed APK differs from the CI build in {len(changed)} entries: {changed[:5]}")
    return apk


def candidates(build=BUILD):
    mobile, tv = (DOWNLOADS / "SHA256SUMS.txt").read_text().splitlines()[-2:]
    phone_apk = candidate(build, mobile)
    tv_apk = candidate(build, tv, tv=True)
    if tv_apk.name != phone_apk.name.replace("Touch-", "Touch-TV-", 1):
        raise ValueError("Both APKs must belong to the same release")
    return phone_apk, tv_apk


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--apk-root", type=Path, default=BUILD)
    mode.add_argument("--review", type=Path, help="Print verified APK details offline.")
    args = parser.parse_args()
    if args.review:
        print(json.dumps(review(args.review), indent=2))
    else:
        print(*candidates(args.apk_root), sep="\n")
