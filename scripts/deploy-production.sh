#!/usr/bin/env bash
set -euo pipefail

# Production atomic deployment script for collaboration-server (systemd) + Web SPA (Caddy).
# Preserves production Flyway migration history (V1..V45+ external directory) byte-for-byte
# and appends only newly introduced migration versions.

RELEASE_TAG="${RELEASE_TAG:?RELEASE_TAG is required (e.g. main-73413e9)}"
STAGE_DIR="${STAGE_DIR:-/opt/Grade3_Work-releases/${RELEASE_TAG}}"
DEPLOY_BACKEND="${DEPLOY_BACKEND:-true}"
DEPLOY_WEB="${DEPLOY_WEB:-true}"
CADDY_HOST="${CADDY_HOST:-39.96.84.51}"

if [[ ! "$RELEASE_TAG" =~ ^[a-zA-Z0-9._-]+$ ]]; then
  echo "ERROR: Invalid RELEASE_TAG: $RELEASE_TAG" >&2
  exit 1
fi

DROPIN_DIR="/etc/systemd/system/collaboration-server.service.d"
CD_DROPIN="${DROPIN_DIR}/zzzzzzzzzzzzzzz-cd-current.conf"
WEB_ROOT="/srv/pandora-web"
WEB_CURRENT="${WEB_ROOT}/current"
BACKUP_ROOT="/root/workpanel-backups"
TIMESTAMP="$(date +%Y%m%d-%H%M%S)"
BACKUP_DIR="${BACKUP_ROOT}/cd-${TIMESTAMP}-${RELEASE_TAG}"

mkdir -p "$BACKUP_DIR"

echo "=== [1/7] Validating uploaded artifacts in ${STAGE_DIR} ==="
if [[ "$DEPLOY_BACKEND" == "true" ]]; then
  (cd "$STAGE_DIR" && sha256sum -c collaboration-server-1.0.0.jar.sha256)
  test -s "${STAGE_DIR}/collaboration-server-1.0.0.jar"
  test -d "${STAGE_DIR}/repo-migrations"
fi
if [[ "$DEPLOY_WEB" == "true" ]]; then
  (cd "$STAGE_DIR" && sha256sum -c web-dist.tar.gz.sha256)
  test -s "${STAGE_DIR}/web-dist.tar.gz"
fi

echo "=== [2/7] Capturing live state for rollback ==="
HAD_CD_DROPIN="false"
if [[ -f "$CD_DROPIN" ]]; then
  HAD_CD_DROPIN="true"
  cp -a "$CD_DROPIN" "${BACKUP_DIR}/previous-cd-dropin.conf"
fi
cp -a "${DROPIN_DIR}" "${BACKUP_DIR}/systemd-dropins-before"

PREV_WEB_TARGET=""
if [[ -L "$WEB_CURRENT" ]]; then
  PREV_WEB_TARGET="$(readlink -f "$WEB_CURRENT" || true)"
  echo "$PREV_WEB_TARGET" > "${BACKUP_DIR}/previous-web-target.txt"
fi

ACTIVE_EXEC_START="$(systemctl show -p ExecStart --value collaboration-server.service || true)"
ACTIVE_MIGRATIONS_DIR=""
if [[ "$ACTIVE_EXEC_START" =~ --spring\.flyway\.locations=filesystem:([^[:space:]\;]+) ]]; then
  ACTIVE_MIGRATIONS_DIR="${BASH_REMATCH[1]}"
fi
if [[ -z "$ACTIVE_MIGRATIONS_DIR" || ! -d "$ACTIVE_MIGRATIONS_DIR" ]]; then
  # Fallback to newest existing release with a migrations directory
  ACTIVE_MIGRATIONS_DIR="$(find /opt/Grade3_Work-releases -maxdepth 2 -type d -name migrations 2>/dev/null | xargs -r ls -1dt | head -n 1 || true)"
fi
if [[ "$DEPLOY_BACKEND" == "true" ]]; then
  if [[ -z "$ACTIVE_MIGRATIONS_DIR" || ! -d "$ACTIVE_MIGRATIONS_DIR" ]]; then
    echo "ERROR: Cannot locate active production Flyway migrations directory." >&2
    exit 1
  fi
  echo "Active production migrations directory: ${ACTIVE_MIGRATIONS_DIR}"
