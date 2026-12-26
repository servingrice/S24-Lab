param([switch]$Development)
$ErrorActionPreference='Stop'
Set-Location $PSScriptRoot
. ./toolchain.ps1
$bt="$sdk\build-tools\36.0.0"
$jar="$sdk\platforms\android-36\android.jar"
function Assert-ProbeExit {if ($LASTEXITCODE){throw "Exit $LASTEXITCODE"}}
New-Item -Force -ItemType Directory classes48,dual,dual/lib/arm64-v8a,dual/lib/x86_64,assets | Out-Null
Copy-Item nativeBase/libprobe.so dual/lib/arm64-v8a/
Copy-Item nativeX/libprobe.so dual/lib/x86_64/
Copy-Item rtc/jni/arm64-v8a/*.so dual/lib/arm64-v8a/
Copy-Item rtc/jni/x86_64/*.so dual/lib/x86_64/
Copy-Item llama/LICENSE assets/llama-license.txt
$apk = 'Local-Lab-v4.8.apk'
$keyStore = 'test.jks'
$manifest = 'AndroidManifest.xml'
if ($Development) {
    $apk = 'Local-Lab-dev.apk'
    $keyStore = 'dev.jks'
    $manifest = 'classes48/dev-manifest.xml'
    [xml]$xml = Get-Content AndroidManifest.xml -Raw -Encoding utf8
    $ns = 'http://schemas.android.com/apk/res/android'
    $pkg = $xml.manifest.package
    $xml.manifest.package = "$pkg.dev"
    foreach ($node in $xml.SelectNodes('/manifest/application | /manifest/application/*')) {
        $name = $node.GetAttribute('name', $ns)
        if ($name.StartsWith('.')) { $null = $node.SetAttribute('name', $ns, "$pkg$name") }
        if ($node.GetAttribute('label', $ns) -eq 'S24 Local Lab') {
            $null = $node.SetAttribute('label', $ns, 'S24 Local Lab Dev')
        }
    }
    $xml.Save((Join-Path $PSScriptRoot $manifest))
}
javac -encoding UTF-8 -source 11 -target 11 -classpath "$jar;rtc/classes.jar" -d classes48 Main.java Lab.java InferService.java PeerService.java MessengerApp.java Wire.java Talk.java Persona.java Mirror.java Relay.java Discovery.java Mailbox.java Delivery.java MailJob.java Rhythm.java ReplyAlarm.java Conversation.java LineHistory.java LineImport.java LineShare.java LabScreen.java
Assert-ProbeExit
jar cf app.jar -C classes48 jp
Assert-ProbeExit
& "$bt\d8.bat" --min-api 30 --lib $jar --output dual app.jar rtc/classes.jar
Assert-ProbeExit
& "$bt\aapt2.exe" compile --dir res -o resources.zip
Assert-ProbeExit
& "$bt\aapt2.exe" link -o base.apk -I $jar --manifest $manifest -A assets resources.zip
Assert-ProbeExit
jar uf base.apk -C dual classes.dex -C dual lib
Assert-ProbeExit
& "$bt\zipalign.exe" -f -P 16 4 base.apk aligned.apk
Assert-ProbeExit
if(!(Test-Path $keyStore)){
keytool -genkeypair -alias probe -keystore $keyStore -storepass android -keypass android -keyalg RSA -keysize 3072 -validity 3650 -dname 'CN=S24 Local Test'
Assert-ProbeExit
}
& "$bt\apksigner.bat" sign --ks $keyStore --ks-pass pass:android --out $apk aligned.apk
Assert-ProbeExit
& "$bt\apksigner.bat" verify --verbose $apk
Assert-ProbeExit
& "$bt\aapt2.exe" dump badging $apk | Select-String 'package:|native-code|launchable-activity|permission'
Assert-ProbeExit
