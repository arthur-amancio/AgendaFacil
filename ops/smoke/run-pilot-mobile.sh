#!/usr/bin/env bash
set -euo pipefail

# Ensaio isolado. Não usa URL, banco ou credenciais de produção.
jar_path="${1:?Informe o caminho do JAR do projeto}"
test -r "$jar_path"
work_dir="$(mktemp -d)"
container_id=""
app_pid=""
cleanup() {
  local result=$?
  trap - EXIT
  if [[ "$result" -ne 0 && -s "$work_dir/app.log" ]]; then
    tail -n 500 "$work_dir/app.log" >&2
  fi
  if [[ -n "$app_pid" ]]; then kill "$app_pid" 2>/dev/null || true; wait "$app_pid" 2>/dev/null || true; fi
  if [[ -n "$container_id" ]]; then docker stop --time 2 "$container_id" >/dev/null 2>&1 || true; fi
  rm -rf "$work_dir"
  exit "$result"
}
trap cleanup EXIT

db_password="$(openssl rand -hex 24)"
container_id="$(docker run --detach --rm --publish 127.0.0.1::5432 \
  --env POSTGRES_USER=smoke_user --env POSTGRES_DB=smoke_agenda \
  --env POSTGRES_PASSWORD="$db_password" postgres:16-alpine)"
db_port="$(docker port "$container_id" 5432/tcp | head -n1 | cut -d: -f2)"
[[ "$db_port" =~ ^[0-9]+$ ]]
for _ in {1..45}; do
  if docker exec "$container_id" pg_isready -q -h 127.0.0.1 -U smoke_user -d smoke_agenda; then break; fi
  sleep 1
done
docker exec "$container_id" pg_isready -q -h 127.0.0.1 -U smoke_user -d smoke_agenda

app_port=18085
base_url="http://127.0.0.1:$app_port"
SPRING_PROFILES_ACTIVE=dev,demo APP_TIME_ZONE=America/Sao_Paulo \
  DB_URL="jdbc:postgresql://127.0.0.1:$db_port/smoke_agenda" \
  DB_USERNAME=smoke_user DB_PASSWORD="$db_password" \
  SERVER_ADDRESS=127.0.0.1 SERVER_PORT="$app_port" \
  java -jar "$jar_path" >"$work_dir/app.log" 2>&1 &
app_pid=$!
for _ in {1..60}; do
  if curl -fsS --max-time 2 "$base_url/agenda/agenda-demo" >/dev/null 2>&1; then break; fi
  kill -0 "$app_pid"
  sleep 1
done
curl -fsS --max-time 2 "$base_url/agenda/agenda-demo" >/dev/null

# Serviço sem relação profissional: fixture da tela pública apenas no banco Docker descartável,
# inserida após Flyway/seed. Não usa endpoint administrativo nem dados reais.
docker exec -i "$container_id" psql -v ON_ERROR_STOP=1 -U smoke_user -d smoke_agenda <<'SQL'
INSERT INTO service_items (establishment_id, name, description, duration_minutes, price, active, sort_order)
SELECT id, 'Serviço sem profissional (smoke)', 'Fixture isolada', 30, 60.00, true, 9999
FROM establishments WHERE slug = 'agenda-demo';
SQL

# A conta de demo só é ativada nestes perfis, no contêiner descartável.
export SMOKE_BASE_URL="$base_url"
export SMOKE_USER_EMAIL=admin@demo.local
export SMOKE_USER_PASSWORD=admin123
node --check ops/smoke/pilot-calendar-grid.cjs
node ops/smoke/pilot-mobile.cjs
node ops/smoke/pilot-calendar-grid.cjs
