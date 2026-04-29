#!/usr/bin/env bash

if [ ! -f ".env" ]; then
  if [ "${BASH_SOURCE[0]}" != "$0" ]; then
    return 0
  fi
  exit 0
fi

eval "$(
  python3 - <<'PY'
import re
import shlex
from pathlib import Path

env_path = Path(".env")
key_pattern = re.compile(r"^[A-Za-z_][A-Za-z0-9_]*$")

for raw_line in env_path.read_text().splitlines():
    line = raw_line.strip()
    if not line or line.startswith("#"):
        continue
    if line.startswith("export "):
        line = line[len("export "):].lstrip()
    if "=" not in line:
        continue

    key, value = line.split("=", 1)
    key = key.strip()
    if not key_pattern.match(key):
        continue

    value = value.strip()
    if len(value) >= 2 and value[0] == value[-1] and value[0] in {"'", '"'}:
        value = value[1:-1]

    print(f"export {key}={shlex.quote(value)}")
PY
)"
