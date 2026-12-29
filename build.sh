#!/bin/bash
# Builds both test apps into out/. The Nokia app is packed inside the A17 app.
set -e
cd "$(dirname "$0")"
unset JAVA_TOOL_OPTIONS _JAVA_OPTIONS
J8=/usr/lib/jvm/java-8-openjdk-amd64/bin
J21=/usr/lib/jvm/java-21-openjdk-amd64/bin
SDK=lib/android-all-16-robolectric-13921718.jar
RES=lib/android-all-10-robolectric-5803371.jar
MIDP=lib/cldcapi11-2.0.4.jar:lib/midpapi20-2.0.4.jar:lib/microemu-jsr-135-2.0.4.jar:lib/jsr82.jar
V=1.7.2
CODE=20
# Raise this when Shell.java, the manifest or res changes. The A17 then needs a real install instead of a restart.
SHELL_CODE=3
# Only raise this when the Nokia app itself changes, because the Nokia has to be updated by hand.
NOKIA=1.7.2
# Where the A17 app looks for updates. Empty means it doesn't look.
# Without this address the A17 app has no update button, so a build for release must have it.
UPDATES=${UPDATES-https://raw.githubusercontent.com/Monkeyman-1/nokia-link/main/download/}
rm -rf build; mkdir -p build/n build/n2 build/a out
cmp nokia/src/link/Wire.java android/src/link/Wire.java
if [ ! -f lib/jsr82.jar ]; then
  mkdir -p build/j && (cd build/j && unzip -q ../../lib/bluecove-2.1.0.jar 'javax/bluetooth/*' && $J8/jar cf ../../lib/jsr82.jar javax)
fi

# Nokia
mkdir -p build/pim
$J8/javac -nowarn -Xlint:-options -source 1.3 -target 1.3 -bootclasspath $MIDP -d build/pim nokia/pim/javax/microedition/pim/*.java
$J8/javac -nowarn -Xlint:-options -source 1.3 -target 1.3 -encoding UTF-8 -bootclasspath $MIDP -classpath build/pim -d build/n nokia/src/link/*.java
cat > build/m.txt <<M
MIDlet-Name: A17 Link
MIDlet-Version: $NOKIA
MIDlet-Vendor: A17 Link
MIDlet-1: A17 Link, /icon.png, link.App
MIDlet-Icon: /icon.png
Nokia-MIDlet-Category: Application
MicroEdition-Configuration: CLDC-1.1
MicroEdition-Profile: MIDP-2.0
M
cp nokia/res/*.png nokia/res/alarm.mid nokia/res/babble.wav build/n/
$J8/jar cfm build/raw.jar build/m.txt -C build/n .
proguard -injars build/raw.jar -outjars build/A17LinkTest.jar -libraryjars $MIDP:build/pim \
  -microedition -target 1.3 -dontobfuscate -dontoptimize -dontnote -keep 'public class link.App' > build/proguard.txt
cp build/A17LinkTest.jar out/
{ grep -v '^$' build/m.txt; echo "MIDlet-Jar-URL: A17LinkTest.jar"; echo "MIDlet-Jar-Size: $(stat -c%s out/A17LinkTest.jar)"; } > out/A17LinkTest.jad

# A17
mkdir -p build/assets && cp -r android/assets/. out/A17LinkTest.jar build/assets/
printf '%s\n%s\n%s\n%s\n%s\n' "$V" "$UPDATES" "$NOKIA" "$SHELL_CODE" "$CODE" > build/assets/build.txt
$J21/javac -nowarn -Xlint:-options -source 8 -target 8 -encoding UTF-8 -bootclasspath $SDK:/usr/lib/jvm/java-8-openjdk-amd64/jre/lib/rt.jar -d build/a $(find android/src -name '*.java')
# Android has no runtime support for Java 8 lambdas, and the usual tool for this (d8) isn't available here.
$J8/java -Dretrolambda.inputDir=build/a -Dretrolambda.outputDir=build/a7 -Dretrolambda.classpath=build/a:lib/android-52.jar \
  -Dretrolambda.bytecodeVersion=51 -jar lib/retrolambda.jar > build/retrolambda.txt 2>&1 || { cat build/retrolambda.txt; exit 1; }
aapt package -f --version-code $CODE --version-name $V -M android/AndroidManifest.xml -S android/res -A build/assets -I $RES -F build/app.apk
dalvik-exchange --dex --min-sdk-version=26 --output=build/classes.dex build/a7
(cd build && aapt add app.apk classes.dex >/dev/null)
zipalign -f 4 build/app.apk build/aligned.apk
KEYS=${KEYS:-/mnt/project-files/nokia-app/signing}
[ -f "$KEYS/key.jks" ] || { echo "The signing key is missing. A new key can't update the app that is already installed."; exit 1; }
apksigner sign --ks "$KEYS/key.jks" --ks-pass "file:$KEYS/password.txt" --out out/A17LinkTest.apk build/aligned.apk
rm -f out/*.idsig
apksigner verify -v out/A17LinkTest.apk | head -5
keytool -exportcert -alias a17 -keystore "$KEYS/key.jks" -storepass:file "$KEYS/password.txt" -file build/cert.der 2>/dev/null
SUM=$(sha256sum out/A17LinkTest.apk | cut -d' ' -f1)
# Signed with the app's own key, so the A17 can tell that the notice is genuine. The key only passes through a pipe.
printf '%s\n%s\nA17LinkTest.apk\n%s\n%s\n' "$CODE" "$V" "$SUM" "$SHELL_CODE" > build/signed.txt
SIG=$(openssl pkcs12 -in "$KEYS/key.jks" -passin "file:$KEYS/password.txt" -nodes -nocerts 2>/dev/null \
  | openssl dgst -sha256 -sign /dev/stdin build/signed.txt | base64 | tr -d '\n')
[ ${#SIG} -gt 300 ] || { echo "Signing the update notice failed"; exit 1; }
cat > out/update.json <<U
{"code": $CODE, "name": "$V", "file": "A17LinkTest.apk", "sha256": "$SUM", "shell": $SHELL_CODE, "sig": "$SIG"}
U
ls -l out
