$ErrorActionPreference='Stop'
Set-Location $PSScriptRoot
$env:JAVA_HOME='C:\Program Files\Android\Android Studio\jbr'
$env:Path="$env:JAVA_HOME\bin;$env:Path"
$sdk="$env:USERPROFILE\AppData\Local\Android\Sdk"
$bt="$sdk\build-tools\36.0.0"
$jar="$sdk\platforms\android-36\android.jar"
function Assert-ProbeExit {if ($LASTEXITCODE){throw "Exit $LASTEXITCODE"}}
New-Item -Force -ItemType Directory classes48,dual,dual/lib/arm64-v8a,dual/lib/x86_64,assets | Out-Null
Copy-Item nativeBase/libprobe.so dual/lib/arm64-v8a/
Copy-Item nativeX/libprobe.so dual/lib/x86_64/
Copy-Item rtc/jni/arm64-v8a/*.so dual/lib/arm64-v8a/
Copy-Item rtc/jni/x86_64/*.so dual/lib/x86_64/
Copy-Item llama/LICENSE assets/llama-license.txt
javac -encoding UTF-8 -source 11 -target 11 -classpath "$jar;rtc/classes.jar" -d classes48 Main.java Lab.java InferService.java PeerService.java MessengerApp.java Wire.java Talk.java Persona.java Mirror.java Relay.java Discovery.java Mailbox.java Delivery.java MailJob.java Rhythm.java ReplyAlarm.java Conversation.java LineHistory.java LineImport.java LineShare.java LabScreen.java
Assert-ProbeExit
jar cf app.jar -C classes48 .
Assert-ProbeExit
& "$bt\d8.bat" --min-api 30 --lib $jar --output dual app.jar rtc/classes.jar
Assert-ProbeExit
& "$bt\aapt2.exe" compile --dir res -o resources.zip
Assert-ProbeExit
& "$bt\aapt2.exe" link -o base.apk -I $jar --manifest AndroidManifest.xml -A assets resources.zip
Assert-ProbeExit
jar uf base.apk -C dual classes.dex -C dual lib
Assert-ProbeExit
& "$bt\zipalign.exe" -f -P 16 4 base.apk aligned.apk
Assert-ProbeExit
if(!(Test-Path test.jks)){
keytool -genkeypair -alias probe -keystore test.jks -storepass android -keypass android -keyalg RSA -keysize 3072 -validity 3650 -dname 'CN=S24 Local Test'
Assert-ProbeExit
}
& "$bt\apksigner.bat" sign --ks test.jks --ks-pass pass:android --out Local-Lab-v4.8.apk aligned.apk
Assert-ProbeExit
& "$bt\apksigner.bat" verify --verbose Local-Lab-v4.8.apk
Assert-ProbeExit
& "$bt\aapt2.exe" dump badging Local-Lab-v4.8.apk | Select-String 'package:|native-code|launchable-activity|permission'




