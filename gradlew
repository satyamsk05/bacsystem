#!/bin/sh
# Gradle wrapper launcher (POSIX). Requires JDK 17+.
set -e

APP_HOME=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd -P)

if [ -n "$JAVA_HOME" ]; then
    JAVACMD="$JAVA_HOME/bin/java"
else
    JAVACMD=$(command -v java 2>/dev/null || true)
fi

if [ -z "$JAVACMD" ] || [ ! -x "$JAVACMD" ]; then
    echo "ERROR: Java not found. Install JDK 17 (or use Android Studio's bundled JDK) and set JAVA_HOME." >&2
    exit 1
fi

exec "$JAVACMD" \
    -Dfile.encoding=UTF-8 \
    -Xmx64m \
    -Xms64m \
    "-Dorg.gradle.appname=gradlew" \
    -classpath "$APP_HOME/gradle/wrapper/gradle-wrapper.jar" \
    org.gradle.wrapper.GradleWrapperMain "$@"
