#!/usr/bin/env bash
# packages/protocol'deki .proto dosyalarından Swift kodu üretir (macOS NexusKit için).
# Gerekenler: protoc ve protoc-gen-swift (macOS'ta: brew install protobuf swift-protobuf).
# Kotlin tarafı üretimi Gradle'daki Wire eklentisi kendisi yapar.
set -euo pipefail
root="$(cd "$(dirname "$0")/.." && pwd)"
out="$root/apps/macos/NexusKit/Sources/NexusProtocol"
find "$out" -name '*.pb.swift' -delete
protoc \
  --proto_path="$root/packages/protocol/proto" \
  --swift_opt=Visibility=Public \
  --swift_opt=FileNaming=PathToUnderscores \
  --swift_out="$out" \
  "$root"/packages/protocol/proto/nexus/v1/*.proto
echo "Swift protobuf kodu üretildi: $out"
