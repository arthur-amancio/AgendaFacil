#!/usr/bin/env bash
set -euo pipefail

# This tests only disposable CI resources, with the real production profile.
prefix="agenda-render-$RANDOM-$$"
network="$prefix"
db="$prefix-db"
app="$prefix-app"
host="staging-example.onrender.com"
db_password="$(openssl rand -hex 24)"
cleanup() {
  local result=$?
  trap - EXIT
  if [[ "$result" -ne 0 ]]; then docker logs --tail 80 "$app" 2>&1 >&2 || true; fi
  docker rm -f "$app" "$db" >/dev/null 2>&1 || true
  docker network rm "$network" >/dev/null 2>&1 || true
  exit "$result"
}
trap cleanup EXIT

docker build -f ops/render/Dockerfile -t "$app" .
docker network create "$network" >/dev/null
docker run --detach --rm --name "$db" --network "$network" --network-alias postgres \
  --env POSTGRES_USER=smoke_user --env POSTGRES_DB=smoke_agenda \
  --env POSTGRES_PASSWORD="$db_password" postgres:16-alpine >/dev/null
for _ in {1..40}; do
  if docker exec "$db" pg_isready -q -h 127.0.0.1 -U smoke_user -d smoke_agenda; then break; fi
  sleep 1
done
docker exec "$db" pg_isready -q -h 127.0.0.1 -U smoke_user -d smoke_agenda
docker run --detach --name "$app" --network "$network" --publish 127.0.0.1::10000 \
  --env RENDER_EXTERNAL_HOSTNAME="$host" --env PORT=10000 --env APP_TIME_ZONE=America/Sao_Paulo \
  --env DB_URL="jdbc:postgresql://postgres:5432/smoke_agenda" --env DB_USERNAME=smoke_user \
  --env DB_PASSWORD="$db_password" "$app" >/dev/null
port="$(docker port "$app" 10000/tcp | head -n1 | cut -d: -f2)"
[[ "$port" =~ ^[0-9]+$ ]]
url="http://127.0.0.1:$port"
for _ in {1..80}; do
  if curl -fsS --max-time 2 "$url/_render/ready" >/dev/null 2>&1; then break; fi
  test "$(docker inspect --format '{{.State.Running}}' "$app")" = true
  sleep 1
done
status() { curl -sS --max-time 5 -o /dev/null -w "%{http_code}" "$@"; }
test "$(status "$url/_render/ready")" = 204
test "$(status -H "Host: $host" "$url/login")" = 200
test "$(status -H "Host: $host" "$url/actuator/health")" = 404
test "$(status -H "Host: $host" "$url/agenda/agenda-demo")" = 404
test "$(status -H "Host: untrusted.invalid" "$url/login")" = 400
headers="$(curl -sS --max-time 5 -D - -o /dev/null -H "Host: $host" \
  -H "X-Forwarded-Host: untrusted.invalid" -H "X-Forwarded-Proto: http" "$url/")"
if grep -qi "^location:.*untrusted\.invalid" <<<"$headers"; then
  echo "Unexpected redirect to an untrusted host" >&2; exit 1
fi
echo "Render container smoke passed: readiness, login, demo disabled and restricted routing."
