#!/bin/bash
# Runs the A17 app's own classes (as packed into the app) inside a simulated Android 16.
cd "$(dirname "$0")"; J=/usr/lib/jvm/java-21-openjdk-amd64/bin; SDK=../../lib/android-all-16-robolectric-13921718.jar
rm -rf out; mkdir -p out/stubs out/t out/a/assets deps; cp -r ../../android/assets/ui out/a/assets/
[ -f deps/android-all-instrumented-16-robolectric-13921718-2-i7.jar ] || curl -fsS --retry 3 -o deps/android-all-instrumented-16-robolectric-13921718-2-i7.jar https://maven-central.storage-download.googleapis.com/maven2/org/robolectric/android-all-instrumented/16-robolectric-13921718-2-i7/android-all-instrumented-16-robolectric-13921718-2-i7.jar
$J/javac -nowarn -d out/stubs -cp $SDK $(find stubs -name '*.java') || exit 1
$J/javac -nowarn -d out/t -cp "out/stubs:../../build/a7:lib/*:$SDK" $(find src -name '*.java') || exit 1
timeout 100 $J/java --add-opens java.base/java.io=ALL-UNNAMED -Drobolectric.offline=true -Drobolectric.dependency.dir=deps -cp "out/t:out/a:out/stubs:../../build/a7:lib/*:$SDK" org.junit.runner.JUnitCore uk.a17link.test.AppTest
