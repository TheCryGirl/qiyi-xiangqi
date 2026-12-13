$ErrorActionPreference='Stop'
$root=Split-Path $PSScriptRoot -Parent
$main="$root/app/src/main"
$ns='http://schemas.android.com/apk/res/android'
[xml]$manifest=[IO.File]::ReadAllText("$main/AndroidManifest.xml")
if($manifest.SelectNodes('//uses-permission|//service').Count){throw 'Local practice must not request external control, network or capture services'}
$screen=@($manifest.SelectNodes('//activity')|Where-Object {$_.GetAttribute('name',$ns) -eq '.PracticeActivity'})
if($screen.Count -ne 1 -or $screen[0].GetAttribute('exported',$ns) -ne 'false'){throw 'Expected internal-only practice activity'}
[xml]$mainLayout=[IO.File]::ReadAllText("$main/res/layout/activity_main.xml")
if(@($mainLayout.SelectNodes('//Button')|Where-Object {$_.GetAttribute('id',$ns) -eq '@+id/btn_practice'}).Count -ne 1){throw 'Missing practice entrance'}
[xml]$layout=[IO.File]::ReadAllText("$main/res/layout/activity_practice.xml")
foreach($id in 'photo','standard','practice_board','status','line_detail','settings','analyze','play_one','start','pause','stop','undo','record','controller','collapse','handle'){
 $nodes=@($layout.SelectNodes('//*[@*]')|Where-Object {$_.GetAttribute('id',$ns) -eq "@+id/$id"}); if($nodes.Count -ne 1){throw "Missing or ambiguous $id"}
 if($nodes[0].Name -eq 'Button' -and $nodes[0].GetAttribute('style') -ne '@style/PracticeAction'){throw "Missing minimum touch style: $id"}
}
$panel=$layout.SelectSingleNode('//*[@*[.="@+id/controller"]]')
if($panel.GetAttribute('clickable',$ns) -ne 'true'){throw 'Overlay must consume taps on empty space'}
if($layout.SelectNodes('//ScrollView//ScrollView').Count){throw 'Unexpected nested vertical scrolling'}
'Practice activity, no additional permissions, layout and controls: PASS'
