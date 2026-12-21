"""Check the signed release candidate against the CI build without sharing a signing key."""
import argparse
from hashlib import sha256
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
from zipfile import ZipFile

# Public certificate of the existing Preview installation.
CERT = "429472041518ce04b6198f4bac952fdf4356b99398ca35fad90b2d98635516ea"
DOWNLOADS = Path("downloads")
BUILD = Path("app/build/outputs/apk")
SERVER_PART = r"(?:0|[1-9][0-9]{0,5})"
NUMBERED = re.compile(
    rf"({SERVER_PART}\.{SERVER_PART}\.{SERVER_PART})-((?!000)[0-9]{{3}})(?:-beta([1-9]|[1-8][0-9]|9[0-8]))?"
)
LAST_LEGACY_CODE = 101100099


def release_filename(version, code, tv):
    prefix = "Torsher-Touch-TV" if tv else "Torsher-Touch"
    if NUMBERED.fullmatch(version):
        if not LAST_LEGACY_CODE < code <= 2_100_000_000:
            raise ValueError("Unexpected Android versionCode")
        return f"{prefix}-{version}.apk"
    # Keep offline review of the signed 1.11.0 and preview archives working.
    if not re.fullmatch(r"[0-9]+\.[0-9]+\.[0-9]+", version):
        raise ValueError("Unexpected APK version")
    major, minor, patch = map(int, version.split("."))
    number = code % 100
    expected = (major * 1000000 + minor * 1000 + patch) * 100 + number
    if not number or expected != code:
        raise ValueError("Unexpected APK version")
    suffix = "" if number == 99 else f"-preview{number}"
    return f"{prefix}-{version}{suffix}.apk"


def identity(badging, filename):
    """Audit the merged APK, including permissions added by dependencies."""
    header = re.match(r"package: name='([^']+)' versionCode='(\d+)' versionName='([^']+)'", badging)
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


def built_apk(build, tv):
    build = build / ("tvPreview" if tv else "preview")
    metadata = json.loads((build / "output-metadata.json").read_text())
    element, = metadata["elements"]
    package = "local.torsher.touch.tv" if tv else "local.torsher.touch"
    if metadata["applicationId"] != package:
        raise ValueError("Unexpected applicationId")
    filename = release_filename(element["versionName"], element["versionCode"], tv)
    return build / element["outputFile"], filename, element["versionCode"]


def candidate(build, entry, tv=False):
    path, expected, code = built_apk(build, tv)
    digest, filename = entry.split()
    if filename != expected:
        raise ValueError(f"Manifest entry does not match {expected}")
    apk = DOWNLOADS / filename
    details = verify_preview(apk, digest)
    if details["versionCode"] != code:
        raise ValueError("Signed versionCode differs from the CI build")
    built = payload(path)
    signed = payload(apk)
    changed = sorted(name for name in built.keys() | signed.keys() if built.get(name) != signed.get(name))
    if changed:
        raise ValueError(f"Signed APK differs from the CI build in {len(changed)} entries: {changed[:5]}")
    return apk, details


def check_upgrade(previous, current):
    if current["versionCode"] <= previous["versionCode"]:
        raise ValueError("Android versionCode must increase")
    old = NUMBERED.fullmatch(previous["versionName"])
    new = NUMBERED.fullmatch(current["versionName"])
    if not new:
        raise ValueError("Expected a numbered Touch release")
    old_base, old_rev, old_beta = old.groups() if old else (previous["versionName"], "0", None)
    base, rev, beta = new.groups()
    if base != old_base or not old:
        if tuple(map(int, base.split("."))) < tuple(map(int, old_base.split("."))) or rev != "001":
            raise ValueError("The first Touch build for a server base must start at 001")
    elif int(rev) < int(old_rev) or (rev == old_rev and int(beta or 99) <= int(old_beta or 99)):
        raise ValueError("Touch release must increase")


def check_pair(phone, tv, history):
    if (phone["versionName"], phone["versionCode"]) != (tv["versionName"], tv["versionCode"]):
        raise ValueError("Both APKs must belong to the same release")
    if NUMBERED.fullmatch(phone["versionName"]):
        if len(history) < 2:
            raise ValueError("Previous signed pair required")
        for item, entry in zip((phone, tv), history[-2:]):
            digest, name = entry.split()
            if Path(name).name != name or not name.startswith("Torsher-Touch-"):
                raise ValueError("Unexpected previous filename")
            previous = verify_preview(DOWNLOADS / name, digest)
            if previous["package"] != item["package"]:
                raise ValueError("Previous package mismatch")
            check_upgrade(previous, item)


def candidates(build=BUILD):
    entries = (DOWNLOADS / "SHA256SUMS.txt").read_text().splitlines()
    phone_apk, phone = candidate(build, entries[-2])
    tv_apk, tv = candidate(build, entries[-1], tv=True)
    check_pair(phone, tv, entries[:-2])
    return phone_apk, tv_apk


def stage(build, directory):
    """Prepare a separate, signed pair. Never change downloads or trigger a release."""
    entries = (DOWNLOADS / "SHA256SUMS.txt").read_text().splitlines()
    files = [built_apk(build, tv) for tv in (False, True)]
    directory.mkdir(parents=True, exist_ok=False)
    pair, sums = [], []
    for path, filename, code in files:
        target = directory / filename
        shutil.copyfile(path, target)
        digest = sha256(target.read_bytes()).hexdigest()
        details = verify_preview(target, digest)
        if details["versionCode"] != code or not NUMBERED.fullmatch(details["versionName"]):
            raise ValueError("Expected a numbered Touch build matching Gradle metadata")
        pair.append(details)
        sums.append(f"{digest}  {filename}\n")
    check_pair(*pair, entries)
    (directory / "SHA256SUMS.txt").write_text("".join(sums))
    return [directory / item["filename"] for item in pair]


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    mode = parser.add_mutually_exclusive_group()
    parser.add_argument("--apk-root", type=Path, default=BUILD)
    mode.add_argument("--stage", type=Path, help="Prepare signed mobile and TV files in a new directory.")
    mode.add_argument("--review", type=Path, help="Print verified APK details offline.")
    args = parser.parse_args()
    if args.review:
        print(json.dumps(review(args.review), indent=2))
    elif args.stage:
        print(*stage(args.apk_root, args.stage), sep="\n")
    else:
        print(*candidates(args.apk_root), sep="\n")
