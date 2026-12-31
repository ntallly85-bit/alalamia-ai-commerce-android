#!/usr/bin/env bash
set -euo pipefail

# Static release guard: no credentials are read and no network is contacted.
tracked=$(git ls-files)
if printf '%s\n' "$tracked" | grep -Eiq '(^|/)(\.env($|\.)|.*\.(pem|p12|jks|keystore|key)$)'; then
  echo 'Release security check failed: tracked environment or key material found' >&2
  printf '%s\n' "$tracked" | grep -Ei '(^|/)(\.env($|\.)|.*\.(pem|p12|jks|keystore|key)$)' >&2 || true
  exit 1
fi

if git grep -nEI 'BEGIN (RSA |EC |OPENSSH )?PRIVATE KEY|Bearer[[:space:]]+[A-Za-z0-9._-]{20,}|AIza[0-9A-Za-z_-]{20,}' -- ':!.git' ':!*.md' >/dev/null; then
  echo 'Release security check failed: private key or token-like literal found' >&2
  git grep -nEI 'BEGIN (RSA |EC |OPENSSH )?PRIVATE KEY|Bearer[[:space:]]+[A-Za-z0-9._-]{20,}|AIza[0-9A-Za-z_-]{20,}' -- ':!.git' ':!*.md' >&2 || true
  exit 1
fi

if grep -q 'android:usesCleartextTraffic="true"' app/src/main/AndroidManifest.xml; then
  echo 'Release security check failed: main manifest enables cleartext traffic' >&2
  exit 1
fi

printf '%s\n' 'Release security check passed: no tracked key material, token-like literal, or main-manifest cleartext flag found.'
