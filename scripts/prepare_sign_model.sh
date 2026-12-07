#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
directory=app/src/main/assets/sign
mkdir -p "$directory"

prepare() (
  kind=$1
  digest=$2
  model="$directory/$kind.task"
  if [[ -f "$model" ]] && printf '%s  %s\n' "$digest" "$model" | sha256sum --check --status; then
    exit 0
  fi
  partial=$(mktemp "$directory/.$kind.XXXXXXXX")
  trap 'rm -f "$partial"' EXIT
  curl --fail --location --retry 3 --silent --show-error \
    "https://storage.googleapis.com/mediapipe-models/$kind/$kind/float16/1/$kind.task" \
    --output "$partial"
  printf '%s  %s\n' "$digest" "$partial" | sha256sum --check
  mv "$partial" "$model"
)

prepare holistic_landmarker e2dab61191e2dcd0a15f943d8e3ed1dce13c82dfa597b9dd39f562975a50c3f8
prepare hand_landmarker fbc2a30080c3c557093b5ddfc334698132eb341044ccee322ccf8bcf3607cde1

directory=app/src/main/assets/gestures
mkdir -p "$directory"
prepare gesture_recognizer 97952348cf6a6a4915c2ea1496b4b37ebabc50cbbf80571435643c455f2b0482
python3 scripts/pack_shared_hand_model.py
