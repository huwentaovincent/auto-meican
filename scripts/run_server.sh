#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "$0")/.."

if [ -f ".env" ]; then
  # shellcheck disable=SC1091
  . scripts/load_env.sh
fi

mkdir -p data
exec ./mvnw spring-boot:run
