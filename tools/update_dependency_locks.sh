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
# Gradle also leaves out some small files (.pom, .module) it already has in its cache, and a
# fresh machine, such as GitHub's, then refuses them. So this downloads everything again into
# a temporary Gradle home. aapt2 is a different file on each system: this Mac's build lists the
# Mac's, and the Linux one, for GitHub Actions, is added after.
#
# The checksums are those of whatever Google Maven and Maven Central serve now. Read the
# diff before committing: a changed checksum for a version that did not change means the
# server's file changed, and that is worth stopping for.
set -eu
cd "$(dirname "$0")/.."
: "${JAVA_HOME:=/Applications/Android Studio.app/Contents/jbr/Contents/Home}"
export JAVA_HOME

GRADLE_USER_HOME=$(mktemp -d "${TMPDIR:-/tmp}/courier-gradle.XXXXXX")
export GRADLE_USER_HOME
trap 'rm -rf "$GRADLE_USER_HOME"' EXIT

perl -0pi -e 's|<components>.*</components>|<components>\n   </components>|s' gradle/verification-metadata.xml
./gradlew --no-daemon --write-verification-metadata sha256 --write-locks \
    assembleDebug assembleRelease testDebugUnitTest assembleDebugAndroidTest lintDebug

python3 - <<'PY'
import hashlib, re, urllib.request
path = "gradle/verification-metadata.xml"
text = open(path).read()
if "-linux.jar" not in text:
    entry = re.search(r' *<artifact name="aapt2-([\w.-]+)-osx\.jar">', text)
    version = entry.group(1)
    url = f"https://dl.google.com/dl/android/maven2/com/android/tools/build/aapt2/{version}/aapt2-{version}-linux.jar"
    jar = urllib.request.urlopen(url, timeout=60).read()
    sha1 = urllib.request.urlopen(url + ".sha1", timeout=60).read().decode().strip()
    assert hashlib.sha1(jar).hexdigest() == sha1, "aapt2 for Linux does not match its published SHA-1"
    text = (text[:entry.start()] + f"""         <artifact name="aapt2-{version}-linux.jar">
            <sha256 value="{hashlib.sha256(jar).hexdigest()}" origin="Added by tools/update_dependency_locks.sh"/>
         </artifact>
""" + text[entry.start():])
    open(path, "w").write(text)
PY

echo
echo "Rewritten. Check: git diff --stat gradle/verification-metadata.xml app/gradle.lockfile"
echo "Then: python3 tools/dependency_audit.py"
