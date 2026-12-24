#!/usr/bin/env bash
# Monta a sonda no proprio GitHub: o mesmo codigo, um pacote por rodada (com.ensaio.sonda.<rodada>).
set -e
S=/tmp/ens; mkdir -p $S; cp ensaio/*.sh $S/
R=$PWD/ensaio/sonda
B=$(ls -d $ANDROID_HOME/build-tools/*/ | sort -V | tail -1); J=$ANDROID_HOME/platforms/android-36/android.jar; [ -f $J ] || J=$(ls $ANDROID_HOME/platforms/*/android.jar | sort -V | tail -1)
mkdir -p /tmp/sonda/c; cd /tmp/sonda
javac -encoding UTF-8 -source 8 -target 8 -Xlint:-options -bootclasspath "$J" -d c $(find $R/src -name '*.java')
"$B/d8" --min-api 34 --lib "$J" --output . $(find c -name '*.class')
keytool -genkeypair -keystore t.jks -storepass android -keypass android -alias s -keyalg RSA -validity 90 -dname "CN=sonda-local" 2>/dev/null
for r in evento alarme eventoinsiste alarmeinsiste; do
  "$B/aapt2" link -I "$J" --manifest $R/AndroidManifest.xml --rename-manifest-package com.ensaio.sonda.$r -o $r.apk
  zip -q $r.apk classes.dex
  "$B/zipalign" -f 4 $r.apk $r-alinhado.apk
  "$B/apksigner" sign --ks t.jks --ks-pass pass:android --out $S/sonda-$r.apk $r-alinhado.apk
done
ls -l $S/sonda-*.apk
