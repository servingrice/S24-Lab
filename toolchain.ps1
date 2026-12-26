#requires -Version 7.0
$ErrorActionPreference = 'Stop'
$sdk = @($env:ANDROID_HOME, $env:ANDROID_SDK_ROOT,
    "$env:LOCALAPPDATA\Android\Sdk", "$env:USERPROFILE\AppData\Local\Android\Sdk") |
    Where-Object { $_ -and (Test-Path -LiteralPath $_ -PathType Container) } | Select-Object -First 1
if (!$sdk) { throw 'Set ANDROID_HOME to your Android SDK directory.' }
$jdk = @($env:JAVA_HOME, "$env:ProgramFiles\Android\Android Studio\jbr") |
    Where-Object { $_ -and (Test-Path -LiteralPath "$_\bin\javac.exe") } | Select-Object -First 1
if (!$jdk) { throw 'Install Android Studio or set JAVA_HOME to a JDK 17+ directory.' }
$env:JAVA_HOME = $jdk
$env:Path = "$sdk\cmake\3.22.1\bin;$jdk\bin;$sdk\platform-tools;$env:Path"
