param([Parameter(Mandatory)][string]$Opening,[Parameter(Mandatory)][string]$Selection,[Parameter(Mandatory)][string]$Endgame,[string]$Jdk=$env:JAVA_HOME,[string]$LiftedRook)
$ErrorActionPreference='Stop'
$root=Split-Path $PSScriptRoot -Parent
$out=Join-Path $root 'build/vision-tests'
[IO.Directory]::CreateDirectory($out)|Out-Null
& "$Jdk/bin/javac.exe" '-J-Duser.language=en' -encoding UTF-8 -d $out -sourcepath "$root/app/src/main/java" "$PSScriptRoot/ScanSamples.java" "$PSScriptRoot/GuideSamples.java" "$PSScriptRoot/HybridSamples.java"
if($LASTEXITCODE){exit $LASTEXITCODE}
if($LiftedRook){
    & "$Jdk/bin/java.exe" '-Djava.awt.headless=true' -cp $out HybridSamples $Opening $Selection $Endgame $LiftedRook
    if($LASTEXITCODE){exit $LASTEXITCODE}
}
& "$Jdk/bin/java.exe" '-Djava.awt.headless=true' -cp $out ScanSamples $Opening $Selection $Endgame
if($LASTEXITCODE){exit $LASTEXITCODE}
& "$Jdk/bin/java.exe" '-Djava.awt.headless=true' -cp $out com.qiyi.board.assist.GuideSamples $Opening $Selection $Endgame
exit $LASTEXITCODE
