#!/bin/bash
set -euo pipefail
set +x
export LC_ALL=C

: "${DB_NAME:?}"
: "${DB_RUNTIME_USER:?}"
: "${DB_RUNTIME_PASSWORD:?}"
: "${DB_MIGRATION_USER:?}"
: "${MYSQL_ROOT_PASSWORD:?}"

if [[ ! "${DB_NAME}" =~ ^[A-Za-z][A-Za-z0-9_]{0,63}$ ]]; then
  echo 'Invalid database name' >&2
  exit 1
fi
for account in "${DB_RUNTIME_USER}" "${DB_MIGRATION_USER}"; do
  if [[ ! "${account}" =~ ^[A-Za-z][A-Za-z0-9_]{0,31}$ || "${account}" == root ]]; then
    echo 'Invalid database account name' >&2
    exit 1
  fi
done
if [[ "${DB_RUNTIME_USER}" == "${DB_MIGRATION_USER}" ]]; then
  echo 'Database accounts must be distinct' >&2
  exit 1
fi
if (( ${#DB_RUNTIME_PASSWORD} < 16 || ${#DB_RUNTIME_PASSWORD} > 128 )) ||
   [[ ! "${DB_RUNTIME_PASSWORD}" =~ ^[A-Za-z0-9_@%+=:,./!?-]+$ ]]; then
  echo 'Invalid runtime password' >&2
  exit 1
fi

MYSQL_PWD="${MYSQL_ROOT_PASSWORD}" mysql --protocol=socket -uroot <<SQL
CREATE USER '${DB_RUNTIME_USER}'@'%' IDENTIFIED BY '${DB_RUNTIME_PASSWORD}';
GRANT SELECT, INSERT, UPDATE, DELETE ON \`${DB_NAME}\`.* TO '${DB_RUNTIME_USER}'@'%';
SQL