fi

echo "=== [3/7] Backing up production database (workpanel_annual2026) ==="
if [[ "$DEPLOY_BACKEND" == "true" ]]; then
  docker exec collaboration-data-postgres-1 pg_dump -U workpanel -Fc workpanel_annual2026 > "${BACKUP_DIR}/workpanel_annual2026.dump"
  test -s "${BACKUP_DIR}/workpanel_annual2026.dump"
  docker exec -i collaboration-data-postgres-1 pg_restore --list < "${BACKUP_DIR}/workpanel_annual2026.dump" > /dev/null
  echo "Database backup verified: ${BACKUP_DIR}/workpanel_annual2026.dump"
  # Optional off-host OSS backup archive (non-blocking unless OSS_BACKUP_REQUIRED=true).
  if [[ -f /etc/workpanel/backend.env ]]; then
    while IFS='=' read -r k v || [[ -n "$k" ]]; do
      [[ "$k" =~ ^OSS_(BUCKET|PREFIX|REGION|ENDPOINT|ACCESS_KEY_ID|ACCESS_KEY_SECRET|SECURITY_TOKEN|BACKUP_REQUIRED)$ ]] || continue
      v="${v%$'\r'}"; v="${v%\"}"; v="${v#\"}"; v="${v%\'}"; v="${v#\'}"
      if [[ -z "${!k:-}" && -n "$v" ]]; then export "$k=$v"; fi
    done < /etc/workpanel/backend.env
  fi
  if command -v ossutil >/dev/null 2>&1 && [[ -n "${OSS_BUCKET:-}" ]]; then
    OSS_PREFIX_CLEAN="${OSS_PREFIX:-workpanel}"
    OSS_PREFIX_CLEAN="${OSS_PREFIX_CLEAN#/}"; OSS_PREFIX_CLEAN="${OSS_PREFIX_CLEAN%/}"
    OSS_REGION_EFF="${OSS_REGION:-cn-beijing}"
    OSS_ENDPOINT_EFF="${OSS_ENDPOINT:-https://oss-${OSS_REGION_EFF}.aliyuncs.com}"
    OSS_DUMP_URI="oss://${OSS_BUCKET}/${OSS_PREFIX_CLEAN}/backups/prod/${RELEASE_TAG}/workpanel_annual2026-${TIMESTAMP}.dump"
    if OSS_SESSION_TOKEN="${OSS_SESSION_TOKEN:-${OSS_SECURITY_TOKEN:-}}" ossutil cp "${BACKUP_DIR}/workpanel_annual2026.dump" "$OSS_DUMP_URI" --region "$OSS_REGION_EFF" --endpoint "$OSS_ENDPOINT_EFF" --force; then
      echo "Database backup archived to OSS: ${OSS_DUMP_URI}"
    elif [[ "${OSS_BACKUP_REQUIRED:-false}" == "true" ]]; then
      echo "ERROR: Required OSS backup upload failed: ${OSS_DUMP_URI}" >&2
      exit 1
    else
      echo "WARNING: Off-host OSS backup upload failed (continuing because OSS_BACKUP_REQUIRED!=true)" >&2
    fi
  elif [[ "${OSS_BACKUP_REQUIRED:-false}" == "true" ]]; then
    echo "ERROR: Required OSS backup needs ossutil and OSS_BUCKET." >&2
    exit 1
  else
    echo "Skipping off-host OSS backup (ossutil or OSS_BUCKET not configured on host)."
  fi
  # An authoritative database can legitimately have no published OSS asset catalog.
  # Its manifest endpoint returns 404 by contract, not because the API is unhealthy.
  HAS_ASSET_CATALOG="$(docker exec collaboration-data-postgres-1 psql -X -qAt -v ON_ERROR_STOP=1 -U workpanel -d workpanel_annual2026 -c 'SELECT EXISTS (SELECT 1 FROM asset_current c JOIN asset_releases r ON r.id=c.release_id WHERE c.id=1)')"
  if [[ "$HAS_ASSET_CATALOG" != "t" && "$HAS_ASSET_CATALOG" != "f" ]]; then
    echo "ERROR: Cannot determine current published asset catalog." >&2
    exit 1
  fi
fi

