#!/bin/sh
# Runs the desktop proofs for Pack by CJVFX:
#   1. TestMain        — the pack engine: pack -> verify -> restore,
#                        every file SHA-256 identical, random file STORED.
#   2. PrivTestMain    — the privileged access layer: a real helper
#                        subprocess driven through RootBackend /
#                        PrivClient / PrivProtocol / PrivServer, with
#                        a pack + restore of a game folder on top.
#   3. ExtractTestMain — extract mode: a foreign ZIP (plain
#                        ZipOutputStream, not made by this app) is
#                        catalogued two ways, extracted to a plain
#                        folder and through the privileged backend,
#                        every file SHA-256 identical; a damaged ZIP
#                        stops at the bad file; and a game living in
#                        obb AND data packs into one archive and
#                        restores into both halves.
#   5. GuideTestMain   — the 0.10 user-friendly pass: guide
#                        decision, fast path, empty states.
#   4. FeatureTestMain — the seven added features at engine
#                        level: manifest name/version round trip,
#                        verify-only catching a tampered file,
#                        backup-before-restore leaving a restorable
#                        backup, split -> join restore identical
#                        (plus missing/damaged part refusals), a
#                        batch queue surviving a failed game, and
#                        the Fast style storing everything.
# Usage: sh desktop-test/run-tests.sh [jdk-bin-dir]
# Output is written to desktop-test.log in the project root.
set -e
cd "$(dirname "$0")/.."
JDK="${1:-$HOME/workspace/toolchain/jdk17/bin}"
export PATH="$JDK:$PATH"
SRC=app/src/main/java/com/cjd/ziijhaypack
OUT="$(mktemp -d)"
javac -encoding UTF-8 -d "$OUT" \
    $SRC/MiniJson.java $SRC/PackManifest.java $SRC/Packer.java \
    $SRC/FilePackSource.java $SRC/FilePackSink.java $SRC/Friendly.java $SRC/GuideLogic.java \
    $SRC/PrivProtocol.java $SRC/PrivServer.java $SRC/PrivClient.java \
    $SRC/PrivBackend.java $SRC/FileBackend.java $SRC/RootBackend.java \
    $SRC/RootHelperMain.java $SRC/PrivPackSource.java $SRC/PrivPackSink.java \
    $SRC/ForeignZip.java $SRC/ZipGroups.java \
    $SRC/CombinedSource.java $SRC/SplitSink.java $SRC/SplitPack.java $SRC/CrashText.java $SRC/BackNav.java \
    desktop-test/TestMain.java desktop-test/PrivTestMain.java \
    desktop-test/ExtractTestMain.java desktop-test/FeatureTestMain.java \
    desktop-test/AuditTestMain.java desktop-test/WaveTestMain.java \
    desktop-test/GuideTestMain.java desktop-test/BackNavTestMain.java
{
    echo "## Engine proof (TestMain)"
    java -cp "$OUT" TestMain desktop-test
    echo
    echo "## Privileged access proof (PrivTestMain)"
    java -cp "$OUT" com.cjd.ziijhaypack.PrivTestMain "$(mktemp -d)" "$OUT"
    echo
    echo "## Extract + combined pack proof (ExtractTestMain)"
    java -cp "$OUT" com.cjd.ziijhaypack.ExtractTestMain "$(mktemp -d)" "$OUT"
    echo
    echo "## Seven features proof (FeatureTestMain)"
    java -cp "$OUT" FeatureTestMain "$(mktemp -d)"
    echo
    echo "## Audit regression proof (AuditTestMain)"
    java -cp "$OUT" AuditTestMain
    echo
    echo "## 0.9 wave proof (WaveTestMain)"
    java -cp "$OUT" WaveTestMain
    echo
    echo "## 0.10 guide proof (GuideTestMain)"
    java -cp "$OUT" GuideTestMain
    echo "## Back button matrix (BackNavTestMain)"
    java -cp "$OUT" com.cjd.ziijhaypack.BackNavTestMain
} | tee desktop-test.log
