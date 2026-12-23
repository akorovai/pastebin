#!/usr/bin/env bash
# Builds the six service images under the names the Kubernetes manifests use.
set -euo pipefail
cd "$(dirname "$0")/.."

build() { docker build -f services/Dockerfile -t "pastebin/$2:local" "services/$1"; }

build config config-service
build discovery discovery-service
build authentication auth-service
build hash-generator hash-generator-service
build post post-service
build gateway gateway-service
