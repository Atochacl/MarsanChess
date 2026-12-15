#!/usr/bin/env bash
# Ejecuta Gradle desde la terminal (Git Bash) sin Android Studio.
#
# gradle/gradle-daemon-jvm.properties pide un JDK 21 de JetBrains, que
# Android Studio resuelve por su cuenta pero que no está instalado como
# JDK suelto. Este script usa cualquier JDK 21 local: relaja ese archivo
# solo mientras corre Gradle y lo restaura siempre al terminar.
#
# Uso:  scripts/gradle-cli.sh assembleDebug testDebugUnitTest
#       JDK21=/ruta/al/jdk-21 scripts/gradle-cli.sh lintDebug
set -euo pipefail
cd "$(dirname "$0")/.."

JDK21="${JDK21:-$(ls -d "/c/Program Files/Java/jdk-21"* "/c/Program Files/Eclipse Adoptium/jdk-21"* 2>/dev/null | head -1 || true)}"
[ -d "$JDK21" ] || { echo "No encontré un JDK 21. Define JDK21=/ruta/al/jdk" >&2; exit 1; }

P=gradle/gradle-daemon-jvm.properties
cp "$P" "$P.bak"
trap 'mv -f "$P.bak" "$P"' EXIT
printf 'toolchainVersion=21\n' > "$P"

export JAVA_HOME="$JDK21"
./gradlew "$@" --console=plain -Dorg.gradle.java.installations.paths="$JDK21"
