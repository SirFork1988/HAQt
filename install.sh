#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$(readlink -f "$0")")"
PY="${PYTHON:-python3}"
command -v "$PY" >/dev/null || { echo 'Python 3.11+ is required. Install it with your distribution package manager, then retry.' >&2; exit 1; }
"$PY" -c 'import sys;assert sys.version_info >= (3,11)' || { echo 'Python 3.11+ is required.' >&2; exit 1; }
"$PY" -m venv --help >/dev/null || { echo 'Install your distribution Python venv package.' >&2; exit 1; }
prefix="${HAQT_HOME:-$HOME/.local/share/haqt}"
mkdir -p "$prefix"
if "$PY" -c 'import PySide6.QtWidgets,PySide6.QtWebSockets,requests,keyring' >/dev/null 2>&1; then
  "$PY" -m venv --system-site-packages "$prefix/venv"
  if "$prefix/venv/bin/python" -c 'import setuptools,wheel; assert int(setuptools.__version__.split(".")[0]) >= 68' >/dev/null 2>&1; then
    "$prefix/venv/bin/python" -m pip install --no-deps --no-build-isolation .
  else
    "$prefix/venv/bin/python" -m pip install --no-deps .
  fi
else
  "$PY" -m venv "$prefix/venv"
  "$prefix/venv/bin/python" -m pip install .
fi
"$prefix/venv/bin/haqt" --check
mkdir -p "$HOME/.local/bin" "$HOME/.local/share/applications"
if [[ -e "$HOME/.local/bin/haqt" || -L "$HOME/.local/bin/haqt" ]]; then
 [[ "$(readlink -f "$HOME/.local/bin/haqt")" == "$(readlink -f "$prefix/venv/bin/haqt")" ]] || { echo 'Existing unrelated haqt launcher. Not overwriting it.' >&2; exit 1; }
else ln -s "$prefix/venv/bin/haqt" "$HOME/.local/bin/haqt"; fi
"$prefix/venv/bin/python" - "$prefix" <<'PY'
from pathlib import Path
import sys
from importlib.resources import files
p=Path(sys.argv[1]);desktop=Path.home()/'.local/share/applications/haqt.desktop'
icon=p/'haqt.svg';icon.write_bytes(files('haqt').joinpath('assets/haqt.svg').read_bytes())
if desktop.exists() and 'X-HAQt-Installer=true' not in desktop.read_text():raise SystemExit('Existing unrelated desktop entry, not overwriting')
exe=str(p/'venv/bin/haqt').replace('\\','\\\\').replace('"','\\"')
desktop.write_text(f'[Desktop Entry]\nType=Application\nName=HAQt\nComment=Native Home Assistant dashboard\nExec="{exe}"\nIcon={icon}\nTerminal=false\nCategories=Utility;\nX-HAQt-Installer=true\n')
PY
echo "HAQt installed. Run $HOME/.local/bin/haqt --configure or open HAQt from your applications menu."
