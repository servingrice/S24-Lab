#requires -Version 7.0
param([switch]$InstallSdk, [switch]$CheckOnly, [switch]$JavaOnly)
$ErrorActionPreference = 'Stop'
Push-Location $PSScriptRoot
try {
    . ./toolchain.ps1
    Write-Host "SDK: $sdk`nJDK: $jdk"
    $null = Get-Command git.exe
    $parts = [ordered]@{
        'platforms;android-36' = 'platforms/android-36/android.jar'
        'build-tools;36.0.0' = 'build-tools/36.0.0/apksigner.bat'
        'ndk;28.2.13676358' = 'ndk/28.2.13676358/build/cmake/android.toolchain.cmake'
        'cmake;3.22.1' = 'cmake/3.22.1/bin/cmake.exe'
        'platform-tools' = 'platform-tools/adb.exe'
    }
    $missing = @($parts.Keys | Where-Object { !(Test-Path (Join-Path $sdk $parts[$_])) })
    if ($missing.Count -and $InstallSdk) {
        $manager = "$sdk/cmdline-tools/latest/bin/sdkmanager.bat"
        if (!(Test-Path $manager)) { throw 'Install Android SDK Command-line Tools (latest) in Android Studio SDK Manager.' }
        & $manager "--sdk_root=$sdk" @missing
        if ($LASTEXITCODE) { throw 'SDK installation failed.' }
        $missing = @($parts.Keys | Where-Object { !(Test-Path (Join-Path $sdk $parts[$_])) })
    }
    if ($missing.Count) { throw "Missing: $($missing -join ', '). Run ./dev.ps1 -InstallSdk" }
    New-Item -Force -ItemType Directory unit | Out-Null
    javac -encoding UTF-8 -d unit Persona.java Rhythm.java Conversation.java LineHistory.java Relay.java Discovery.java PersonaTest.java RhythmTest.java ConversationTest.java LineHistoryTest.java DiscoveryTest.java
    if ($LASTEXITCODE) { throw 'Test compilation failed' }
    foreach ($test in 'Persona','Rhythm','Conversation','LineHistory','Discovery') {
        java -ea -cp unit "jp.local.probe.${test}Test"
        if ($LASTEXITCODE) { throw "$test failed" }
    }
    if ($CheckOnly) { return }
    if (!$JavaOnly) {
        & ./prepareRtc.ps1
        & ./buildBase.ps1
        & ./buildX.ps1
    }
    & ./p2p.ps1 -Development
    Write-Host "Ready: $PSScriptRoot\Local-Lab-dev.apk"
} finally { Pop-Location }
