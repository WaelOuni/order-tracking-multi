#!/usr/bin/env bash
# Exemple hors cluster pour la CI
# ./scripts/deploy.sh local sha256:<64 caractères hexadécimaux> https://ui.example.org --render
set -euo pipefail

mode=${4:---dry-run}
if [[ $# -lt 3 || $# -gt 4 || -z $1 || ! $2 =~ ^sha256:[0-9a-f]{64}$ ||
      ! $3 =~ ^https://[a-zA-Z0-9.-]+(:[0-9]+)?$ ||
      ! $mode =~ ^--(dry-run|render|apply)$ ]]; then
    echo "Usage: $0 CONTEXTE sha256:DIGEST ORIGINE_HTTPS [--render|--dry-run|--apply]" >&2
    exit 2
fi
root=$(cd "$(dirname "$0")/.." && pwd)
context=$1
digest=$2
origin=$3
tmp=$(mktemp -d)
trap 'rm -rf -- "$tmp"' EXIT

# Le dépôt reste inchangé. Le hash du ConfigMap dépend de la vraie origine CORS.
cp "$root"/deploy/k8s/*.yaml "$tmp/"
sed -e "s|newTag: local|digest: $digest|" \
    -e "s|https://orders.example.invalid|$origin|" \
    "$root/deploy/k8s/kustomization.yaml" > "$tmp/kustomization.yaml"
kubectl kustomize "$tmp" > "$tmp/rendered.yaml"
grep -Fq "image: ghcr.io/waelouni/order-tracking-multi@$digest" "$tmp/rendered.yaml"
grep -Fq "APP_CORS_ALLOWED_ORIGINS: $origin" "$tmp/rendered.yaml"
if [[ $mode == --render ]]; then
    cat "$tmp/rendered.yaml"
    exit 0
fi

# Le contexte est toujours explicite pour éviter de dépendre du dernier cluster sélectionné.
kube=(kubectl --context="$context" --namespace=order-tracking)
"${kube[@]}" get secret order-tracking-secrets -o name
"${kube[@]}" apply --dry-run=server -f "$tmp/rendered.yaml"
if [[ $mode == --apply ]]; then
    "${kube[@]}" apply -f "$tmp/rendered.yaml"
    "${kube[@]}" rollout status deployment/order-tracking --timeout=6m
fi
