#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
root="$PWD"
flutter create --platforms=android --org uz.rejam --project-name app --no-pub rejam_android
cp lib/main.dart rejam_android/lib/main.dart
mkdir -p rejam_android/android/app/src/main/kotlin/uz/rejam/app
cp native/MainActivity.kt rejam_android/android/app/src/main/kotlin/uz/rejam/app/
python3 - <<'PY'
import pathlib, re
import xml.etree.ElementTree as ET
p=pathlib.Path('rejam_android/android/app/src/main/AndroidManifest.xml')
ns='http://schemas.android.com/apk/res/android'
ET.register_namespace('android',ns)
key=lambda name:f'{{{ns}}}{name}'
tree=ET.parse(p); root=tree.getroot(); app=root.find('application')
app.set(key('label'),'Hayotiy rejam')
app.set(key('allowBackup'),'false')
app.set(key('icon'),'@drawable/rejam_icon')
if not any(x.get(key('name'))=='android.permission.POST_NOTIFICATIONS' for x in root.findall('uses-permission')):
    root.insert(0,ET.Element('uses-permission',{key('name'):'android.permission.POST_NOTIFICATIONS'}))
ET.SubElement(app,'receiver',{key('name'):'.ReminderReceiver',key('exported'):'false'})
tree.write(p,encoding='utf-8',xml_declaration=True)
for p in pathlib.Path('rejam_android/android/app').glob('build.gradle*'):
    s=p.read_text()
    s,n=re.subn(r'minSdk\s*=\s*flutter\.minSdkVersion','minSdk = 26',s)
    if not n: s,n=re.subn(r'minSdkVersion\s+flutter\.minSdkVersion','minSdkVersion 26',s)
    if not n: raise RuntimeError('Could not set minSdk to 26')
    p.write_text(s)
icon=pathlib.Path('rejam_android/android/app/src/main/res/drawable/rejam_icon.xml')
icon.parent.mkdir(parents=True,exist_ok=True)
icon.write_text('''<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="108dp" android:height="108dp" android:viewportWidth="108" android:viewportHeight="108"><path android:fillColor="#7943DC" android:pathData="M24,0 L84,0 Q108,0 108,24 L108,84 Q108,108 84,108 L24,108 Q0,108 0,84 L0,24 Q0,0 24,0 Z"/><path android:strokeColor="#FFFFFF" android:strokeWidth="10" android:strokeLineCap="round" android:strokeLineJoin="round" android:pathData="M28,55 L46,73 L81,34"/></vector>''')
PY
cd rejam_android
flutter pub get
flutter analyze --no-fatal-infos --no-fatal-warnings lib/main.dart
flutter build apk --release
cp build/app/outputs/flutter-apk/app-release.apk "$root/Hayotiy-rejam.apk"
