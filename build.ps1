param(
    [string]$SdkTools = "$env:TEMP\h6-app-tools\build\android-14",
    [string]$AndroidJar = "$env:TEMP\h6-app-tools\platform\android-9\android.jar",
    [string]$JavaHome = $env:JAVA_HOME
)
$ErrorActionPreference='Stop'
if(!$JavaHome){$JavaHome=(Get-ChildItem "$env:TEMP\h6-app-tools\java" -Directory | Select-Object -First 1).FullName}
$env:JAVA_HOME=$JavaHome
function Invoke-BuildStep([string]$program,[string[]]$options){
    & $program @options
    if($LASTEXITCODE -ne 0){throw "$program exited with $LASTEXITCODE"}
}
Push-Location $PSScriptRoot
try {
    $id=[guid]::NewGuid().ToString('N')
    $b=Join-Path $env:TEMP "H6-build-$id"
    $keyDir=Join-Path $env:LOCALAPPDATA 'H6Tuner\signing'
    $key=Join-Path $keyDir 'h6-local.jks'
    [void](New-Item -ItemType Directory -Force -Path $b,"$b\classes","$b\dex",$keyDir)
    if(!(Test-Path $key)){
        $env:H6_APK_PASS=[guid]::NewGuid().ToString('N')
        ConvertFrom-SecureString (ConvertTo-SecureString $env:H6_APK_PASS -AsPlainText -Force) | Set-Content "$keyDir\pass.dpapi"
        Invoke-BuildStep "$JavaHome\bin\keytool.exe" @('-genkeypair','-keystore',$key,'-alias','h6','-storepass:env','H6_APK_PASS','-keypass:env','H6_APK_PASS','-keyalg','RSA','-keysize','2048','-validity','7300','-dname','CN=H6 Local Build')
    }else{
        $secure=ConvertTo-SecureString (Get-Content "$keyDir\pass.dpapi")
        $env:H6_APK_PASS=[Net.NetworkCredential]::new('h6',$secure).Password
    }
    Invoke-BuildStep "$JavaHome\bin\javac.exe" @('-encoding','UTF-8','--release','8','-classpath',$AndroidJar,'-d',"$b\classes",'src\local\h6\tuner\MainActivity.java')
    $files=(Get-ChildItem "$b\classes" -Filter '*.class' -Recurse).FullName
    Invoke-BuildStep "$JavaHome\bin\java.exe" (@('-cp',"$SdkTools\lib\d8.jar",'com.android.tools.r8.D8','--min-api','28','--lib',$AndroidJar,'--output',"$b\dex")+$files)
    Invoke-BuildStep "$SdkTools\aapt2.exe" @('compile','--dir','res','-o',"$b\res.zip")
    Invoke-BuildStep "$SdkTools\aapt2.exe" @('link','-I',$AndroidJar,'--manifest','AndroidManifest.xml','-o',"$b\base.apk","$b\res.zip")
    Invoke-BuildStep "$JavaHome\bin\jar.exe" @('uf',"$b\base.apk",'-C',"$b\dex",'classes.dex')
    $nativeTools=if($env:H6_NATIVE_TOOLS){$env:H6_NATIVE_TOOLS}else{Join-Path $env:TEMP 'h6-decode-lab'}
    $zig=Join-Path $nativeTools 'ziglang\zig.exe'
    $abi='lib/armeabi-v7a'
    [void](New-Item -ItemType Directory -Force -Path "$b/$abi")
    Invoke-BuildStep $zig @('cc','-target','arm-linux-musleabi','-mcpu=cortex_a9','-ffreestanding','-fPIC','-Os','-fno-stack-protector','-c','native/hd0.c','-o',"$b/hd0.o")
    Invoke-BuildStep $zig @('ld.lld','-shared','-soname','libhd0.so','-z','defs','-z','now','-z','relro',"$b/hd0.o","$nativeTools/libc.so",'-o',"$b/$abi/libhd0.so")
    Invoke-BuildStep "$JavaHome\bin\jar.exe" @('uf',"$b\base.apk",'-C',$b,"$abi/libhd0.so")
    Invoke-BuildStep $zig @('cc','-target','arm-linux-musleabi','-mcpu=cortex_a9','-ffreestanding','-fPIC','-Os','-fno-stack-protector','-c','native/dlp_read.c','-o',"$b/dlp_read.o")
    Invoke-BuildStep $zig @('ld.lld','-shared','-soname','libdlpread.so','-z','defs','-z','now','-z','relro',"$b/dlp_read.o","$nativeTools/libc.so",'-o',"$b/$abi/libdlpread.so")
    Invoke-BuildStep "$JavaHome\bin\jar.exe" @('uf',"$b\base.apk",'-C',$b,"$abi/libdlpread.so")
    Invoke-BuildStep "$SdkTools\zipalign.exe" @('-f','4',"$b\base.apk","$b\aligned.apk")
    $signer="$SdkTools\lib\apksigner.jar"
    Invoke-BuildStep "$JavaHome\bin\java.exe" @('-jar',$signer,'sign','--ks',$key,'--ks-pass','env:H6_APK_PASS','--out','H6-Tuner.apk',"$b\aligned.apk")
    Invoke-BuildStep "$JavaHome\bin\java.exe" @('-jar',$signer,'verify','--verbose','H6-Tuner.apk')
    Invoke-BuildStep "$SdkTools\aapt.exe" @('dump','badging','H6-Tuner.apk')
}finally{
    $env:H6_APK_PASS=$null
    Pop-Location
}
