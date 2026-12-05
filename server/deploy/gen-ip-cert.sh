#!/usr/bin/env bash
# Generate a 10-year self-signed ECDSA P-256 certificate for a bare VPS IP (no domain needed)
# and print the exact SHA-256 fingerprint to paste into the Android app & Kin mcp-bridges.json.
set -euo pipefail

if [[ $# -lt 1 ]]; then
  echo "Usage: $0 <VPS_PUBLIC_IP> [HIGH_PORT] [OUT_DIR]" >&2
  exit 1
fi

VPS_IP="$1"
HIGH_PORT="${2:-54321}"
OUT_DIR="${3:-./certs}"
mkdir -p "$OUT_DIR"

KEY_FILE="$OUT_DIR/server.key"
CERT_FILE="$OUT_DIR/server.crt"

openssl req -x509 -newkey ec -pkeyopt ec_paramgen_curve:prime256v1 \
  -keyout "$KEY_FILE" -out "$CERT_FILE" \
  -days 3650 -nodes \
  -subj "/CN=$VPS_IP" \
  -addext "subjectAltName=IP:$VPS_IP" \
  -addext "basicConstraints=CA:FALSE" \
  -addext "keyUsage=digitalSignature,keyEncipherment" \
  -addext "extendedKeyUsage=serverAuth"

chmod 600 "$KEY_FILE"
chmod 644 "$CERT_FILE"
# Allow non-root Docker container (uid 10001) to read the mounted private key when run as root
if [[ "$(id -u)" -eq 0 ]]; then
  chown 10001:10001 "$KEY_FILE" "$CERT_FILE"
else
  echo "Note: if deploying via non-root Docker (uid 10001), run: sudo chown 10001:10001 $KEY_FILE $CERT_FILE"
fi

HEX_PIN="$(openssl x509 -in "$CERT_FILE" -outform DER | openssl dgst -sha256 -binary | xxd -p -c 64)"
B64_PIN="$(openssl x509 -in "$CERT_FILE" -outform DER | openssl dgst -sha256 -binary | openssl base64 -A)"

echo ""
echo "=== Generated self-signed ECDSA certificate for IP: $VPS_IP ==="
echo "Cert: $CERT_FILE"
echo "Key:  $KEY_FILE"
echo ""
echo "Paste EITHER fingerprint below into Android App & Kin data/mcp-bridges.json (tlsPinSha256):"
echo "  sha256/$B64_PIN"
echo "  $HEX_PIN"
echo ""
echo "Android & Kin Base URL:"
echo "  https://$VPS_IP:$HIGH_PORT"
