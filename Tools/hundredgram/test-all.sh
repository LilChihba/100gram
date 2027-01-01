#!/usr/bin/env bash
# Host checks only; no credentials, Telegram account, device or network required.
set -euo pipefail
cd "$(dirname "$0")/../.."
bash Tools/hundredgram/runtime-test/run.sh
python3 Tools/hundredgram/runtime-test/blur.py
bash Tools/100gram-tests/https/run.sh
python3 Tools/hundredgram-tests/manager_ui.py
python3 Tools/hundredgram-tests/message_menu.py
python3 Tools/hundredgram-tests/navigation_ui.py
python3 Tools/hundredgram-tests/graphite_palette.py
python3 Tools/hundredgram/test_examples_brand.py
python3 Tools/hundredgram/draft-test/test.py
python3 Tools/hundredgram/login-test/test.py
python3 Tools/hundredgram/login-test/dialog.py
python3 Tools/hundredgram-tests/plugin_screen.py
python3 -m unittest discover -s Tools/hundredgram/ui-shell-qa -p 'test_*.py'
