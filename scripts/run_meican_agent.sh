#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "$0")/.."

if [ -f ".env" ]; then
  # shellcheck disable=SC1091
  . scripts/load_env.sh
fi

if [ -x ".venv-agent/bin/adk" ]; then
  exec .venv-agent/bin/adk web --port "${ADK_PORT:-8081}"
fi

exec adk web --port "${ADK_PORT:-8081}"
