#!/bin/bash
# Runs the finished Nokia app against the A17's link code, over emulated Bluetooth. Takes under a minute.
cd "$(dirname "$0")/.."; unset JAVA_TOOL_OPTIONS _JAVA_OPTIONS
J=/usr/lib/jvm/java-8-openjdk-amd64/bin; rm -rf build/t test/out; mkdir -p build/t/a build/t/n test/out
BT=lib/bluecove-2.1.0.jar:lib/bluecove-emu-2.1.0.jar
ME=lib/microemulator.jar
$J/javac -encoding UTF-8 -nowarn -d build/t/a -cp $BT android/src/link/*.java test/src/A17Side.java || exit 1
$J/javac -encoding UTF-8 -nowarn -d build/t/n -cp $BT:$ME:lib/microemu-jsr-135-2.0.4.jar -sourcepath test/src test/src/NokiaSide.java test/src/javax/microedition/pim/PIM.java test/src/javax/microedition/media/Manager.java || exit 1
# The emulator's own letters are much smaller than the Nokia's, which hides text that doesn't fit.
mkdir -p build/t/n/org/microemu/device/resizable
unzip -p $ME org/microemu/device/resizable/device.xml | sed -E '/<system name/{s/size="10"/size="14"/;s/size="12"/size="17"/;s/size="14"\/>/&/}' | sed -E '/size="large"/,/<\/font>/s/(<system .*)size="14"/\1size="21"/' > build/t/n/org/microemu/device/resizable/device.xml
$J/java -cp $BT com.intel.bluetooth.emu.EmuServer > test/out/radio.txt 2>&1 & R=$!
trap 'kill $R $A $N 2>/dev/null' EXIT
sleep 2; mkfifo test/out/a test/out/n
$J/java -Dbluecove.stack=emulator -cp build/t/a:$BT A17Side $([ "$1" = reverse ] && echo reverse) < test/out/a > test/out/a17.txt 2>&1 & A=$!
exec 3> test/out/a; sleep 2
xvfb-run -a $J/java -Djavax.accessibility.assistive_technologies= -Dcom.nokia.mid.batterylevel=64 -Duser.home=$PWD/build/t -Dbluecove.stack=emulator -cp build/t/n:out/A17LinkTest.jar:$BT:$ME:lib/microemu-jsr-135-2.0.4.jar NokiaSide < test/out/n > test/out/nokia.txt 2>&1 & N=$!
exec 4> test/out/n
trap "" PIPE; n(){ echo "$*" >&4; }; a(){ echo "$*" >&3; }
if [ "$1" = silent ]; then
  # The A17 goes silent; the Nokia should notice, then come back by itself.
  sleep 6; a mute; sleep 34; n shot s2-back; sleep 1
elif [ "$1" = reverse ]; then
  n shot r0-searching; sleep 14; n shot r1-linked; a msg; sleep 1; n shot r2-message; sleep 1
elif [ "$1" = drops ]; then
  # A short drop while reading leaves the screen alone. A long one puts a few words at the top.
  sleep 6; a setup; a news; a "note 1|Sam|WhatsApp|09:50|Coming?|1|1"; sleep 1; n key -7; n key 54; n key -5; sleep 1; n shot d0-story; a drop; sleep 1; n shot d1-short-drop; sleep 6; n shot d2-back
  a quit; sleep 1; n key 48; n key 35; n key 48; sleep 1; n shot d3-find; sleep 14; n key 54; n key -5; sleep 1; n shot d4-away; n key 35; sleep 1; n shot d5-home; n key 42; n key -5; n key 49; sleep 1; n shot d6-answer; sleep 4; n shot d7-later
  n key 35; n key 56; n key 49; sleep 1; n "type call the dentist tomorrow"; sleep 1; n shot d8-reminder
elif [ "$1" = timer ]; then
  # It rings without the link, waits for a call to end, and plays the A17's own sound once it has one.
  sleep 6; a setup; a "timer 3"; sleep 1; n shot z0-counting; a call; sleep 4; n shot z1-call-first; a callend; sleep 2; n shot z2-rings-after; n key -6; sleep 2; n shot z2-talking; n key -5; a "timer 60"; sleep 1; a "timer 0"; sleep 1; n shot z3-off
  a "timer 6"; sleep 1; a mute; sleep 7; n shot z4-rings; n key -7; sleep 1; n shot z5-stopped
elif [ "$1" = redial ]; then
  # Hung up, it calls once more and then never again. Answered, it doesn't.
  sleep 6; a setup; a "timer 2 again"; sleep 4; n shot y0-first; n key -7; sleep 2; n shot y1-between; sleep 5; n shot y2-second; n key -7; sleep 7; n shot y3-over
  a "timer 2 again"; sleep 4; n key -6; sleep 1; n key -5; sleep 7; n shot y4-answered-over
elif [ "$1" = moved ]; then
  # The A17's app comes back on another channel, and something else answers on the old one.
  sleep 6; a moved; sleep 28; n shot x0-linked-again
elif [ "$1" = tones ]; then
  # The pretend call in single tones, which have to stop with it.
  sleep 6; a setup; a tones; sleep 5; n shot w0-rings; n key -6; sleep 3; n shot w1-talks; n key -5; sleep 3; n shot w2-over
elif [ "$1" = calls ]; then
  sleep 6; a call; sleep 1; n shot c0-ringing; n key -6; n key -5; sleep 1; a incall; sleep 1; n shot c1-talking; n key -5; sleep 1; n shot c2-hung-up
  a call; sleep 1; n key -6; a incall; sleep 1; n red; sleep 3
elif [ "$1" = exit ]; then
  sleep 6; a call; sleep 1; n key -6; sleep 1; a incall; sleep 1; n key -7; sleep 1; n shot e1-ended; n key -7; n key -7; sleep 1; n shot e2-asks; a msg; sleep 1; n shot e3-still-open; sleep 1
elif [ "$1" = camera ]; then
  sleep 6; n key 52; sleep 1; n shot k0-which; n key 49; sleep 1; n shot k1-camera; n key -5; sleep 2; n shot k2-sent; n key -6; sleep 2; n shot k3-live; n key -5; sleep 1; n key -7; n key 50; sleep 2; n shot k4-a17; n key -5; sleep 1; n shot k5-saved; n key -6; n key -7; sleep 1; n shot k6-back; n key -7
elif [ "$1" = news ]; then
  sleep 6; n shot w0-home; n key 49; sleep 1; n shot w1-waiting; n key -7; a news; sleep 1; n key 49; sleep 1; n shot w2-weather; n key -6; sleep 1; n shot w3-week; n key -7; n key -5; sleep 1; n shot w4-calendar
  n key -2; n key -5; sleep 1; n shot w5-event; n key -5; n key -6; sleep 2; n shot w5-copied; n key -6; sleep 1; n shot w5-again; n key -7; n key 35; sleep 1; n shot w6-more; a quit; sleep 3; n shot w7-off; n key -7; n key 49; sleep 1; n shot w8-still-there
elif [ "$1" = plan ]; then
  sleep 6; n shot p0-home; n key 53; sleep 1; n shot p1-waiting; a news; sleep 1; n shot p2-today; n key -1; n key -1; sleep 1; n shot p3-up; n key -5; sleep 1; n shot p4-open; n key -5; n key -4; sleep 1; n shot p5-tomorrow
  n key -4; sleep 1; n shot p6-empty; n key -6; n key -3; sleep 1; n shot p7-week-end; n key -7; sleep 1; n shot p8-home
elif [ "$1" = gym ]; then
  sleep 6; n key 51; sleep 1; n shot g0-set-up; n key -2; n key -4; sleep 1; n shot g1-work; n key -2; n key -3; n key -3; n key -3; n key -3; n key -3; n key -3; n key -1; n key -1; n key -3; n key -3; n key -3; n key -5; sleep 2; n shot g2-running
  n key -5; sleep 1; n shot g3-paused; n key -5; sleep 9; n shot g4-rest; n key -7; sleep 1; n shot g5-home; a call; sleep 1; n shot g6-call; a callend; sleep 1; n key -5; sleep 9; n key 51; sleep 1; n shot g7-later; n key -6; sleep 1; n shot g8-reset
elif [ "$1" = tools ]; then
  sleep 6; a news; sleep 1; n shot t0-home; n key 54; sleep 1; n shot t1-news; n key -5; sleep 1; n shot t2-story; n key -4; sleep 1; n shot t3-next; n key 35; n key 55; sleep 1; n shot t4-summary; n key -2; n key -2; n key -5; sleep 1; n shot t5-plan; n key 35
  n key 57; sleep 1; n shot t6-lists; n key -5; n key -5; n key -5; sleep 1; n shot t7-ticked; n key -6; sleep 1; n shot t8-reset; n key 35; n key 35; sleep 1; n shot t9-more; n key 49; sleep 1; n shot u1-notes; n key -5; sleep 1; n shot u2-note; n key 35
  n key 56; sleep 1; n shot u3-remind; n key 49; sleep 1; n "type call the dentist tomorrow at 3 pm"; sleep 2; n shot u4-check; n key -1; n key -4; sleep 1; n shot u5-moved; n key -5; sleep 1; n shot u6-saved
  n key 35; sleep 1; a ring; sleep 1; n shot x1-ring; n key 49; sleep 1; a controls; n key 35; sleep 1; n key -1; n key -5; sleep 1; n shot x2-controls; n key -5; n key 35
  n key 56; n key 50; sleep 2; n shot u7-speak; n key -5; sleep 2; n shot u8-heard; n key -7; n key -7; sleep 1
elif [ "$1" = messages ]; then
  sleep 6; a setup; a "note 1|Mum|WhatsApp|09:12|Lunch on Sunday?|1|0"; a "note 2|Gym|Gmail|09:30|Your class moved to 18:00|0|1"; sleep 1; n shot m0-popup; n key -7; sleep 1
  a "note 3|Sam|WhatsApp|09:38|Are you coming tonight? We're meeting at the usual place at eight, and Alex is bringing the board game.|1|1"; sleep 1; n shot m1-popup; n key -5; sleep 1; n shot m2-message
  n key 52; sleep 1; n shot m3-answered; n key -5; n key 42; sleep 1; n shot m4-list; n key -2; sleep 1; n shot m5-second; a "gone 2"; sleep 1; n shot m6-gone; n key 48; sleep 1; n shot m7-empty
  n key -7; n key -6; sleep 1; n shot m8-from-left-key; n key -7
  a "note 4|Sam|WhatsApp|09:50|Coming?|1|1"; sleep 1; n key -5; n key -6; sleep 1; n shot v1-listening; n key -5; sleep 2; n shot v2-check; n key -6; sleep 1; n key -5; sleep 2; n key -5; sleep 1; n shot v3-sent
else
sleep 6; a setup; sleep 1; n shot 1-home; a msg; sleep 1; n shot 2-message; n key -5; a call; sleep 1; n shot 3-call; n key -6; sleep 1; n shot 4-answered; n key -5; sleep 1
a call; sleep 1; a callend; sleep 1; n shot 5-call-ended; n key -5; n key 48; sleep 1; n shot 6-find; n key -5; sleep 1
n key 35; n key 50; sleep 1; n shot 7-settings; n key -5; n key -7; n key 35; n key 51; sleep 1; n shot 8-connection; n key -5; n key 35; n key 52; sleep 1; n shot 9-help; n key -5
a drop; sleep 6; n shot 10-back; sleep 1
fi
n quit; a quit; sleep 1
cat test/out/a17.txt; echo ----; cat test/out/nokia.txt
