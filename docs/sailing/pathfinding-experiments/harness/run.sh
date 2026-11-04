#!/bin/bash
# Compiles a shortest-path checkout's sailing search standalone (no RuneLite client or Gradle) and runs a harness class.
#
#   DEPS=<folder> ./run.sh <plugin checkout> <main class> [args...]
#
# DEPS holds lombok.jar, jsr305.jar, annotations.jar (org.jetbrains), gson.jar, slf4j.jar and runelite-api/ (the
# runelite-api/src/main/java folder of a runelite/runelite checkout). Optional:
#   OVERLAY=<folder>  sailing package files copied over the checkout's (../plugin-variant-tree for the variants)
#   EXTRA=<folder>    more harness sources (variants/ or ablation/)
#   KNOBS=1           make SailingCourse's limits and the search's turn cost settable (for ablation/)
set -e
H=$(cd "$(dirname "$0")" && pwd)
: "${DEPS:?set DEPS, see the header of this script}"
PLUGIN=$1; MAIN=$2; shift 2
B=$(mktemp -d)
CP=$(ls $DEPS/*.jar | tr '\n' ':')
python3 $H/build_shim.py $PLUGIN $DEPS/runelite-api $B/shim
[ -n "$OVERLAY" ] && cp $OVERLAY/*.java $B/shim/shortestpath/pathfinder/sailing/
[ -n "$KNOBS" ] && python3 $H/knobs.py $B/shim/shortestpath/pathfinder/sailing
mkdir -p $B/out
javac -nowarn -cp $CP -processorpath $DEPS/lombok.jar -d $B/out $(find $B/shim $H/src ${EXTRA:+$EXTRA} -name "*.java") 2>&1 | grep -v "^Note" || true
cp $PLUGIN/src/main/resources/collision-map.zip $B/out/
java -Xmx8g -Djava.awt.headless=true -cp $B/out:$CP shortestpath.pathfinder.sailing.$MAIN "$@"
