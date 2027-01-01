"""Verify the appearance screen's localized strings and icons in a built 100Gram APK."""
from pathlib import Path
import re
import runpy
import sys
import zipfile

root = Path(__file__).resolve().parents[2]
src = root / 'TMessagesProj/src/main'
helpers = runpy.run_path(str(root / 'Tools/hundredgram/ui-shell-qa/verify-localization.py'))
catalog = (src / 'assets/hg-icons.txt').read_bytes()
names = catalog.decode('utf-8').splitlines()
assert names == sorted(set(names))
assert all(re.fullmatch(r'[a-z0-9_]+', name) for name in names)
mapping = (src / 'java/org/telegram/ui/HgIconMap.java').read_text(encoding='utf-8')
for pack in ('solar', 'remix'):
    matches = re.findall(pack + r'\.put\(R\.drawable\.(\w+), R\.drawable\.(\w+)\);', mapping)
    assert len(matches) == len(dict(matches)) >= 500
    print(pack, len(matches), 'mapped resource IDs')

with zipfile.ZipFile(sys.argv[1]) as apk:
    assert apk.read('assets/hg-icons.txt') == catalog
    for language, folder in [('en', 'values'), ('ru', 'values-ru')]:
        table = helpers['unpack_strings'](apk.read(f'assets/localization_{language}.bin'))
        expected = helpers['strings'](folder, ['hundredgram_widgets.xml', 'hundredgram_appearance.xml'])
        assert all(key in expected for key in ('AppNavigation', 'IconPacks', 'PillStackPills', 'hg_picker_live'))
        for key, text in expected.items():
            assert table.get(helpers['hash32'](key)) == text, (language, key)
        print(language, len(expected), 'appearance strings verified')
