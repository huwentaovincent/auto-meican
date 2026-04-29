#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "$0")/.."

if [ ! -f ".env" ]; then
  echo "Missing .env. Run: cp .env.example .env" >&2
  exit 1
fi

# shellcheck disable=SC1091
. scripts/load_env.sh

if [ ! -x ".venv-agent/bin/adk" ]; then
  echo "Missing ADK virtualenv. Run: ./scripts/setup_agent.sh" >&2
  exit 1
fi

mkdir -p data

cleanup() {
  if [ -n "${SERVER_PID:-}" ]; then
    kill "$SERVER_PID" 2>/dev/null || true
  fi
}
trap cleanup EXIT INT TERM

./scripts/run_server.sh &
SERVER_PID=$!

echo "Spring Boot starting on http://localhost:${SERVER_PORT:-8080}"
echo "Waiting 8 seconds before starting ADK agent..."
sleep 8

# shellcheck disable=SC1091
. .venv-agent/bin/activate
exec ./scripts/run_meican_agent.sh
