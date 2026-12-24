#!/usr/bin/env bash
# O aplicativo de conversas de mentira. O codigo dele nao fica no repositorio: vem da area fechada e some com a maquina.
set -e
mkdir -p /tmp/falso; cd /tmp/falso; printf '%s' "$FALSO_SRC" | base64 -d | tar xz
B=$(ls -d $ANDROID_HOME/build-tools/*/ | sort -V | tail -1); J=$ANDROID_HOME/platforms/android-34/android.jar; [ -f $J ] || J=$(ls $ANDROID_HOME/platforms/*/android.jar | sort -V | tail -1)
mkdir -p out/c; javac -encoding UTF-8 -source 8 -target 8 -Xlint:-options -bootclasspath "$J" -d out/c $(find src -name '*.java')
"$B/d8" --min-api 28 --lib "$J" --output out $(find out/c -name '*.class')
"$B/aapt2" link -I "$J" --manifest AndroidManifest.xml -o out/f.apk; (cd out; zip -q f.apk classes.dex)
"$B/zipalign" -f 4 out/f.apk out/falso.apk
keytool -genkeypair -keystore t.jks -storepass android -keypass android -alias f -keyalg RSA -validity 90 -dname "CN=teste-local" 2>/dev/null
"$B/apksigner" sign --ks t.jks --ks-pass pass:android out/falso.apk; cp out/falso.apk /tmp/ens/falso.apk; ls -l /tmp/ens/falso.apk
