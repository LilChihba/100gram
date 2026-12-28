"""Host-only checks for exact neutral APK content/signature separation."""
import pathlib
import tempfile
import unittest
import warnings
import zipfile
import verify_apk_content


class ResignContentTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.old = pathlib.Path(self.temp.name) / "old.apk"
        self.new = pathlib.Path(self.temp.name) / "new.apk"
        self.entries = [("classes.dex", b"synthetic-dex"), ("AndroidManifest.xml", b"manifest"),
                        ("lib/x86_64/libfake.so", b"synthetic-native"),
                        ("META-INF/", b""), ("META-INF/license.txt", b"keep"),
                        ("assets/", b""), ("assets/text", b"public synthetic")]

    def write(self, path, entries):
        with zipfile.ZipFile(path, "w") as archive:
            for name, data in entries:
                archive.writestr(name, data)

    def test_only_standard_signature_sidecars_may_change(self):
        self.write(self.old, self.entries + [("META-INF/old.SF", b"old"),
                                            ("META-INF/old.RSA", b"old"),
                                            ("META-INF/MANIFEST.MF", b"old")])
        self.write(self.new, self.entries + [("META-INF/new.SF", b"new"),
                                            ("META-INF/new.RSA", b"new"),
                                            ("META-INF/MANIFEST.MF", b"new")])
        self.assertEqual(verify_apk_content.compare(self.old, self.new), len(self.entries))

    def test_reject_modified_added_removed_entries_including_directories_and_other_meta_inf(self):
        self.write(self.old, self.entries)
        variants = [self.entries[1:],
                    self.entries + [("META-INF/notes.txt", b"added")],
                    self.entries + [("extra/", b"")],
                    [(name, b"changed" if name == "classes.dex" else data) for name, data in self.entries],
                    [(name, b"changed" if name == "META-INF/license.txt" else data) for name, data in self.entries]]
        for entries in variants:
            self.write(self.new, entries)
            with self.assertRaises(RuntimeError):
                verify_apk_content.compare(self.old, self.new)

    def test_reject_duplicate_even_signature_entry(self):
        self.write(self.old, self.entries)
        with warnings.catch_warnings():
            warnings.simplefilter("ignore", UserWarning)
            self.write(self.new, self.entries + [("META-INF/dup.SF", b"a"), ("META-INF/dup.SF", b"b")])
        with self.assertRaisesRegex(RuntimeError, "Duplicate"):
            verify_apk_content.compare(self.old, self.new)


if __name__ == "__main__":
    unittest.main()
