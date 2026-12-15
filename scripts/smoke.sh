#!/usr/bin/env bash
# À exécuter contre une instance de test prête. Deux commandes sont conservées.
set -euo pipefail

: "${APP_SECURITY_USER:?Identifiant de test requis}"
: "${APP_SECURITY_PASSWORD:?Mot de passe de test requis}"
base=${BASE_URL:-http://localhost:8080}
base=${base%/}
run="smoke-$(od -An -N16 -tx1 /dev/urandom | tr -d '[:space:]')"
body=$(mktemp)
trap 'unlink "$body"' EXIT
auth=''

request() {
    local method=$1 path=$2 expected=$3 result
    shift 3
    printf '%s %s\n' "$method" "$path"
    # L'en-tête passe par stdin pour garder les identifiants hors des arguments de curl.
    result=$(printf '%s\n' "$auth" | curl -q --silent --show-error \
        --connect-timeout 5 --max-time 20 --header @- \
        --request "$method" --output "$body" --write-out '%{http_code} %{content_type}' \
        "$@" "$base$path")
    if [[ ${result%% *} != "$expected" ]]; then
        printf 'HTTP %s reçu, %s attendu\n' "${result%% *}" "$expected" >&2
        exit 1
    fi
    content_type=${result#* }
}

assert_body() {
    if ! jq -e "$@" "$body" >/dev/null; then
        printf 'Réponse non conforme au contrat de la dernière requête.\n' >&2
        exit 1
    fi
}

for probe in liveness readiness; do
    request GET "/actuator/health/$probe" 200
    assert_body '.status == "UP"'
done
request GET /v3/api-docs 200
assert_body '.openapi and .paths["/api/orders"].post and .paths["/api/orders"].get'
request GET /api/orders 401
request GET /api/orders/stats/by-status 401
request POST /api/orders/batch/pack 401 --header 'Content-Type: application/json' --data '{}'

auth="Authorization: Basic $(printf '%s:%s' "$APP_SECURITY_USER" "$APP_SECURITY_PASSWORD" | base64 | tr -d '\n')"
for id in "$run-1" "$run-2"; do
    request POST /api/orders 201 --header 'Content-Type: application/json' \
        --data "{\"orderId\":\"$id\",\"customerId\":\"$run\"}"
    assert_body --arg id "$id" --arg customer "$run" \
        '.id == $id and .customerId == $customer and .status == "CREATED" and .createdAt and .updatedAt'
done

request PUT "/api/orders/$run-1/status" 200 --header 'Content-Type: application/json' \
    --data '{"status":"PACKED","note":"Smoke test"}'
assert_body '.status == "PACKED"'
# Relire depuis l'API pour vérifier la persistance de la transition.
request GET "/api/orders/$run-1" 200
assert_body --arg id "$run-1" '.id == $id and .status == "PACKED"
    and [.history[].status] == ["CREATED", "PACKED"] and .history[1].note == "Smoke test"'

# Une commande déjà préparée n'empêche pas de traiter la seconde.
request POST /api/orders/batch/pack 200 --header 'Content-Type: application/json' \
    --data "$(jq -nc --arg run "$run" '{orderIds: [($run + "-1"), ($run + "-2")], note: "Warehouse 1"}')"
assert_body --arg run "$run" '. == [
    {orderId: ($run + "-1"), outcome: "CONFLICT"},
    {orderId: ($run + "-2"), outcome: "PACKED"}
]'
request GET /api/orders/stats/by-status 200
assert_body '(.PACKED >= 2) and has("RETURN_REQUESTED") and has("RETURNED") and has("RETURN_DECLINED")'

# Le tri par création décroissante place la deuxième commande en tête.
request GET "/api/orders?customerId=$run&sortBy=createdAt&sortDir=desc" 200 \
    --header 'Accept: application/x-ndjson'
if [[ ${content_type%%;*} != 'application/x-ndjson' ]]; then
    printf 'Type NDJSON attendu, reçu %s\n' "$content_type" >&2
    exit 1
fi
assert_body -R -s --arg run "$run" '
    split("\n") | map(select(length > 0) | fromjson | .id) == [$run + "-2", $run + "-1"]'
printf 'Vérifications HTTP réussies pour %s.\n' "$run"
