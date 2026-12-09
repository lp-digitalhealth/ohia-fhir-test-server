#!/usr/bin/env bash
# Replaces the HAPI used by the end-to-end checks with a new, empty one (Docker). Used as
# HAPI_RESET_CMD by run_all.sh. Env: HAPI_IMAGE (default hapiproject/hapi:latest), HAPI_PORT (default 8090).
set -eu
docker rm -f e2e-hapi >/dev/null 2>&1 || true
docker run -d --name e2e-hapi -p "${HAPI_PORT:-8090}:8080" \
  -e HAPI_FHIR_FHIR_VERSION=R4 \
  -e HAPI_FHIR_SUBSCRIPTION_RESTHOOK_ENABLED=true \
  -e HAPI_FHIR_ALLOW_EXTERNAL_REFERENCES=true \
  "${HAPI_IMAGE:-hapiproject/hapi:latest}" >/dev/null
