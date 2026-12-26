#!/bin/bash
# Fetches what build.sh and the tests need. Run once on Ubuntu, as root.
set -e
cd "$(dirname "$0")"; mkdir -p lib; cd lib
apt-get install -y -qq openjdk-8-jdk-headless openjdk-21-jdk-headless aapt apksigner zipalign dalvik-exchange proguard-cli xvfb
M=https://maven-central.storage-download.googleapis.com/maven2
get(){ [ -f "$2" ] || curl -fsS --retry 3 -o "$2" "$M/$1"; }
R=org/robolectric/android-all
get $R/16-robolectric-13921718/android-all-16-robolectric-13921718.jar android-all-16-robolectric-13921718.jar
get $R/10-robolectric-5803371/android-all-10-robolectric-5803371.jar android-all-10-robolectric-5803371.jar
get net/orfjackal/retrolambda/retrolambda/2.5.7/retrolambda-2.5.7.jar retrolambda.jar
get net/sf/bluecove/bluecove/2.1.0/bluecove-2.1.0.jar bluecove-2.1.0.jar
get net/sf/bluecove/bluecove-emu/2.1.0/bluecove-emu-2.1.0.jar bluecove-emu-2.1.0.jar
for p in midpapi20 cldcapi11 microemu-jsr-135; do get org/microemu/$p/2.0.4/$p-2.0.4.jar $p-2.0.4.jar; done
get org/microemu/microemulator/2.0.4/microemulator-2.0.4.jar microemulator.jar
# retrolambda runs on Java 8, so it needs the Android classes labelled as Java 8.
[ -f android-52.jar ] || python3 - <<'P'
import zipfile
i = zipfile.ZipFile('android-all-16-robolectric-13921718.jar')
with zipfile.ZipFile('android-52.jar', 'w', zipfile.ZIP_STORED) as o:
    for n in i.namelist():
        if n.endswith('.class') and not n.startswith('java/'):
            b = bytearray(i.read(n)); b[6:8] = b'\0\x34'; o.writestr(n, bytes(b))
P
