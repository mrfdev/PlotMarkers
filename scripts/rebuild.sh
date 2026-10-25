#!/bin/sh
set -eu

cd "$(dirname "$0")/.."
exec ./gradlew --no-daemon clean build docsCheck "$@"
