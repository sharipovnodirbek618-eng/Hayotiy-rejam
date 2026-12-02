#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
root="$PWD"
flutter create --platforms=android --org uz.rejam --project-name app --no-pub rejam_android
cp lib/main.dart rejam_android/lib/main.dart
mkdir -p rejam_android/assets rejam_android/android/app/src/main/res/drawable-nodpi
cp native/hr_logo.webp rejam_android/assets/hr_logo.webp
cp native/hr_logo.webp rejam_android/android/app/src/main/res/drawable-nodpi/rejam_icon.webp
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
pub=pathlib.Path('rejam_android/pubspec.yaml')
s=pub.read_text()
s,n=re.subn(r'(?m)^flutter:[ \t]*$', 'flutter:\n  assets:\n    - assets/hr_logo.webp',s,count=1)
if not n: raise RuntimeError('Missing flutter section')
pub.write_text(s)
PY
cd rejam_android
flutter pub get
flutter analyze --no-fatal-infos --no-fatal-warnings lib/main.dart
flutter build apk --release
cp build/app/outputs/flutter-apk/app-release.apk "$root/Hayotiy-rejam.apk"