rollback() {
  echo "!!! DEPLOYMENT VERIFICATION FAILED — INITIATING AUTOMATIC ROLLBACK !!!" >&2
  if [[ "$DEPLOY_WEB" == "true" && -n "$PREV_WEB_TARGET" && -d "$PREV_WEB_TARGET" ]]; then
    ln -sfn "$PREV_WEB_TARGET" "$WEB_CURRENT"
    echo "Restored Web symlink -> ${PREV_WEB_TARGET}" >&2
  fi
  if [[ "$DEPLOY_BACKEND" == "true" ]]; then
    if [[ "$HAD_CD_DROPIN" == "true" && -f "${BACKUP_DIR}/previous-cd-dropin.conf" ]]; then
      cp -a "${BACKUP_DIR}/previous-cd-dropin.conf" "$CD_DROPIN"
    else
      rm -f "$CD_DROPIN"
    fi
    systemctl daemon-reload
    systemctl restart collaboration-server.service || true
    echo "Restored backend systemd drop-in and restarted collaboration-server.service" >&2
    echo "=== Recent journalctl logs ===" >&2
    journalctl -u collaboration-server.service -n 80 --no-pager >&2 || true
  fi
  exit 1
}

echo "=== [4/7] Preparing external Flyway migrations (preserving V1..V45+ checksums) ==="
if [[ "$DEPLOY_BACKEND" == "true" ]]; then
  MIGRATIONS_DEST="${STAGE_DIR}/migrations"
  rm -rf "$MIGRATIONS_DEST"
  mkdir -p "$MIGRATIONS_DEST"
  cp -a "${ACTIVE_MIGRATIONS_DIR}/." "$MIGRATIONS_DEST/"

  # Compute highest numeric Flyway version already installed on production so skipped historical
  # numbers (e.g. V32/V33 in repo vs prod V31->V34) are NEVER backfilled.
  max_existing_ver=0
  for existing_sql in "${MIGRATIONS_DEST}"/V*__*.sql; do
    [[ -f "$existing_sql" ]] || continue
    ebase="$(basename "$existing_sql")"
    ever="${ebase%%__*}"
    ever_num="${ever#V}"
    if [[ "$ever_num" =~ ^[0-9]+$ ]] && (( 10#$ever_num > max_existing_ver )); then
      max_existing_ver=$((10#$ever_num))
    fi
  done
  echo "Highest existing production Flyway version: V${max_existing_ver}"

  added_count=0
  for src_sql in "${STAGE_DIR}"/repo-migrations/V*__*.sql; do
    [[ -f "$src_sql" ]] || continue
    base_name="$(basename "$src_sql")"
    ver_prefix="${base_name%%__*}"
    ver_num="${ver_prefix#V}"
    if [[ ! "$ver_num" =~ ^[0-9]+$ ]] || (( 10#$ver_num <= max_existing_ver )); then
      continue
    fi
    cp -a "$src_sql" "${MIGRATIONS_DEST}/${base_name}"
    echo "  + Appended new migration: ${base_name}"
    added_count=$((added_count + 1))
  done
  echo "Migrations prepared in ${MIGRATIONS_DEST} (newly appended: ${added_count}, total: $(ls -1 "${MIGRATIONS_DEST}"/V*.sql | wc -l))"
fi

echo "=== [5/7] Deploying Web SPA ==="
if [[ "$DEPLOY_WEB" == "true" ]]; then
  WEB_TMP="${WEB_ROOT}/${RELEASE_TAG}.tmp-${TIMESTAMP}"
  WEB_DEST="${WEB_ROOT}/${RELEASE_TAG}"
  rm -rf "$WEB_TMP"
  mkdir -p "$WEB_TMP"
  tar -xzf "${STAGE_DIR}/web-dist.tar.gz" -C "$WEB_TMP"
  if [[ ! -f "${WEB_TMP}/index.html" ]]; then
    echo "ERROR: web-dist.tar.gz missing index.html" >&2
    rm -rf "$WEB_TMP"
    rollback
  fi
  chmod -R a+rX "$WEB_TMP"
  rm -rf "$WEB_DEST"
  mv "$WEB_TMP" "$WEB_DEST"
  ln -sfn "$WEB_DEST" "$WEB_CURRENT"
  echo "Web symlink switched -> ${WEB_DEST}"
fi

echo "=== [6/7] Switching backend systemd drop-in and restarting service ==="
if [[ "$DEPLOY_BACKEND" == "true" ]]; then
  cat > "${CD_DROPIN}.tmp" <<EOF
[Service]
ExecStart=
ExecStart=/usr/bin/java -Xmx512m -jar ${STAGE_DIR}/collaboration-server-1.0.0.jar --spring.flyway.locations=filesystem:${STAGE_DIR}/migrations
EOF
  chmod 0644 "${CD_DROPIN}.tmp"
  mv "${CD_DROPIN}.tmp" "$CD_DROPIN"
  systemctl daemon-reload
  systemctl restart collaboration-server.service
fi

echo "=== [7/7] Verifying health and smoke checks ==="
if [[ "$DEPLOY_BACKEND" == "true" ]]; then
  healthy="false"
  for i in $(seq 1 45); do
    if curl -fsS --max-time 3 http://127.0.0.1:8080/api/health 2>/dev/null | grep -q '"UP"'; then
      healthy="true"
      break
    fi
    sleep 2
  done
  if [[ "$healthy" != "true" ]]; then
    echo "ERROR: Backend did not become UP on 127.0.0.1:8080/api/health within 90s" >&2
    rollback
  fi
  if [[ "$(systemctl is-active collaboration-server.service)" != "active" ]]; then
    echo "ERROR: collaboration-server.service is not active" >&2
    rollback
  fi
  restarts="$(systemctl show -p NRestarts --value collaboration-server.service)"
  if [[ "$restarts" != "0" ]]; then
    echo "ERROR: collaboration-server.service has NRestarts=${restarts}" >&2
    rollback
  fi
  curl -fsS --max-time 5 -H "Host: ${CADDY_HOST}" http://127.0.0.1/api/health | grep -q '"UP"' || rollback
  if [[ "$HAS_ASSET_CATALOG" == "t" ]]; then
    curl -fsS --max-time 5 -H "Host: ${CADDY_HOST}" http://127.0.0.1/api/assets/manifest | grep -q '"items"' || rollback
  else
    echo "No published asset catalog in current database; manifest 404 is expected."
  fi
fi

if [[ "$DEPLOY_WEB" == "true" ]]; then
  curl -fsS --max-time 5 -H "Host: ${CADDY_HOST}" http://127.0.0.1/ | grep -qi '<!doctype html>' || rollback
fi

echo "=== Pruning old CD releases and backups to protect disk space ==="
if [[ "$DEPLOY_BACKEND" == "true" ]]; then
  # Keep newest 4 main-* backend release directories (never remove current STAGE_DIR)
  active_mig_parent="$(dirname "${ACTIVE_MIGRATIONS_DIR}")"
  mapfile -t old_backend_releases < <(ls -1dt /opt/Grade3_Work-releases/main-* 2>/dev/null | tail -n +5 || true)
  for dir in "${old_backend_releases[@]}"; do
    if [[ -n "$dir" && "$dir" != "$STAGE_DIR" && "$dir" != "$active_mig_parent" ]]; then
      rm -rf "$dir"
      echo "Pruned old backend release: $dir"
    fi
  done
fi

if [[ "$DEPLOY_WEB" == "true" ]]; then
  # Keep newest 4 main-* web release directories (never remove active target)
  ACTIVE_WEB_TARGET="$(readlink -f "$WEB_CURRENT" || true)"
  mapfile -t old_web_releases < <(ls -1dt "${WEB_ROOT}"/main-* 2>/dev/null | tail -n +5 || true)
  for dir in "${old_web_releases[@]}"; do
    if [[ -n "$dir" && "$dir" != "$ACTIVE_WEB_TARGET" ]]; then
      rm -rf "$dir"
      echo "Pruned old web release: $dir"
    fi
  done
fi

# Keep newest 5 automated CD backups (manual backups untouched)
mapfile -t old_cd_backups < <(ls -1dt "${BACKUP_ROOT}"/cd-* 2>/dev/null | tail -n +6 || true)
for dir in "${old_cd_backups[@]}"; do
  if [[ -n "$dir" && "$dir" != "$BACKUP_DIR" ]]; then
    rm -rf "$dir"
    echo "Pruned old CD backup: $dir"
  fi
done

echo "=== Deployment ${RELEASE_TAG} succeeded! Disk usage: ==="
df -h /
