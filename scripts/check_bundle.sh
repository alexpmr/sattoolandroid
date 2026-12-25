#!/usr/bin/env bash
# Confere um AAB antes do envio ao Google Play: estrutura, identificador, versão, API e permissões.
set -euo pipefail
aab="$1"
tool="${RUNNER_TEMP:-/tmp}/bundletool-1.18.1.jar"
if [ ! -s "$tool" ]; then
  curl -fsSL -o "$tool" https://github.com/google/bundletool/releases/download/1.18.1/bundletool-all-1.18.1.jar
fi
echo "675786493983787ffa11550bdb7c0715679a44e1643f3ff980a529e9c822595c  $tool" | sha256sum -c - > /dev/null

gradle=app/build.gradle.kts
java -jar "$tool" validate --bundle "$aab" > /dev/null
manifest() { java -jar "$tool" dump manifest --bundle "$aab" --xpath "$1"; }
expect() {
  if [ "$2" != "$3" ]; then echo "::error::$1: esperado '$3', encontrado '$2'"; exit 1; fi
  echo "OK | $1 | $2"
}
expect "applicationId" "$(manifest /manifest/@package)" com.pt2vhf.sattool
expect "targetSdkVersion" "$(manifest /manifest/uses-sdk/@android:targetSdkVersion)" 36
expect "minSdkVersion" "$(manifest /manifest/uses-sdk/@android:minSdkVersion)" 26
expect "versionName" "$(manifest /manifest/@android:versionName)" "$(grep -oP 'versionName = "\K[^"]+' "$gradle")"
expect "versionCode" "$(manifest /manifest/@android:versionCode)" "$(grep -oP 'versionCode = \K[0-9]+' "$gradle")"
# Uma permissão nova exige revisar a Segurança dos dados no Play Console antes de enviar.
expect "permissões" "$(manifest /manifest/uses-permission/@android:name | sort | xargs)" \
  "android.permission.ACCESS_COARSE_LOCATION android.permission.ACCESS_FINE_LOCATION android.permission.ACCESS_NETWORK_STATE android.permission.CAMERA android.permission.FOREGROUND_SERVICE android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK android.permission.INTERNET android.permission.POST_NOTIFICATIONS android.permission.RECEIVE_BOOT_COMPLETED android.permission.RECORD_AUDIO android.permission.SCHEDULE_EXACT_ALARM android.permission.VIBRATE android.permission.WAKE_LOCK android.permission.WRITE_EXTERNAL_STORAGE com.pt2vhf.sattool.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"
if [ -n "$(manifest /manifest/application/@android:debuggable)" ]; then
  echo "::error::O AAB está marcado como depurável."; exit 1
fi
