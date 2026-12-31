#!/bin/sh
#
# Minimal Gradle start up script for POSIX sh (DeliverProof).
# Functionally equivalent to the standard gradlew wrapper.
#

# Resolve the app directory (follow symlinks)
APP_HOME=$(cd "$(dirname "$0")" && pwd)
WRAPPER_JAR="$APP_HOME/gradle/wrapper/gradle-wrapper.jar"

if [ ! -f "$WRAPPER_JAR" ]; then
    echo "ERROR: gradle-wrapper.jar not found at $WRAPPER_JAR" >&2
    exit 1
fi

# Locate a Java executable
if [ -n "$JAVA_HOME" ] && [ -x "$JAVA_HOME/bin/java" ]; then
    JAVA="$JAVA_HOME/bin/java"
elif command -v java >/dev/null 2>&1; then
    JAVA=java
else
    echo "ERROR: JAVA_HOME is not set and no 'java' command could be found in your PATH." >&2
    exit 1
fi

# Default JVM settings for this script
DEFAULT_JVM_OPTS='-Xmx64m -Xms64m'

exec "$JAVA" $DEFAULT_JVM_OPTS \
    -classpath "$WRAPPER_JAR" \
    org.gradle.wrapper.GradleWrapperMain "$@"
