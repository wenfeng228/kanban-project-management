#!/bin/bash
set -euo pipefail
set +x
export LC_ALL=C

cd "$(dirname "$0")/.."

fail() {
  echo "Deployment preflight failed: $1" >&2
  exit 1
}

preflight() {
  if [[ "${KANBAN_PREFLIGHT_USE_ENV:-0}" != 1 && -f .env ]]; then
    set -a
    # shellcheck disable=SC1091
    source .env
    set +a
  fi

  for name in DB_HOST DB_PORT DB_NAME DB_RUNTIME_USER DB_RUNTIME_PASSWORD DB_MIGRATION_USER DB_MIGRATION_PASSWORD MYSQL_ROOT_PASSWORD JWT_SECRET SERVER_ADDRESS SERVER_PORT CORS_ALLOWED_ORIGIN; do
    [[ -n "${!name:-}" ]] || fail "missing $name"
  done
  for name in DB_RUNTIME_PASSWORD DB_MIGRATION_PASSWORD MYSQL_ROOT_PASSWORD JWT_SECRET; do
    [[ "${!name}" != REPLACE_* ]] || fail "replace placeholder in $name"
  done
  [[ "${DB_NAME}" =~ ^[A-Za-z][A-Za-z0-9_]{0,63}$ ]] || fail 'invalid DB_NAME'
  [[ "${DB_RUNTIME_USER}" =~ ^[A-Za-z][A-Za-z0-9_]{0,31}$ ]] || fail 'invalid DB_RUNTIME_USER'
  [[ "${DB_MIGRATION_USER}" =~ ^[A-Za-z][A-Za-z0-9_]{0,31}$ ]] || fail 'invalid DB_MIGRATION_USER'
  [[ "${DB_RUNTIME_USER}" != root && "${DB_MIGRATION_USER}" != root && "${DB_RUNTIME_USER}" != "${DB_MIGRATION_USER}" ]] || fail 'database accounts must be distinct and non-root'
  (( ${#DB_RUNTIME_PASSWORD} >= 16 && ${#DB_RUNTIME_PASSWORD} <= 128 )) || fail 'invalid runtime password length'
  [[ "${DB_RUNTIME_PASSWORD}" =~ ^[A-Za-z0-9_@%+=:,./!?-]+$ ]] || fail 'invalid runtime password characters'
  [[ ${#JWT_SECRET} -ge 43 && "${JWT_SECRET}" =~ ^[A-Za-z0-9+/]+={0,2}$ ]] || fail 'JWT_SECRET must be a sufficiently long Base64 value'
  [[ "${DB_PORT}" =~ ^[0-9]{1,5}$ ]] || fail 'invalid DB_PORT'
  [[ "${SERVER_PORT}" =~ ^[0-9]{1,5}$ ]] || fail 'invalid SERVER_PORT'
  [[ "${CORS_ALLOWED_ORIGIN}" == http://127.0.0.1:3000 ]] || fail 'invalid local CORS origin'
  [[ -x database/init/01-create-runtime-user.sh ]] || fail 'init script is not executable'
  echo 'Deployment preflight passed'
}

verify_inputs() {
  KANBAN_PREFLIGHT_USE_ENV=1 preflight >/dev/null
  local account32 name64
  account32="A$(printf 'b%.0s' {1..31})"
  name64="A$(printf 'b%.0s' {1..63})"
  DB_RUNTIME_USER="${account32}" KANBAN_PREFLIGHT_USE_ENV=1 preflight >/dev/null
  DB_MIGRATION_USER="${account32}" KANBAN_PREFLIGHT_USE_ENV=1 preflight >/dev/null
  DB_NAME="${name64}" KANBAN_PREFLIGHT_USE_ENV=1 preflight >/dev/null
  for invalid in "${account32}x" root "${DB_MIGRATION_USER}"; do
    if (DB_RUNTIME_USER="${invalid}" KANBAN_PREFLIGHT_USE_ENV=1 preflight) >/dev/null 2>&1; then
      fail 'preflight accepted invalid runtime account'
    fi
    if DB_RUNTIME_USER="${invalid}" bash database/init/01-create-runtime-user.sh >/dev/null 2>&1; then
      fail 'init script accepted invalid runtime account'
    fi
  done
  if (DB_MIGRATION_USER="${account32}x" KANBAN_PREFLIGHT_USE_ENV=1 preflight) >/dev/null 2>&1; then fail 'preflight accepted 33-character migration account'; fi
  if DB_MIGRATION_USER="${account32}x" bash database/init/01-create-runtime-user.sh >/dev/null 2>&1; then fail 'init script accepted 33-character migration account'; fi
  if (DB_NAME="${name64}x" KANBAN_PREFLIGHT_USE_ENV=1 preflight) >/dev/null 2>&1; then fail 'preflight accepted 65-character database name'; fi
  if DB_NAME="${name64}x" bash database/init/01-create-runtime-user.sh >/dev/null 2>&1; then fail 'init script accepted 65-character database name'; fi
  if (DB_RUNTIME_PASSWORD='bad password' KANBAN_PREFLIGHT_USE_ENV=1 preflight) >/dev/null 2>&1; then fail 'preflight accepted invalid runtime password'; fi
  if DB_RUNTIME_PASSWORD='bad password' bash database/init/01-create-runtime-user.sh >/dev/null 2>&1; then fail 'init script accepted invalid runtime password'; fi
  echo 'Preflight and init-script input boundaries passed'
}

verify_database() {
  [[ "${KANBAN_TEST_PROJECT:-}" =~ ^kanban_test_[a-z0-9]+$ ]] || fail 'a named disposable test project is required'
  preflight
  local container volume_project health runtime_grants migration_grants
  container=$(docker ps -aq --filter "label=com.docker.compose.project=${KANBAN_TEST_PROJECT}" --filter 'label=com.docker.compose.service=database')
  [[ -n "${container}" && "${container}" != *$'\n'* ]] || fail 'expected one isolated database container'
  volume_project=$(docker volume inspect "${KANBAN_TEST_PROJECT}_mysql_data" --format '{{index .Labels "com.docker.compose.project"}}')
  [[ "${volume_project}" == "${KANBAN_TEST_PROJECT}" ]] || fail 'database volume does not belong to the test project'
  health=$(docker inspect "${container}" --format '{{.State.Health.Status}}')
  [[ "${health}" == healthy ]] || fail 'database is not healthy'

  runtime_grants=$(docker exec "${container}" bash -lc 'MYSQL_PWD="$DB_RUNTIME_PASSWORD" mysql --protocol=tcp -h 127.0.0.1 -u "$DB_RUNTIME_USER" "$DB_NAME" -N -e "SHOW GRANTS FOR CURRENT_USER()"')
  [[ "${runtime_grants}" == *'GRANT USAGE ON *.*'* && "${runtime_grants}" == *'GRANT SELECT, INSERT, UPDATE, DELETE ON'* ]] || fail 'runtime grants are not DML-only'
  [[ "${runtime_grants}" != *'GRANT ALL PRIVILEGES'* && "${runtime_grants}" != *'CREATE'* && "${runtime_grants}" != *'ALTER'* && "${runtime_grants}" != *'DROP'* ]] || fail 'runtime account has elevated privileges'
  if docker exec "${container}" bash -lc 'MYSQL_PWD="$DB_RUNTIME_PASSWORD" mysql --protocol=tcp -h 127.0.0.1 -u "$DB_RUNTIME_USER" "$DB_NAME" -e "CREATE TABLE privilege_probe(id INT)"' >/dev/null 2>&1; then
    fail 'runtime account unexpectedly created a table'
  fi
  if docker exec "${container}" bash -lc 'MYSQL_PWD="$DB_RUNTIME_PASSWORD" mysql --protocol=tcp -h 127.0.0.1 -u "$DB_RUNTIME_USER" "$DB_NAME" -e "CREATE USER privilege_probe@localhost"' >/dev/null 2>&1; then
    fail 'runtime account unexpectedly created a user'
  fi
  migration_grants=$(docker exec "${container}" bash -lc 'MYSQL_PWD="$MYSQL_PASSWORD" mysql --protocol=tcp -h 127.0.0.1 -u "$MYSQL_USER" "$DB_NAME" -N -e "SHOW GRANTS FOR CURRENT_USER()"')
  [[ "${migration_grants}" == *'GRANT ALL PRIVILEGES ON'* ]] || fail 'migration account lacks schema privileges'
  echo 'Isolated database provisioning and privileges passed'
}

verify_topology() {
  [[ "${KANBAN_TEST_PROJECT:-}" =~ ^kanban_test_[a-z0-9]+$ ]] || fail 'a named disposable test project is required'
  preflight
  local service container ports count
  count=$(docker ps -aq --filter "label=com.docker.compose.project=${KANBAN_TEST_PROJECT}" | wc -l | tr -d ' ')
  [[ "${count}" == 3 ]] || fail 'expected exactly three test containers'
  for service in database backend frontend; do
    container=$(docker ps -aq --filter "label=com.docker.compose.project=${KANBAN_TEST_PROJECT}" --filter "label=com.docker.compose.service=${service}")
    [[ -n "${container}" && "${container}" != *$'\n'* ]] || fail "expected one ${service} container"
    [[ "$(docker inspect "${container}" --format '{{.State.Health.Status}}')" == healthy ]] || fail "${service} is not healthy"
    ports=$(docker inspect "${container}" --format '{{json .HostConfig.PortBindings}}')
    if [[ "${service}" == frontend ]]; then
      [[ "${ports}" == '{"80/tcp":[{"HostIp":"127.0.0.1","HostPort":"3000"}]}' ]] || fail 'frontend port is not loopback-only 3000'
    else
      [[ "${ports}" == '{}' || "${ports}" == null ]] || fail "${service} publishes a host port"
    fi
  done
  [[ "$(curl -sS -o /dev/null -w '%{http_code}' http://127.0.0.1:3000/projects)" == 200 ]] || fail 'SPA fallback failed'
  [[ "$(curl -sS -o /dev/null -w '%{http_code}' http://127.0.0.1:3000/api/projects)" == 401 ]] || fail 'Nginx API proxy did not preserve the protected path'
  echo 'Isolated three-service health, gateway and port isolation passed'
}

verify_api() {
  [[ "${KANBAN_TEST_PROJECT:-}" =~ ^kanban_test_[a-z0-9]+$ ]] || fail 'a named disposable test project is required'
  [[ -n "${KANBAN_TEST_OWNER_USERNAME:-}" && -n "${KANBAN_TEST_OWNER_PASSWORD:-}" ]] || fail 'disposable owner credentials are required'
  preflight
  local volume_project base setup_code token project board board_id project_id list_id list_ids ordered card card_id target_id
  volume_project=$(docker volume inspect "${KANBAN_TEST_PROJECT}_mysql_data" --format '{{index .Labels "com.docker.compose.project"}}')
  [[ "${volume_project}" == "${KANBAN_TEST_PROJECT}" ]] || fail 'API test volume does not belong to the test project'
  base=http://127.0.0.1:3000/api
  setup_code=$(python3 -c 'import json,os; print(json.dumps({"username":os.environ["KANBAN_TEST_OWNER_USERNAME"],"password":os.environ["KANBAN_TEST_OWNER_PASSWORD"]}))' |
    curl -sS -o /dev/null -w '%{http_code}' -X POST -H 'Content-Type: application/json' --data-binary @- "${base}/auth/setup")
  [[ "${setup_code}" == 201 || "${setup_code}" == 409 ]] || fail 'owner setup route failed'
  token=$(python3 -c 'import json,os; print(json.dumps({"username":os.environ["KANBAN_TEST_OWNER_USERNAME"],"password":os.environ["KANBAN_TEST_OWNER_PASSWORD"]}))' |
    curl -fsS -X POST -H 'Content-Type: application/json' --data-binary @- "${base}/auth/login" | jq -er '.token')
  local auth_header=( -H "Authorization: Bearer ${token}" )
  [[ "$(curl -sS -o /dev/null -w '%{http_code}' "${auth_header[@]}" "${base}/projects")" == 200 ]] || fail 'project collection read failed'
  project=$(curl -fsS "${auth_header[@]}" -X POST -H 'Content-Type: application/json' -d '{"name":"Deployment verification"}' "${base}/projects")
  project_id=$(jq -er '.id' <<<"${project}")
  [[ "$(curl -sS -o /dev/null -w '%{http_code}' "${auth_header[@]}" "${base}/projects/${project_id}")" == 200 ]] || fail 'project item read failed'
  [[ "$(curl -sS -o /dev/null -w '%{http_code}' "${auth_header[@]}" -X PATCH -H 'Content-Type: application/json' -d '{"name":"Deployment renamed"}' "${base}/projects/${project_id}")" == 200 ]] || fail 'project rename failed'
  board=$(curl -fsS "${auth_header[@]}" "${base}/projects/${project_id}/board")
  board_id=$(jq -er '.id' <<<"${board}")
  target_id=$(jq -er '.lists[1].id' <<<"${board}")
  list_id=$(curl -fsS "${auth_header[@]}" -X POST -H 'Content-Type: application/json' -d '{"name":"Deployment list"}' "${base}/boards/${board_id}/lists" | jq -er '.id')
  [[ "$(curl -sS -o /dev/null -w '%{http_code}' "${auth_header[@]}" -X PATCH -H 'Content-Type: application/json' -d '{"name":"Deployment renamed list"}' "${base}/lists/${list_id}")" == 200 ]] || fail 'list rename failed'
  list_ids=$(curl -fsS "${auth_header[@]}" "${base}/projects/${project_id}/board" | jq -c '[.lists[].id]')
  ordered=$(jq -nc --argjson ids "${list_ids}" '{listIds:($ids|reverse)}')
  [[ "$(curl -sS -o /dev/null -w '%{http_code}' "${auth_header[@]}" -X PUT -H 'Content-Type: application/json' -d "${ordered}" "${base}/boards/${board_id}/lists/order")" == 200 ]] || fail 'list reorder failed'
  card=$(curl -fsS "${auth_header[@]}" -X POST -H 'Content-Type: application/json' -d '{"title":"Deployment card","description":"Stored"}' "${base}/lists/${list_id}/cards")
  card_id=$(jq -er '.id' <<<"${card}")
  [[ "$(curl -sS -o /dev/null -w '%{http_code}' "${auth_header[@]}" "${base}/cards/${card_id}")" == 200 ]] || fail 'card read failed'
  [[ "$(curl -sS -o /dev/null -w '%{http_code}' "${auth_header[@]}" -X PATCH -H 'Content-Type: application/json' -d '{"description":null}' "${base}/cards/${card_id}")" == 200 ]] || fail 'card patch failed'
  [[ "$(curl -sS -o /dev/null -w '%{http_code}' "${auth_header[@]}" -X PUT -H 'Content-Type: application/json' -d "{\"targetListId\":${target_id},\"targetPosition\":0}" "${base}/cards/${card_id}/move")" == 200 ]] || fail 'card move failed'
  [[ "$(curl -sS -o /dev/null -w '%{http_code}' "${auth_header[@]}" -X DELETE "${base}/cards/${card_id}")" == 204 ]] || fail 'card deletion failed'
  [[ "$(curl -sS -o /dev/null -w '%{http_code}' "${auth_header[@]}" -X DELETE "${base}/lists/${list_id}")" == 204 ]] || fail 'list deletion failed'
  [[ "$(curl -sS -o /dev/null -w '%{http_code}' "${auth_header[@]}" -X DELETE "${base}/projects/${project_id}")" == 204 ]] || fail 'project deletion failed'
  echo 'All 17 API routes passed through the isolated Nginx gateway'
}

verify_durability() {
  [[ "${KANBAN_TEST_PROJECT:-}" =~ ^kanban_test_[a-z0-9]+$ ]] || fail 'a named disposable test project is required'
  [[ -n "${KANBAN_TEST_OWNER_USERNAME:-}" && -n "${KANBAN_TEST_OWNER_PASSWORD:-}" ]] || fail 'disposable owner credentials are required'
  [[ -n "${KANBAN_TEST_ENV_FILE:-}" && -f "${KANBAN_TEST_ENV_FILE}" ]] || fail 'an explicit disposable Compose env file is required'
  preflight
  local volume_project base token project_id board list_id card_id outage_code recovery_code count
  volume_project=$(docker volume inspect "${KANBAN_TEST_PROJECT}_mysql_data" --format '{{index .Labels "com.docker.compose.project"}}')
  [[ "${volume_project}" == "${KANBAN_TEST_PROJECT}" ]] || fail 'durability test volume does not belong to the test project'
  base=http://127.0.0.1:3000/api
  token=$(python3 -c 'import json,os; print(json.dumps({"username":os.environ["KANBAN_TEST_OWNER_USERNAME"],"password":os.environ["KANBAN_TEST_OWNER_PASSWORD"]}))' |
    curl -fsS -X POST -H 'Content-Type: application/json' --data-binary @- "${base}/auth/login" | jq -er '.token')
  local auth_header=( -H "Authorization: Bearer ${token}" )
  project_id=$(curl -fsS "${auth_header[@]}" -X POST -H 'Content-Type: application/json' -d '{"name":"Durability verification"}' "${base}/projects" | jq -er '.id')
  board=$(curl -fsS "${auth_header[@]}" "${base}/projects/${project_id}/board")
  list_id=$(jq -er '.lists[0].id' <<<"${board}")
  card_id=$(curl -fsS "${auth_header[@]}" -X POST -H 'Content-Type: application/json' -d '{"title":"Persists across outage"}' "${base}/lists/${list_id}/cards" | jq -er '.id')

  restore_database() {
    docker compose --env-file "${KANBAN_TEST_ENV_FILE}" --project-name "${KANBAN_TEST_PROJECT}" start database >/dev/null 2>&1 || true
  }
  trap restore_database EXIT
  docker compose --env-file "${KANBAN_TEST_ENV_FILE}" --project-name "${KANBAN_TEST_PROJECT}" stop database >/dev/null
  outage_code=$(curl -sS --max-time 15 -o /dev/null -w '%{http_code}' "${auth_header[@]}" "${base}/cards/${card_id}" 2>/dev/null || true)
  [[ "${outage_code}" == 502 || "${outage_code}" == 503 || "${outage_code}" == 000 ]] || fail 'database outage returned an unexpected response'
  restore_database
  recovery_code=000
  for _ in {1..30}; do
    recovery_code=$(curl -sS --max-time 3 -o /dev/null -w '%{http_code}' "${auth_header[@]}" "${base}/cards/${card_id}" 2>/dev/null || true)
    [[ "${recovery_code}" == 200 ]] && break
    sleep 2
  done
  [[ "${recovery_code}" == 200 ]] || fail 'API did not recover after database restart'
  trap - EXIT

  restore_stack() {
    docker compose --env-file "${KANBAN_TEST_ENV_FILE}" --project-name "${KANBAN_TEST_PROJECT}" up -d --wait >/dev/null 2>&1 || true
  }
  trap restore_stack EXIT
  docker compose --env-file "${KANBAN_TEST_ENV_FILE}" --project-name "${KANBAN_TEST_PROJECT}" down >/dev/null
  docker compose --env-file "${KANBAN_TEST_ENV_FILE}" --project-name "${KANBAN_TEST_PROJECT}" up -d --wait >/dev/null
  trap - EXIT
  [[ "$(curl -sS -o /dev/null -w '%{http_code}' "${auth_header[@]}" "${base}/cards/${card_id}")" == 200 ]] || fail 'card did not persist across Compose restart'
  count=$(docker exec "${KANBAN_TEST_PROJECT}-database-1" bash -lc 'MYSQL_PWD="$MYSQL_PASSWORD" mysql --protocol=tcp -h 127.0.0.1 -u "$MYSQL_USER" "$DB_NAME" -N -e "SELECT COUNT(*) FROM flyway_schema_history WHERE success=1"')
  [[ "${count}" == 1 ]] || fail 'Flyway migration history changed across restart'
  [[ "$(curl -sS -o /dev/null -w '%{http_code}' "${auth_header[@]}" -X DELETE "${base}/projects/${project_id}")" == 204 ]] || fail 'durability test cleanup failed'
  echo 'Database outage recovery, card persistence, and Flyway restart passed'
}

verify_failed_init() {
  [[ "${KANBAN_FAILURE_PROJECT:-}" =~ ^kanban_test_[a-z0-9]+$ && "${KANBAN_FAILURE_PROJECT}" != "${KANBAN_TEST_PROJECT:-}" ]] || fail 'a separate disposable failure project is required'
  [[ -n "${KANBAN_TEST_ENV_FILE:-}" && -f "${KANBAN_TEST_ENV_FILE}" ]] || fail 'an explicit disposable Compose env file is required'
  if docker volume inspect "${KANBAN_FAILURE_PROJECT}_mysql_data" >/dev/null 2>&1; then
    fail 'failure test requires a fresh volume; existing data was preserved'
  fi
  local container health volume_project
  assert_safe_logs() {
    local checked_container=$1 value
    for value in 'bad password' "${DB_RUNTIME_PASSWORD}" "${DB_MIGRATION_PASSWORD}" "${MYSQL_ROOT_PASSWORD}"; do
      if docker logs "${checked_container}" 2>&1 | grep -F "${value}" >/dev/null; then
        fail 'a database credential appeared in failure logs'
      fi
    done
    if docker logs "${checked_container}" 2>&1 | grep -E 'CREATE USER|GRANT SELECT, INSERT, UPDATE, DELETE' >/dev/null; then
      fail 'secret-bearing SQL appeared in database logs'
    fi
  }
  DB_RUNTIME_PASSWORD='bad password' docker compose --env-file "${KANBAN_TEST_ENV_FILE}" --project-name "${KANBAN_FAILURE_PROJECT}" up -d database >/dev/null 2>&1 || true
  container=$(docker ps -aq --filter "label=com.docker.compose.project=${KANBAN_FAILURE_PROJECT}" --filter 'label=com.docker.compose.service=database')
  [[ -n "${container}" ]] || fail 'failure test database container was not created'
  volume_project=$(docker volume inspect "${KANBAN_FAILURE_PROJECT}_mysql_data" --format '{{index .Labels "com.docker.compose.project"}}')
  [[ "${volume_project}" == "${KANBAN_FAILURE_PROJECT}" ]] || fail 'failure test volume label mismatch'
  sleep 12
  health=$(docker inspect "${container}" --format '{{if .State.Health}}{{.State.Health.Status}}{{else}}none{{end}}')
  [[ "${health}" != healthy ]] || fail 'invalid first-volume input unexpectedly became healthy'
  assert_safe_logs "${container}"
  docker compose --env-file "${KANBAN_TEST_ENV_FILE}" --project-name "${KANBAN_FAILURE_PROJECT}" up -d database >/dev/null 2>&1 || true
  sleep 12
  container=$(docker ps -aq --filter "label=com.docker.compose.project=${KANBAN_FAILURE_PROJECT}" --filter 'label=com.docker.compose.service=database')
  [[ -n "${container}" ]] || fail 'failure test database container disappeared'
  health=$(docker inspect "${container}" --format '{{if .State.Health}}{{.State.Health.Status}}{{else}}none{{end}}')
  [[ "${health}" != healthy ]] || fail 'partial volume unexpectedly reprovisioned on restart'
  assert_safe_logs "${container}"
  if docker compose --env-file "${KANBAN_TEST_ENV_FILE}" --project-name "${KANBAN_FAILURE_PROJECT}" up -d --wait --wait-timeout 20 backend >/dev/null 2>&1; then
    fail 'backend unexpectedly became ready after partial initialization'
  fi
  docker compose --env-file "${KANBAN_TEST_ENV_FILE}" --project-name "${KANBAN_FAILURE_PROJECT}" down >/dev/null
  echo 'Invalid first-volume initialization failed closed; partial volume was preserved'
}

verify_sql_failure() {
  [[ "${KANBAN_SQL_FAILURE_PROJECT:-}" =~ ^kanban_test_[a-z0-9]+$ ]] || fail 'a separate disposable SQL failure project is required'
  [[ "${KANBAN_SQL_FAILURE_PROJECT}" != "${KANBAN_TEST_PROJECT:-}" && "${KANBAN_SQL_FAILURE_PROJECT}" != "${KANBAN_FAILURE_PROJECT:-}" ]] || fail 'SQL failure project must be distinct'
  [[ -n "${KANBAN_TEST_ENV_FILE:-}" && -f "${KANBAN_TEST_ENV_FILE}" ]] || fail 'an explicit disposable Compose env file is required'
  preflight
  if docker volume inspect "${KANBAN_SQL_FAILURE_PROJECT}_mysql_data" >/dev/null 2>&1; then
    fail 'SQL failure test requires a fresh volume; existing data was preserved'
  fi
  local temp_dir override container health volume_project attempt state
  temp_dir=$(mktemp -d "${TMPDIR:-/tmp}/kanban-sql-failure.XXXXXX")
  override="${temp_dir}/compose.override.yaml"
  printf "CREATE USER '%s'@'%%';\n" "${DB_RUNTIME_USER}" > "${temp_dir}/00-precreate-runtime.sql"
  cat > "${override}" <<YAML
services:
  database:
    volumes:
      - ${temp_dir}/00-precreate-runtime.sql:/docker-entrypoint-initdb.d/00-precreate-runtime.sql:ro
YAML
  finish_sql_failure() {
    docker compose --env-file "${KANBAN_TEST_ENV_FILE}" --project-name "${KANBAN_SQL_FAILURE_PROJECT}" -f compose.yaml -f "${override}" down >/dev/null 2>&1 || true
    rm -f "${temp_dir}/00-precreate-runtime.sql" "${override}"
    rmdir "${temp_dir}" || true
  }
  trap finish_sql_failure EXIT
  docker compose --env-file "${KANBAN_TEST_ENV_FILE}" --project-name "${KANBAN_SQL_FAILURE_PROJECT}" -f compose.yaml -f "${override}" up -d database >/dev/null 2>&1 || true
  container=$(docker ps -aq --filter "label=com.docker.compose.project=${KANBAN_SQL_FAILURE_PROJECT}" --filter 'label=com.docker.compose.service=database')
  [[ -n "${container}" ]] || fail 'SQL failure database container was not created'
  volume_project=$(docker volume inspect "${KANBAN_SQL_FAILURE_PROJECT}_mysql_data" --format '{{index .Labels "com.docker.compose.project"}}')
  [[ "${volume_project}" == "${KANBAN_SQL_FAILURE_PROJECT}" ]] || fail 'SQL failure volume label mismatch'
  for ((attempt = 0; attempt < 30; attempt++)); do
    if docker logs "${container}" 2>&1 | grep -E 'Operation CREATE USER failed|ERROR 1396' >/dev/null; then
      break
    fi
    state=$(docker inspect "${container}" --format '{{.State.Status}}')
    [[ "${state}" != exited && "${state}" != dead ]] || break
    sleep 2
  done
  health=$(docker inspect "${container}" --format '{{if .State.Health}}{{.State.Health.Status}}{{else}}none{{end}}')
  [[ "${health}" != healthy ]] || fail 'SQL failure unexpectedly became healthy'
  if ! docker logs "${container}" 2>&1 | grep -E 'Operation CREATE USER failed|ERROR 1396' >/dev/null; then
    fail 'expected duplicate CREATE USER SQL failure was not observed'
  fi
  if docker compose --env-file "${KANBAN_TEST_ENV_FILE}" --project-name "${KANBAN_SQL_FAILURE_PROJECT}" -f compose.yaml -f "${override}" up -d --wait --wait-timeout 20 backend >/dev/null 2>&1; then
    fail 'backend unexpectedly became ready after provisioning SQL failure'
  fi
  for value in "${DB_RUNTIME_PASSWORD}" "${DB_MIGRATION_PASSWORD}" "${MYSQL_ROOT_PASSWORD}"; do
    if docker logs "${container}" 2>&1 | grep -F "${value}" >/dev/null; then
      fail 'a database credential appeared in SQL failure logs'
    fi
  done
  finish_sql_failure
  trap - EXIT
  echo 'Duplicate-user SQL failure blocked first-volume readiness; partial volume was preserved'
}

verify_credential_reuse() {
  [[ "${KANBAN_TEST_PROJECT:-}" =~ ^kanban_test_[a-z0-9]+$ ]] || fail 'a named disposable test project is required'
  [[ -n "${KANBAN_TEST_ENV_FILE:-}" && -f "${KANBAN_TEST_ENV_FILE}" ]] || fail 'an explicit disposable Compose env file is required'
  preflight
  local volume_project changed_runtime changed_migration database_container backend_container health
  volume_project=$(docker volume inspect "${KANBAN_TEST_PROJECT}_mysql_data" --format '{{index .Labels "com.docker.compose.project"}}')
  [[ "${volume_project}" == "${KANBAN_TEST_PROJECT}" ]] || fail 'credential test volume does not belong to the test project'
  restore_credentials() {
    docker compose --env-file "${KANBAN_TEST_ENV_FILE}" --project-name "${KANBAN_TEST_PROJECT}" up -d --force-recreate --wait >/dev/null 2>&1 || true
  }
  trap restore_credentials EXIT

  changed_runtime=$(openssl rand -hex 24)
  DB_RUNTIME_PASSWORD="${changed_runtime}" docker compose --env-file "${KANBAN_TEST_ENV_FILE}" --project-name "${KANBAN_TEST_PROJECT}" up -d --force-recreate database >/dev/null
  database_container=$(docker ps -aq --filter "label=com.docker.compose.project=${KANBAN_TEST_PROJECT}" --filter 'label=com.docker.compose.service=database')
  [[ -n "${database_container}" ]] || fail 'database did not restart for credential test'
  sleep 12
  if docker exec "${database_container}" bash -lc 'MYSQL_PWD="$DB_RUNTIME_PASSWORD" mysql --protocol=tcp -h 127.0.0.1 -u "$DB_RUNTIME_USER" "$DB_NAME" -N -e "SELECT 1"' >/dev/null 2>&1; then
    fail 'changed runtime password unexpectedly reprovisioned the existing account'
  fi
  for value in "${changed_runtime}" "${DB_RUNTIME_PASSWORD}" "${DB_MIGRATION_PASSWORD}" "${MYSQL_ROOT_PASSWORD}"; do
    if docker logs "${database_container}" 2>&1 | grep -F "${value}" >/dev/null; then
      fail 'a database credential appeared in runtime-change logs'
    fi
  done
  docker compose --env-file "${KANBAN_TEST_ENV_FILE}" --project-name "${KANBAN_TEST_PROJECT}" up -d --force-recreate database --wait >/dev/null

  changed_migration=$(openssl rand -hex 24)
  DB_MIGRATION_PASSWORD="${changed_migration}" docker compose --env-file "${KANBAN_TEST_ENV_FILE}" --project-name "${KANBAN_TEST_PROJECT}" up -d --force-recreate --no-deps backend >/dev/null
  backend_container=$(docker ps -aq --filter "label=com.docker.compose.project=${KANBAN_TEST_PROJECT}" --filter 'label=com.docker.compose.service=backend')
  [[ -n "${backend_container}" ]] || fail 'backend did not start for Flyway failure test'
  sleep 12
  health=$(docker inspect "${backend_container}" --format '{{if .State.Health}}{{.State.Health.Status}}{{else}}none{{end}}')
  [[ "${health}" != healthy ]] || fail 'bad Flyway credentials unexpectedly yielded ready backend'
  for value in "${changed_migration}" "${DB_RUNTIME_PASSWORD}" "${DB_MIGRATION_PASSWORD}" "${MYSQL_ROOT_PASSWORD}" "${JWT_SECRET}"; do
    if docker logs "${backend_container}" 2>&1 | grep -F "${value}" >/dev/null; then
      fail 'a credential appeared in Flyway failure logs'
    fi
  done
  docker compose --env-file "${KANBAN_TEST_ENV_FILE}" --project-name "${KANBAN_TEST_PROJECT}" up -d --force-recreate --no-deps backend --wait >/dev/null
  [[ "$(curl -sS -o /dev/null -w '%{http_code}' http://127.0.0.1:3000/api/projects)" == 401 ]] || fail 'backend did not recover after restoring Flyway credentials'
  trap - EXIT
  echo 'Existing-volume credentials were not reprovisioned; Flyway failure blocked readiness and recovered'
}

case "${1:-}" in
  preflight) preflight ;;
  verify-inputs) verify_inputs ;;
  verify-database) verify_database ;;
  verify-topology) verify_topology ;;
  verify-api) verify_api ;;
  verify-durability) verify_durability ;;
  verify-failed-init) verify_failed_init ;;
  verify-sql-failure) verify_sql_failure ;;
  verify-credential-reuse) verify_credential_reuse ;;
  *) echo 'Usage: bash tests/deployment.sh preflight|verify-inputs|verify-database|verify-topology|verify-api|verify-durability|verify-failed-init|verify-sql-failure|verify-credential-reuse' >&2; exit 2 ;;
esac
