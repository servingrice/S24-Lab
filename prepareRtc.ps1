$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot
$version='150.7871.10'
$sha='A7FCE0BD117E52E7DCF5F89A8A706FF4B7C03FB54F496FB404A03F87B215E343'
if(!(Test-Path -LiteralPath rtc.aar)){
    Invoke-WebRequest "https://repo.maven.apache.org/maven2/io/github/webrtc-sdk/android/$version/android-$version.aar" -OutFile rtc.aar
}
if((Get-FileHash rtc.aar).Hash -ne $sha){throw 'WebRTC checksum mismatch'}
Copy-Item rtc.aar rtc.zip
Expand-Archive rtc.zip -DestinationPath rtc -Force
