#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
mode=${1:-}; shift || true
java_bin=${JAVA_HOME:+"$JAVA_HOME/bin/"}java
keytool_bin=${JAVA_HOME:+"$JAVA_HOME/bin/"}keytool
mkdir -p .artifacts
private_dir=$(mktemp -d .artifacts/mesh-preview.XXXXXXXX)
chmod 700 "$private_dir"
trap 'rm -rf "$private_dir"; unset GLYPHIX_MESH_KEYSTORE_PASSWORD' EXIT
trap 'exit 130' INT
trap 'exit 143' TERM
"$java_bin" com.sun.tools.javac.Main -d "$private_dir" app/src/main/java/com/glyphix/app/logic/mesh/*.java tools/mesh-preview/*.java
case "$mode" in
  host)
    host=${1:-127.0.0.1}; port=${2:-0}; seconds=${3:-15}; peers=${4:-1}
    export GLYPHIX_MESH_KEYSTORE_PASSWORD=$(openssl rand -hex 24)
    "$keytool_bin" -genkeypair -alias mesh-preview -keyalg EC -groupname secp256r1 -validity 1 -dname 'CN=Glyphix ephemeral preview' -storetype PKCS12 -keystore "$private_dir/identity.p12" -storepass:env GLYPHIX_MESH_KEYSTORE_PASSWORD -keypass:env GLYPHIX_MESH_KEYSTORE_PASSWORD >/dev/null 2>&1
    chmod 600 "$private_dir/identity.p12"
    "$java_bin" -cp "$private_dir" MeshPreviewHost "$host" "$port" "$seconds" "$peers" "$private_dir/identity.p12"
    ;;
  viewer) "$java_bin" -cp "$private_dir" MeshPreviewViewer ;;
  *) printf 'Usage: %s host [local-ip] [port] [seconds] [peers] | viewer\n' "$0"; exit 2 ;;
esac
