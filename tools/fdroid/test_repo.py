"""F-Droid checks on the repo itself, no container (Ganimede's tools/fdroid/test_repo.py, issue 273, CLAUDE.md rule 29):
python3 -I tools/fdroid/test_repo.py (from the repo's root).

- the recipe declares NonFreeNet; F-Droid's container checks run from ci.yml, which also runs this file and Lens's tests
  on an API 26 image with a WebView;
- every store language has its fastlane texts within F-Droid's limits and the changelog of the versionCode in
  build.gradle (one per release);
- the 512x512 icon is en-US's only (F-Droid shows it for every language) and is what tools/fdroid/icon.py draws from the
  app's adaptive icon: no binary made by hand.
"""
import os
import re
import struct
import sys
import tempfile
import unittest

ROOT = os.path.normpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", ".."))
sys.dont_write_bytecode = True  # no __pycache__ in the checkout
sys.path.insert(0, os.path.join(ROOT, "tools", "fdroid"))
import icon  # noqa: E402

FASTLANE = os.path.join(ROOT, "fastlane", "metadata", "android")
ICON = os.path.join(FASTLANE, "en-US", "images", "icon.png")
LANGUAGES = ("en-US", "it-IT")
LIMITS = {"title.txt": 50, "short_description.txt": 80, "full_description.txt": 4000}  # characters, F-Droid's limits
CHANGELOG_LIMIT = 500
# The user's approved texts (12/12): what the plugin cut (README), and why F-Droid marks it NonFreeNet.
CUT = {
    "en": "Google Lens: cookies, storage and cache deleted every time it opens and closes, so Google asks for"
          " consent every time. The User-Agent hides the phone's model and build. Photos re-encoded without"
          " EXIF, at most 1600 px. Lens loads only Google's own pages and blocks telemetry addresses, WebSocket,"
          " beacons, location, camera, microphone, pop-ups and downloads. No analytics, no logs of what you search.",
}
NON_FREE_NET = ("Sends what you type to the search engine you choose, and the photo you pick to the photo engine you choose"
                " (Bing, Google Lens or TinEye).")


def read(path):
    with open(os.path.join(ROOT, path), encoding="utf-8") as f:
        return f.read()


def version_code():
    return int(re.search(r"^\s*versionCode\s+(\d+)\s*$", read("build.gradle"), re.M).group(1))


def png_size(path):
    with open(path, "rb") as f:
        head = f.read(24)
    if head[:8] != b"\x89PNG\r\n\x1a\n" or head[12:16] != b"IHDR":
        return None
    return struct.unpack(">II", head[16:24])


# The store's privacy line, corrected with the user (13/12): only what the code does.
PRIVACY = {
    "en-US": "- Privacy: no analytics, no log of what you search; Google Lens's cookies and cache are deleted when you close it; photos leave without EXIF."
             " The engine gets the text you type or the photo you pick.",
    "it-IT": "- Privacy: nessuna statistica, nessun registro di ciò che cerchi; i cookie e la cache di Google Lens si cancellano quando lo chiudi; le foto partono senza"
             " EXIF. Al motore arriva il testo che scrivi o la foto che scegli.",
}


class Repo(unittest.TestCase):
    def test_recipe_declares_non_free_network(self):
        self.assertRegex(read(".fdroid.yml"), r"(?m)^AntiFeatures:\n  NonFreeNet:\n    en-US: \S")

    def test_approved_texts(self):
        with self.subTest(file="README.md"):
            self.assertIn("\n\n" + CUT["en"] + "\n\n", read("README.md"))
        for lang, line in PRIVACY.items():
            with self.subTest(file=lang):
                self.assertIn("\n" + line + "\n", read(f"fastlane/metadata/android/{lang}/full_description.txt"))
        with self.subTest(file=".fdroid.yml"):
            reason = re.search(r"(?m)^  NonFreeNet:\n    en-US: (.*(?:\n      .*)*)", read(".fdroid.yml")).group(1)
            self.assertEqual(NON_FREE_NET, re.sub(r"\n\s+", " ", reason))

    def test_ci_runs_fdroid_this_file_and_lens_on_a_webview_image(self):
        ci, fdroid = read(".github/workflows/ci.yml"), read(".github/workflows/fdroid.yml")
        self.assertIn("uses: ./.github/workflows/fdroid.yml", ci)
        self.assertIn("container: registry.gitlab.com/fdroid/fdroidserver:buildserver", fdroid)
        self.assertIn("tools/fdroid/fdroid-check.sh", fdroid)
        self.assertIn("python3 -I tools/fdroid/test_repo.py", ci)
        self.assertRegex(ci, r"api: 26, target: google_apis")

    def test_store_texts_within_limits(self):
        for lang in LANGUAGES:
            for name, limit in LIMITS.items():
                path = os.path.join(FASTLANE, lang, name)
                with self.subTest(file=os.path.relpath(path, ROOT)):
                    self.assertTrue(os.path.isfile(path), "missing")
                    n = len(read(path).strip())
                    self.assertTrue(0 < n <= limit, "%d characters, must be 1..%d" % (n, limit))

    def test_changelog_of_this_version(self):
        code = version_code()
        for lang in LANGUAGES:
            path = os.path.join(FASTLANE, lang, "changelogs", "%d.txt" % code)
            with self.subTest(file=os.path.relpath(path, ROOT)):
                self.assertTrue(os.path.isfile(path), "missing: every release (versionCode %d) has its changelog" % code)
                n = len(read(path).strip())
                self.assertTrue(0 < n <= CHANGELOG_LIMIT, "%d characters, must be 1..%d" % (n, CHANGELOG_LIMIT))

    def test_store_icon_is_drawn_from_the_app_icon(self):
        self.assertTrue(os.path.isfile(ICON), os.path.relpath(ICON, ROOT) + " missing: python3 -I tools/fdroid/icon.py " + ICON)
        self.assertEqual((512, 512), png_size(ICON), "a 512x512 PNG")
        for lang in LANGUAGES:
            if lang != "en-US":
                with self.subTest(lang=lang):
                    self.assertFalse(os.path.exists(os.path.join(FASTLANE, lang, "images", "icon.png")), "the icon is en-US's only")
        with tempfile.TemporaryDirectory() as folder:
            drawn = os.path.join(folder, "icon.png")
            with open(drawn, "wb") as out:
                out.write(icon.png(icon.render()))
            self.assertTrue(icon.pixels(ICON) == icon.pixels(drawn),
                            "the committed icon is not what icon.py draws now: python3 -I tools/fdroid/icon.py " + ICON)


if __name__ == "__main__":
    unittest.main()
