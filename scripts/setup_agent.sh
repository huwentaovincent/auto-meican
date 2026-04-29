#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "$0")/.."

python3 -m venv .venv-agent
# shellcheck disable=SC1091
. .venv-agent/bin/activate
python -m pip install --upgrade pip
pip install -r requirements-agent.txt
