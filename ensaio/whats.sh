#!/usr/bin/env bash
# Um aplicativo vazio com o nome do WhatsApp, so para o botao "Abrir o WhatsApp" ter o que abrir no celular simulado.
set -e
mkdir -p /tmp/whats; cd /tmp/whats
cat > AndroidManifest.xml <<'M'
<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="com.whatsapp">
  <uses-sdk android:minSdkVersion="26" android:targetSdkVersion="34"/>
  <application android:hasCode="false" android:label="Zap de mentira">
    <activity android:name="android.app.Activity" android:exported="true"><intent-filter>
      <action android:name="android.intent.action.MAIN"/><category android:name="android.intent.category.LAUNCHER"/>
    </intent-filter></activity>
  </application>
</manifest>
M
B=$(ls -d $ANDROID_HOME/build-tools/*/ | sort -V | tail -1); J=$(ls $ANDROID_HOME/platforms/*/android.jar | sort -V | tail -1)
"$B/aapt2" link -I "$J" --manifest AndroidManifest.xml -o w.apk; "$B/zipalign" -f 4 w.apk whats.apk
keytool -genkeypair -keystore t.jks -storepass android -keypass android -alias f -keyalg RSA -validity 90 -dname "CN=teste-local" 2>/dev/null
"$B/apksigner" sign --ks t.jks --ks-pass pass:android whats.apk; cp whats.apk /tmp/ens/whats.apk
