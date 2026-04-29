#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "$0")/.."

if [ -f ".env" ]; then
  set -a
  # shellcheck disable=SC1091
  . ".env"
  set +a
fi

if [ -x ".venv-agent/bin/adk" ]; then
  exec .venv-agent/bin/adk web --port "${ADK_PORT:-8081}"
fi

exec adk web --port "${ADK_PORT:-8081}"
