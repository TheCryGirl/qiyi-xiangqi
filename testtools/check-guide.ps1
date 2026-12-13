$ErrorActionPreference='Stop'
$root=Split-Path $PSScriptRoot -Parent
$main="$root/app/src/main";$ns='http://schemas.android.com/apk/res/android'
[xml]$doc=[IO.File]::ReadAllText("$main/AndroidManifest.xml")
$required=@('android.permission.SYSTEM_ALERT_WINDOW','android.permission.FOREGROUND_SERVICE','android.permission.FOREGROUND_SERVICE_MEDIA_PROJECTION','android.permission.POST_NOTIFICATIONS')
$declared=@($doc.SelectNodes('//uses-permission|//uses-permission-sdk-23')|ForEach-Object {$_.GetAttribute('name',$ns)})
if(!$declared.Count -or (Compare-Object $required $declared)){throw 'Screen permission set differs from explicit allowlist'}
$services=@($doc.SelectNodes('//service'))
if($services.Count -ne 1 -or $services[0].GetAttribute('name',$ns) -ne '.assist.GuideService' -or $services[0].GetAttribute('exported',$ns) -ne 'false' -or $services[0].GetAttribute('foregroundServiceType',$ns) -ne 'mediaProjection'){throw 'Expected exactly one private projection service'}
$entries=@($doc.SelectNodes('//activity')|Where-Object {$_.GetAttribute('name',$ns) -eq '.assist.GuideActivity'})
if($entries.Count -ne 1 -or $entries[0].GetAttribute('exported',$ns) -ne 'false'){throw 'Setup screen must not be exported'}
[xml]$layout=[IO.File]::ReadAllText("$main/res/layout/activity_guide.xml")
foreach($id in 'guide_start','guide_stop','guide_turn','guide_side','guide_consent','guide_calibrate','guide_policy'){
 $node=@($layout.SelectNodes('//*[@*]')|Where-Object {$_.GetAttribute('id',$ns) -eq "@+id/$id"})
 if($node.Count -ne 1){throw "Missing $id"}
 if($id -eq 'guide_consent' -and $node[0].GetAttribute('checked',$ns) -eq 'true'){throw 'Must require explicit acknowledgement'}
}
[xml]$detail=[IO.File]::ReadAllText("$main/res/layout/guide_detail.xml")
$text=$detail.SelectSingleNode('//TextView')
if(!$text -or $text.GetAttribute('singleLine',$ns) -eq 'true' -or $text.GetAttribute('ellipsize',$ns)){throw 'Diagnostic reason must not be truncated'}
if($detail.DocumentElement.Name -ne 'ScrollView' -or $text.GetAttribute('id',$ns) -ne '@+id/guide_reason'){throw 'Long diagnostics must be scrollable'}
'Guide consent, permission allowlist, multi-line diagnostics and private media projection: PASS'
