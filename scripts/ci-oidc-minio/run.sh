#!/usr/bin/env bash
# Local validation of the OIDC -> STS -> S3 cache architecture with MinIO.
# Free, no real secrets: loopback-only IdP and MinIO root creds minioadmin/minioadmin.
set -euo pipefail
cd "$(dirname "$0")"
mkdir -p data

# MinIO is not published on Docker Hub anymore and dl.min.io returns 410 (checked 2026-12).
# Fallback: extract the MinIO binary from the bitnamilegacy image (or set MINIO_BIN=/path/to/minio).
if [ ! -x ./minio ]; then
  if [ -n "${MINIO_BIN:-}" ]; then
    cp "$MINIO_BIN" ./minio
  else
    cid=$(docker create bitnamilegacy/minio:latest)
    docker cp "$cid":/opt/bitnami/minio/bin/minio ./minio
    docker rm "$cid" >/dev/null
  fi
  chmod +x ./minio
fi

cleanup() {
  [ -f idp.pid ] && kill "$(cat idp.pid)" 2>/dev/null || true
  [ -f minio.pid ] && kill "$(cat minio.pid)" 2>/dev/null || true
  rm -f idp.pid minio.pid
}
trap cleanup EXIT

python3 idp.py serve 8099 http://127.0.0.1:8099 >idp.log 2>&1 &
echo $! > idp.pid

MINIO_ROOT_USER=minioadmin MINIO_ROOT_PASSWORD=minioadmin \
MINIO_IDENTITY_OPENID_CONFIG_URL=http://127.0.0.1:8099/.well-known/openid-configuration \
MINIO_IDENTITY_OPENID_CLIENT_ID=sts.amazonaws.com \
MINIO_IDENTITY_OPENID_CLAIM_NAME=policy \
MINIO_IDENTITY_OPENID_SCOPES=openid \
MINIO_IDENTITY_OPENID_REDIRECT_URI=http://127.0.0.1:10000/oauth/callback \
./minio server ./data --address 127.0.0.1:9000 --console-address 127.0.0.1:9001 >minio.log 2>&1 &
echo $! > minio.pid

python3 - <<'PY'
import time, urllib.request
for url in ["http://127.0.0.1:8099/.well-known/openid-configuration", "http://127.0.0.1:9000/minio/health/live"]:
    for _ in range(60):
        try:
            urllib.request.urlopen(url, timeout=1).read()
            break
        except Exception:
            time.sleep(0.2)
    else:
        raise SystemExit(f"not ready: {url}")
PY

printf '[default]\nregion = us-east-1\ns3 =\n  addressing_style = path\n' > awsconfig
AWS_CONFIG_FILE="$PWD/awsconfig" AWS_ACCESS_KEY_ID=minioadmin AWS_SECRET_ACCESS_KEY=minioadmin \
AWS_DEFAULT_REGION=us-east-1 AWS_EC2_METADATA_DISABLED=true \
aws --endpoint-url http://127.0.0.1:9000 s3 mb "s3://ci-cache" 2>/dev/null || true

python3 validate.py
