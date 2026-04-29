#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "$0")/.."

if [ -f ".env" ]; then
  # shellcheck disable=SC1091
  . scripts/load_env.sh
fi

if [ -x ".venv-agent/bin/python" ]; then
  exec .venv-agent/bin/python -m meican_assistant.dingtalk_bot
fi

exec python3 -m meican_assistant.dingtalk_bot
