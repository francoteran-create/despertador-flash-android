#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
model=app/src/main/assets/sign/holistic_landmarker.task
digest=e2dab61191e2dcd0a15f943d8e3ed1dce13c82dfa597b9dd39f562975a50c3f8
if [[ -f "$model" ]] && printf '%s  %s\n' "$digest" "$model" | sha256sum --check --status; then
  exit 0
fi
mkdir -p "$(dirname "$model")"
partial=$(mktemp "$(dirname "$model")/.holistic.XXXXXXXX")
trap 'rm -f "$partial"' EXIT
curl --fail --location --retry 3 --silent --show-error \
  'https://storage.googleapis.com/mediapipe-models/holistic_landmarker/holistic_landmarker/float16/1/holistic_landmarker.task' \
  --output "$partial"
printf '%s  %s\n' "$digest" "$partial" | sha256sum --check
mv "$partial" "$model"
