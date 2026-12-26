#!/bin/bash
# Checks the Nokia code that needs no screen. Takes a second.
set -e
cd "$(dirname "$0")/.."; unset JAVA_TOOL_OPTIONS _JAVA_OPTIONS
J=/usr/lib/jvm/java-8-openjdk-amd64/bin; rm -rf build/c; mkdir -p build/c
$J/javac -nowarn -Xlint:-options -encoding UTF-8 -d build/c -sourcepath test/src nokia/src/link/{Gym,Wire,Diary,Ticks}.java test/src/{Gym,Diary,Ticks}Check.java 2>&1 | grep -v '^Note' || true
$J/javac -nowarn -encoding UTF-8 -d build/c android/src/link/{Obex,Swap}.java test/src/SwapCheck.java
$J/java -cp build/c link.SwapCheck; $J/java -cp build/c link.GymCheck; $J/java -cp build/c link.DiaryCheck; $J/java -cp build/c link.TicksCheck
