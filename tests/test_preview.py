"""Local checks for release APK identity and Play Protect report generation."""
from hashlib import sha256
import json
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import patch
from zipfile import ZipFile

import preview


APK = "Torsher-Touch-1.11.0-preview9.apk"
INFO = """package: name='local.torsher.touch' versionCode='101100009' versionName='1.11.0'
sdkVersion:'24'
targetSdkVersion:'36'
uses-permission: name='android.permission.INTERNET'
"""
STABLE = ("1.11.0", 101100099, "Torsher-Touch-1.11.0.apk")
PREVIEW = ("1.11.0", 101100009, APK)
OLDER_STABLE = ("1.10.0", 101000099, "Torsher-Touch-1.10.0.apk")


def write_candidate(directory, release, tv=False):
    version, code, filename = release
    package = "local.torsher.touch"
    if tv:
        package += ".tv"
        filename = filename.replace("Touch-", "Touch-TV-", 1)
    build = directory / ("tvPreview" if tv else "preview")
    build.mkdir()
    built = build / "built.apk"
    signed = directory / filename
    for path in (built, signed):
        with ZipFile(path, "w") as archive:
            archive.writestr("classes.dex", package)
            archive.writestr("META-INF/version-control-info.textproto", path.name)
    (build / "output-metadata.json").write_text(json.dumps({
        "applicationId": package,
        "elements": [{"versionName": version, "versionCode": code, "outputFile": built.name}],
    }))
    entry = f"{sha256(signed.read_bytes()).hexdigest()}  {filename}"
    badging = INFO.replace("local.torsher.touch", package).replace("101100009", str(code)).replace("1.11.0", version)
    return signed, entry, badging


class PreviewTest(unittest.TestCase):
    def test_mobile_and_tv_must_be_named_for_their_package(self):
        mobile = preview.identity(INFO, APK)
        self.assertEqual((101100009, 24, 36), (mobile["versionCode"], mobile["minSdk"], mobile["targetSdk"]))
        tv = INFO.replace("touch'", "touch.tv'")
        self.assertEqual("local.torsher.touch.tv", preview.identity(tv, APK.replace("Touch", "Touch-TV"))["package"])
        with self.assertRaises(ValueError):
            preview.identity(tv, APK)

    def test_rejects_mismatched_metadata_debug_and_new_permissions(self):
        for bad in (INFO.replace("100009", "100008"), INFO.replace("1.11.0", "1.10.0"),
                    INFO.replace("local.torsher", "other.client"), INFO + "application-debuggable\n",
                    INFO + "uses-permission-sdk-23: name='android.permission.READ_SMS'\n"):
            with self.subTest(bad=bad), self.assertRaises(ValueError):
                preview.identity(bad, APK)

    def test_preview_increment_bounds_and_stable_name(self):
        for number in (1, 98):
            with self.subTest(number=number):
                version_code = 101100000 + number
                badging = INFO.replace("101100009", str(version_code))
                filename = f"Torsher-Touch-1.11.0-preview{number}.apk"
                self.assertEqual(preview.identity(badging, filename)["versionCode"], version_code)
                with self.assertRaises(ValueError):
                    preview.identity(badging, STABLE[2])
        for number in (0, 99):
            with self.subTest(number=number), self.assertRaises(ValueError):
                preview.identity(INFO.replace("101100009", str(101100000 + number)),
                                 f"Torsher-Touch-1.11.0-preview{number}.apk")

    @patch.dict(preview.os.environ, ANDROID_HOME="/fake-sdk")
    def test_candidate_pairs_must_match(self):
        for phone_release, tv_release in ((STABLE, STABLE), (PREVIEW, PREVIEW),
                                          (STABLE, PREVIEW), (STABLE, OLDER_STABLE)):
            with self.subTest(phone=phone_release, tv=tv_release), TemporaryDirectory() as temp:
                directory = Path(temp)
                phone, phone_entry, phone_badging = write_candidate(directory, phone_release)
                tv, tv_entry, tv_badging = write_candidate(directory, tv_release, tv=True)
                (directory / "SHA256SUMS.txt").write_text(f"{phone_entry}\n{tv_entry}\n")
                badging = {phone: phone_badging, tv: tv_badging}

                def check_output(command, *, text):
                    if command[0].name == "apksigner":
                        return f"certificate SHA-256 digest: {preview.CERT}"
                    return badging[command[-1]]

                with patch.object(preview, "DOWNLOADS", directory), \
                     patch.object(preview.subprocess, "check_output", side_effect=check_output):
                    if phone_release == tv_release:
                        self.assertEqual(preview.candidates(directory), (phone, tv))
                        self.assertEqual(preview.review(phone)["versionCode"], phone_release[1])
                    else:
                        with self.assertRaisesRegex(ValueError, "same release"):
                            preview.candidates(directory)

    @patch.object(Path, "read_bytes", return_value=b"fixture")
    @patch.object(preview.subprocess, "check_output")
    @patch.dict(preview.os.environ, ANDROID_HOME="/fake-sdk")
    def test_wrong_bytes_or_key_never_yield_a_report(self, command, _read):
        with self.assertRaisesRegex(ValueError, "SHA-256 mismatch"):
            preview.verify_preview(Path(APK), "0" * 64)
        command.assert_not_called()
        command.return_value = "certificate SHA-256 digest: " + "1" * 64
        with self.assertRaisesRegex(ValueError, "certificate changed"):
            preview.verify_preview(Path(APK), sha256(b"fixture").hexdigest())


if __name__ == "__main__":
    unittest.main()
