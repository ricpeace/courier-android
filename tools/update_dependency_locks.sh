#!/bin/sh
# Rewrite the two dependency files from a full build, after any dependency, plugin or
# Gradle version changes:
#
#   gradle/verification-metadata.xml  the sha256 of every file Gradle downloads; a file
#                                     that does not match fails the build
#   app/gradle.lockfile               exactly what ships in the release APK
#                                     (releaseRuntimeClasspath)
#
#   tools/update_dependency_locks.sh
#
# Gradle adds new checksums to verification-metadata.xml but never removes old ones, so a
# version no longer used would stay listed (and trusted). So the entries are cleared first
# and written again from a build that resolves everything: both APKs, the unit tests, the
# on-device test APK and lint. The <configuration> block is kept: it trusts -sources and
# -javadoc jars without a checksum, because Android Studio fetches those for reading
# library code and nothing is built from them. (Gradle drops comments in that file.)
#
# The checksums are those of whatever Google Maven and Maven Central serve now. Read the
# diff before committing: a changed checksum for a version that did not change means the
# server's file changed, and that is worth stopping for.
set -eu
cd "$(dirname "$0")/.."
: "${JAVA_HOME:=/Applications/Android Studio.app/Contents/jbr/Contents/Home}"
export JAVA_HOME

perl -0pi -e 's|<components>.*</components>|<components>\n   </components>|s' gradle/verification-metadata.xml
./gradlew --write-verification-metadata sha256 --write-locks \
    assembleDebug assembleRelease testDebugUnitTest assembleDebugAndroidTest lintDebug

echo
echo "Rewritten. Check: git diff --stat gradle/verification-metadata.xml app/gradle.lockfile"
echo "Then: python3 tools/dependency_audit.py"
