#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/server"
if [[ -x "${FUSHENG_JAVA_HOME:-$HOME/.local/opt/jdk-21}/bin/java" ]]; then
    export JAVA_HOME="${FUSHENG_JAVA_HOME:-$HOME/.local/opt/jdk-21}"
    export PATH="$JAVA_HOME/bin:$PATH"
fi
if ! command -v java >/dev/null || ! java -version 2>&1 | grep -Eq 'version "(2[1-9]|[3-9][0-9])([."]|$)'; then
    echo '请安装 JDK 21，并将 FUSHENG_JAVA_HOME 指向 JDK 目录。' >&2
    exit 1
fi
if [[ ! -f target/town.jar || pom.xml -nt target/town.jar ]] ||
    [[ -n "$(find src/main -type f -newer target/town.jar -print -quit)" ]]; then
    ./mvnw -q -DskipTests package </dev/null
fi
exec java -jar target/town.jar "$@"
