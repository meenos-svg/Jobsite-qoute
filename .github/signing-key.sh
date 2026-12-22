#!/usr/bin/env bash
# Puts the app's signing key at debug.keystore and checks it is the key every installed JobSite Quote was signed with.
# The cache alone is not safe: GitHub empties it after 7 days unused.
# Uses the secret APP_SIGNING_KEY (base64) when set, else a debug.keystore already restored from the cache.
# Never makes a new key, and never prints the key.
set -euo pipefail

# SHA-256 of the key's certificate. It is public: every APK carries it.
WANT="05:FF:66:FA:24:5A:DC:E5:26:11:5D:9A:52:FA:9E:8F:A0:9C:26:3E:62:D0:D6:EA:A4:DE:DF:10:E6:3D:85:0E"

if [ -n "${APP_SIGNING_KEY:-}" ]; then
  printf %s "$APP_SIGNING_KEY" | tr -d '[:space:]' | base64 -d > debug.keystore 2>/dev/null ||
    { echo "::error::The secret APP_SIGNING_KEY isn't readable. Paste it again, whole."; exit 1; }
  echo "Signing key: from the repository secret."
elif [ -f debug.keystore ]; then
  echo "::warning::Signing key: from the cache only. Add the secret APP_SIGNING_KEY; the cache is emptied after 7 days unused."
else
  echo "::error::No signing key. Add the secret APP_SIGNING_KEY from the saved copy. Don't make a new key: the phone would refuse the update."
  exit 1
fi

GOT=$(keytool -list -v -keystore debug.keystore -storepass android -alias androiddebugkey 2>/dev/null | sed -n 's/.*SHA256: *//p' | head -1 || true)
if [ "$GOT" != "$WANT" ]; then
  echo "::error::This is not the key the installed app was signed with, so the phone would refuse the update. Stopping."
  exit 1
fi
echo "Signing key checked: it matches the installed app."
