#!/usr/bin/env sh
set -eu
GRADLE_VERSION=8.14.6
CACHE="${HOME}/.aks-gradle"
GRADLE_HOME="${CACHE}/gradle-${GRADLE_VERSION}"
ZIP="${CACHE}/gradle-${GRADLE_VERSION}-bin.zip"
if [ ! -x "${GRADLE_HOME}/bin/gradle" ]; then
  mkdir -p "$CACHE"
  echo "Downloading Gradle ${GRADLE_VERSION} once..."
  curl --fail --location --silent --show-error \
    "https://services.gradle.org/distributions/gradle-${GRADLE_VERSION}-bin.zip" -o "$ZIP"
  EXPECTED="7988ed071b2a07900e2ec715fca15c6ab72bce6db433af301fa7fa7e9407bd24"
  ACTUAL="$(sha256sum "$ZIP" | awk '{print $1}')"
  if [ -z "$EXPECTED" ] || [ "$ACTUAL" != "$EXPECTED" ]; then
    rm -f "$ZIP"
    echo "Gradle distribution checksum verification failed." >&2
    exit 1
  fi
  unzip -oq "$ZIP" -d "$CACHE"
fi
exec "${GRADLE_HOME}/bin/gradle" "$@"
