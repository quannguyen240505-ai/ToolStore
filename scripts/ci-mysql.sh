#!/usr/bin/env bash
# GitHub-hosted Linux runner only. Native disposable MySQL; no Docker.
set -euo pipefail
work="$(mktemp -d /tmp/toolstore-mysql.XXXXXX)"
pid=""
cleanup() {
  if [[ -n "$pid" ]]; then
    kill "$pid" 2>/dev/null || true
    wait "$pid" 2>/dev/null || true
  fi
  rm -rf -- "$work"
}
trap cleanup EXIT

archive=mysql-8.0.45-linux-glibc2.17-x86_64-minimal.tar.xz
curl --fail --location --retry 3 --max-time 180 \
  "https://downloads.mysql.com/archives/get/p/23/file/$archive" -o "$work/$archive"
# Hash of the pinned archive retrieved over verified HTTPS during foundation validation.
echo "a524f4163e7807b3e07cfe0109a13379bb8da4d3bdfac8521ae7f1ecb1623ab5  $work/$archive" | sha256sum --check
tar -xJf "$work/$archive" -C "$work"
mysql="$work/${archive%.tar.xz}"
mkdir -p "$work/compat" "$work/db"

if ldd "$mysql/bin/mysqld" | grep -q 'libaio.so.1 => not found'; then
  aio="$(ldconfig -p | awk '/libaio\.so\.1t64 / {print $NF; exit}')"
  test -n "$aio"
  ln -s "$aio" "$work/compat/libaio.so.1"
  export LD_LIBRARY_PATH="$work/compat${LD_LIBRARY_PATH:+:$LD_LIBRARY_PATH}"
fi

"$mysql/bin/mysqld" --no-defaults --initialize-insecure \
  --basedir="$mysql" --datadir="$work/db" --log-error="$work/init.log" || {
    cat "$work/init.log"; exit 1;
  }
"$mysql/bin/mysqld" --no-defaults --basedir="$mysql" --datadir="$work/db" \
  --socket="$work/mysql.sock" --pid-file="$work/mysql.pid" \
  --bind-address=127.0.0.1 --port=33306 --mysqlx=OFF --skip-log-bin \
  --log-error="$work/server.log" &
pid=$!
ready=false
for _ in $(seq 1 60); do
  if "$mysql/bin/mysqladmin" --no-defaults --socket="$work/mysql.sock" -uroot ping >/dev/null 2>&1; then
    ready=true
    break
  fi
  if ! kill -0 "$pid" 2>/dev/null; then break; fi
  sleep 1
done
if [[ "$ready" != true ]]; then
  cat "$work/server.log" || true
  exit 1
fi

# Random fixture-only credentials; no production secrets and no credentials in Git.
test_password="$(openssl rand -hex 24)"
root_password="$(openssl rand -hex 24)"
if [[ "${GITHUB_ACTIONS:-}" == true ]]; then
  echo "::add-mask::$test_password"
  echo "::add-mask::$root_password"
fi
"$mysql/bin/mysql" --no-defaults --socket="$work/mysql.sock" -uroot <<SQL
CREATE DATABASE toolstore_test CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE USER 'toolstore_test'@'localhost' IDENTIFIED BY '$test_password';
GRANT ALL PRIVILEGES ON toolstore_test.* TO 'toolstore_test'@'localhost';
ALTER USER 'root'@'localhost' IDENTIFIED BY '$root_password';
SQL
unset root_password
export TOOLSTORE_TEST_DB_URL="jdbc:mysql://localhost:33306/toolstore_test"
export TOOLSTORE_TEST_DB_USERNAME="toolstore_test"
export TOOLSTORE_TEST_DB_PASSWORD="$test_password"
bash ./mvnw -B -ntp -Pmysql-it clean verify
