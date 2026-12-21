"""Local checks for Preview identity and Play Protect report generation."""
from hashlib import sha256
from pathlib import Path
import unittest
from unittest.mock import patch

import preview


APK = "Torsher-Touch-1.11.0-preview9.apk"
INFO = """package: name='local.torsher.touch' versionCode='101100009' versionName='1.11.0'
sdkVersion:'24'
targetSdkVersion:'36'
uses-permission: name='android.permission.INTERNET'
"""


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
