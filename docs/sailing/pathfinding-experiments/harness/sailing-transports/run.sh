#!/bin/bash
# Runs mpickering/sailing-transports' at-sea search on the sailing-routes suite (MpBench), compiled standalone.
#
#   DEPS=<folder> [MAIN=TripBench] ./run.sh <sailing-transports checkout> <out.json> [warmup] [rounds]
#
# MAIN=TripBench runs the full trips (walk, board, sail); python3 trips.py <out.json> sums them up. TURNS=1 adds the
# turn charge (patch_turns.py), set with JAVA_OPTS="-DturnScale=1024 -DturnPenalty=1"; MAIN=CompareRender draws routes; MAIN=ReplayCheck sails an MpBench output the way the game turns.
#
# DEPS as for ../run.sh. JAVA_OPTS: -Dmode=grid (coarse-grid estimate), -Dmode=line (the solver alone, straight-line
# estimate, no bodies check), -Dspeeds=1.5,2.0 and -Donly=<route name prefix>.
set -e
H=$(cd "$(dirname "$0")" && pwd)
: "${DEPS:?set DEPS, see ../run.sh}"
B=$(mktemp -d)
CP=$(ls $DEPS/*.jar | tr '\n' ':')
python3 $H/build_shim.py $1 $DEPS/runelite-api $B/shim
[ -n "$TURNS" ] && python3 $H/patch_turns.py $B/shim
mkdir -p $B/out
javac -nowarn -cp $CP -processorpath $DEPS/lombok.jar -d $B/out $(find $B/shim -name "*.java") $H/MpBench.java $H/TripBench.java $H/CompareRender.java $H/ReplayCheck.java 2>&1 | grep -v "^Note" || true
cp $1/src/main/resources/collision-map.zip $B/out/
mkdir -p $B/out/sailing && cp $1/src/main/resources/sailing/moorings.tsv $B/out/sailing/
java -Xmx4g $JAVA_OPTS -cp $B/out:$CP shortestpath.pathfinder.sailing.${MAIN:-MpBench} "$2" ${3:-2} ${4:-5} "${@:5}"
