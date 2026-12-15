#!/usr/bin/env bash
# Les runners Ubuntu de GitHub fournissent déjà Chrome. Utiliser le navigateur
# présent évite deux installations réseau par pipeline. Sur une image minimale,
# Playwright fournit le binaire et les bibliothèques nécessaires.
set -euo pipefail
cd "$(dirname "$0")/../frontend"
if browser=$(command -v google-chrome || command -v chromium); then
    "$browser" --version
    echo "CHROMIUM_PATH=$browser" >> "${GITHUB_ENV:?Ce script est destiné à GitHub Actions}"
else
    npx playwright install --with-deps chromium
fi
