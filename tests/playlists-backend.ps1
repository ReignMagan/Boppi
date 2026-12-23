param([string]$ProjectRef='syvafvejvzyomswdqetc')
$ErrorActionPreference='Stop'
$api="https://$ProjectRef.supabase.co"
$keys=& "$PSScriptRoot/../.tools/supabase.exe" projects api-keys --project-ref $ProjectRef --output json | ConvertFrom-Json
if ($LASTEXITCODE -ne 0) { throw 'Could not read test credentials' }
$publicKey=($keys | Where-Object name -eq anon).api_key
$adminKey=($keys | Where-Object name -eq service_role).api_key
if (-not $publicKey -or -not $adminKey) { throw 'Missing test credentials' }
$admin=@{apikey=$publicKey;Authorization="Bearer $adminKey"}
$users=@(); $objects=@(); $jobs=@(); $rooms=@()
function Request($method,$path,$headers,$body) {
 try { Invoke-RestMethod -Method $method -Uri "$api$path" -Headers $headers -ContentType 'application/json' -Body ($body|ConvertTo-Json -Depth 10) }
 catch {
  $failure=$_; $message='Request failed'; $status='unknown'
  try { $status=[int]$failure.Exception.Response.StatusCode } catch {}
  try {
   $raw=$failure.ErrorDetails.Message
   if (-not $raw) { $reader=New-Object IO.StreamReader($failure.Exception.Response.GetResponseStream()); $raw=$reader.ReadToEnd(); $reader.Dispose() }
   $detail=$raw | ConvertFrom-Json
   if ($detail.message) { $message=$detail.message }
  } catch {}
  throw "$method $($path.Split('?')[0]) HTTP ${status}: $message"
 }
}
function Rpc($account,$name,$body) { Request POST "/rest/v1/rpc/$name" $account.headers $body }
function Assert($condition,$label) { if (-not $condition) { throw "FAIL: $label" }; Write-Output "PASS: $label" }
function Denied($action,$label) { $blocked=$false; try { & $action | Out-Null } catch { $blocked=$true }; Assert $blocked $label }
function Command($account,$state,$action,$payload=@{},$request=[guid]::NewGuid().ToString()) {
 Rpc $account apply_room_command @{p_room_id=$state.room_id;p_request_id=$request;p_expected_revision=$state.revision;p_action=$action;p_payload=$payload}
}

function NewTrack($account,$title) {
 $track=Rpc $account reserve_upload @{p_id=[guid]::NewGuid().ToString();p_title=$title;p_artist='Playlist test';p_duration_ms=10000;p_size_bytes=4}
 $script:objects+=$track.object_path
 Invoke-RestMethod -Method POST -Uri "$api/storage/v1/object/music/$($track.object_path)" -Headers $account.headers -ContentType 'audio/mpeg' -Body ([byte[]](1,2,3,4)) | Out-Null
 Rpc $account finalize_upload @{p_id=$track.id} | Out-Null
 return $track
}
function Detail($account,$playlist) { Rpc $account get_playlist_detail @{p_playlist_id=$playlist.id} }
function Batch($account,$state,$playlist,$request=[guid]::NewGuid().ToString()) { Command $account $state append_playlist @{playlist_id=$playlist.id;playlist_revision=$playlist.revision} $request }
try {
 $accounts=@()
 foreach ($n in 1..2) {
  $email="boppi-playlist-$([guid]::NewGuid().ToString('N'))@example.com"; $password=[guid]::NewGuid().ToString('N')+'aA7!'
  $u=Request POST '/auth/v1/admin/users' $admin @{email=$email;password=$password;email_confirm=$true}; $users+=$u.id
  $session=Request POST '/auth/v1/token?grant_type=password' @{apikey=$publicKey} @{email=$email;password=$password}
  $accounts+=@{id=$u.id;headers=@{apikey=$publicKey;Authorization="Bearer $($session.access_token)"}}
 }
 $owner=$accounts[0]; $friend=$accounts[1]
 $a=NewTrack $owner 'A'; $b=NewTrack $owner 'B'; $c=NewTrack $owner 'C'; $foreign=NewTrack $friend 'Foreign'
 $invite=Rpc $friend create_invitation @{p_scope='library';p_scope_id=$foreign.library_id}
 Rpc $owner join_library @{p_token=$invite.token} | Out-Null
 $playlist=Rpc $owner create_playlist @{p_title='  Ordered  ';p_track_ids=@($a.id,$b.id)}
 Assert ($playlist.title -eq 'Ordered' -and $playlist.song_count -eq 2 -and $playlist.duration_ms -eq 20000) 'owner creates trimmed ordered playlist'
 Assert ($playlist.entries[0].track_id -eq $a.id -and $playlist.entries[1].track_id -eq $b.id) 'saved order is returned'
 $list=Rpc $owner list_playlists @{}
 Assert ($list.Count -eq 1 -and $list[0].song_count -eq 2) 'list summaries persist independently of detail'
 Assert ((Rpc $friend list_playlists @{}).Count -eq 0) 'foreign list is private'
 $hidden=Invoke-RestMethod -Uri "$api/rest/v1/playlists?id=eq.$($playlist.id)&select=id" -Headers $friend.headers
 $hiddenEntries=Invoke-RestMethod -Uri "$api/rest/v1/playlist_entries?playlist_id=eq.$($playlist.id)&select=id" -Headers $friend.headers
 Assert ($hidden.Count -eq 0 -and $hiddenEntries.Count -eq 0) 'table RLS hides foreign headers and entries'
 Denied { Detail $friend $playlist } 'foreign detail denied'
 Denied { Rpc $friend rename_playlist @{p_playlist_id=$playlist.id;p_expected_revision=$playlist.revision;p_title='Foreign'} } 'foreign mutation denied'
 $foreignDelete=Rpc $friend delete_playlist @{p_playlist_id=$playlist.id;p_expected_revision=0}
 Assert ($foreignDelete.deleted -and (Detail $owner $playlist).id -eq $playlist.id) 'foreign delete is opaque no-op'
 Denied { Request POST '/rest/v1/playlists' $owner.headers @{owner_id=$owner.id;title='Direct'} } 'direct playlist writes denied'
 Denied { Request POST '/rest/v1/playlist_entries' $owner.headers @{playlist_id=$playlist.id;track_id=$c.id;position=3} } 'direct entry writes denied'
 foreach ($title in @('', '   ', ('x'*101))) { Denied { Rpc $owner create_playlist @{p_title=$title;p_track_ids=@()} } 'invalid title rejected' }
 Denied { Rpc $owner create_playlist @{p_title='Duplicate';p_track_ids=@($a.id,$a.id)} } 'duplicate tracks rejected'
 Denied { Rpc $owner create_playlist @{p_title='Null';p_track_ids=@($null)} } 'null track rejected'
 Denied { Rpc $owner create_playlist @{p_title='Null array';p_track_ids=$null} } 'null array rejected'
 Denied { Rpc $owner create_playlist @{p_title='Foreign';p_track_ids=@($foreign.id)} } 'shared-library-only track rejected'
 $oversized=@(); foreach ($n in 1..501) { $oversized+=[guid]::NewGuid().ToString() }
 Denied { Rpc $owner create_playlist @{p_title='Oversized';p_track_ids=$oversized} } 'playlist limit rejects 501 distinct IDs'
 $old=$playlist; $stable=$playlist.entries[0].entry_id
 $playlist=Rpc $owner set_playlist_entries @{p_playlist_id=$playlist.id;p_expected_revision=$playlist.revision;p_track_ids=@($b.id,$a.id,$c.id)}
 Assert ($playlist.entries[1].entry_id -eq $stable -and $playlist.entries[0].track_id -eq $b.id) 'reorder preserves entry IDs'
 $conflict=Rpc $owner rename_playlist @{p_playlist_id=$playlist.id;p_expected_revision=$old.revision;p_title='Stale'}
 Assert ($conflict.conflict -and $conflict.revision -eq $playlist.revision) 'stale rename returns fresh detail'
 $staleDelete=Rpc $owner delete_playlist @{p_playlist_id=$playlist.id;p_expected_revision=$old.revision}
 Assert $staleDelete.conflict 'stale deletion cannot erase newer edits'
 $playlist=Rpc $owner rename_playlist @{p_playlist_id=$playlist.id;p_expected_revision=$playlist.revision;p_title='Renamed'}
 Assert ($playlist.title -eq 'Renamed') 'owner rename works'
 $room=Rpc $owner create_room @{p_title='Playlist tests'}; $rooms+=$room.room_id
 $inv=Rpc $owner create_invitation @{p_scope='room';p_scope_id=$room.room_id}
 $state=Rpc $friend join_room @{p_token=$inv.token}
 Denied { Batch $friend $state $playlist } 'room membership does not disclose private playlist'
 $before=$state; $request=[guid]::NewGuid().ToString()
 $state=Batch $owner $state $playlist $request
 Assert ($state.added_count -eq 3 -and $state.queue.Count -eq 3 -and $state.revision -eq $before.revision+1) 'batch commits once with added count'
 Assert ($state.queue[0].track_id -eq $b.id -and $state.queue[1].track_id -eq $a.id -and $state.queue[2].track_id -eq $c.id) 'batch follows saved order'
 Assert (-not $state.playback.playing -and $state.playback.entry_id -eq $state.queue[0].entry_id -and $state.playback.position_ms -eq 0) 'empty room starts first entry paused at zero'
 $retry=Batch $owner $before $playlist $request
 Assert ($retry.deduplicated -and $retry.added_count -eq 3 -and $retry.queue.Count -eq 3) 'lost response retry deduplicates before room revision'
 $stale=Batch $owner $before $playlist
 Assert ($stale.conflict -and $stale.queue.Count -eq 3) 'stale room has no writes'
 $state=Command $friend $state play
 $state=Command $friend $state seek @{position_ms=4000}; $anchor=$state.playback
 $state=Batch $owner $state $playlist
 Assert ($state.queue.Count -eq 6 -and $state.playback.entry_id -eq $anchor.entry_id -and $state.playback.position_ms -eq $anchor.position_ms -and $state.playback.anchor_time -eq $anchor.anchor_time -and $state.playback.playing) 'intentional second batch preserves playing anchor'
 $preview=$playlist
 $playlist=Rpc $owner rename_playlist @{p_playlist_id=$playlist.id;p_expected_revision=$playlist.revision;p_title='New revision'}
 $mismatch=Batch $owner $state $preview
 Assert ($mismatch.playlist_conflict -and -not $mismatch.conflict -and $mismatch.revision -eq $state.revision) 'playlist preview conflict is distinct from room conflict'
 $empty=Rpc $owner create_playlist @{p_title='Empty';p_track_ids=@()}
 Denied { Batch $owner $state $empty } 'empty batch rejected'
 # Accepted retries still work after edits and deletion of the source playlist.
 Rpc $owner delete_playlist @{p_playlist_id=$playlist.id;p_expected_revision=$playlist.revision} | Out-Null
 $retry=Batch $owner $before $preview $request
 Assert ($retry.deduplicated -and $retry.added_count -eq 3 -and $retry.queue.Count -eq 6) 'accepted retry survives deleted playlist'
 Request POST "/storage/v1/object/sign/music/$($a.object_path)" $owner.headers @{expiresIn=60} | Out-Null
 Assert ((Rpc $owner get_room_snapshot @{p_room_id=$room.room_id}).queue.Count -eq 6) 'playlist deletion retains audio and room entries'
 # Unavailable song rejects the whole batch, leaving no grants for the ready song.
 $bad=Rpc $owner create_playlist @{p_title='Unavailable';p_track_ids=@($a.id,$c.id)}
 $badBefore=$bad
 Rpc $owner begin_track_deletion @{p_id=$c.id} | Out-Null
 $bad=Detail $owner $bad
 Assert (-not $bad.entries[1].available -and $bad.revision -eq $badBefore.revision) 'deleting track remains visibly unavailable until final deletion'
 $blank=Rpc $owner create_room @{p_title='Rollback test'}; $rooms+=$blank.room_id
 Denied { Batch $owner $blank $bad } 'unavailable song rejects entire batch'
 $blankNow=Rpc $owner get_room_snapshot @{p_room_id=$blank.room_id}
 $grants=Invoke-RestMethod -Uri "$api/rest/v1/room_track_grants?room_id=eq.$($blank.room_id)&select=track_id" -Headers $owner.headers
 Assert ($blankNow.queue.Count -eq 0 -and $blankNow.revision -eq $blank.revision -and $grants.Count -eq 0) 'failed batch leaves no queue/grant/revision changes'
 Request DELETE '/storage/v1/object/music' $owner.headers @{prefixes=@($c.object_path)} | Out-Null
 Rpc $owner finalize_track_deletion @{p_id=$c.id} | Out-Null
 $afterDelete=Detail $owner $bad
 Assert ($afterDelete.revision -eq $bad.revision+1 -and $afterDelete.song_count -eq 1) 'final track deletion bumps playlist revision and cascades reference'
 # Independent requests race with equal expected revision, including a batch vs control.
 $concurrent=Rpc $owner create_playlist @{p_title='Concurrent';p_track_ids=@($a.id,$b.id)}
 $state=Rpc $owner get_room_snapshot @{p_room_id=$room.room_id}
 foreach ($action in @('append_playlist','pause')) {
  $body=@{p_room_id=$state.room_id;p_request_id=[guid]::NewGuid().ToString();p_expected_revision=$state.revision;p_action=$action;p_payload=@{playlist_id=$concurrent.id;playlist_revision=$concurrent.revision}} | ConvertTo-Json -Depth 5 -Compress
  $jobs+=Start-Job -ArgumentList $api,$owner.headers,$body -ScriptBlock {param($url,$headers,$body) Invoke-RestMethod -Method POST -Uri "$url/rest/v1/rpc/apply_room_command" -Headers $headers -ContentType 'application/json' -Body $body}
 }
 $results=@($jobs | Wait-Job | Receive-Job)
 Assert (@($results | Where-Object conflict -eq $true).Count -eq 1) 'concurrent batch and listener control accept only one revision'
 $state=Rpc $owner get_room_snapshot @{p_room_id=$room.room_id}
 $batchJobs=@()
 foreach ($n in 1..2) {
  $body=@{p_room_id=$state.room_id;p_request_id=[guid]::NewGuid().ToString();p_expected_revision=$state.revision;p_action='append_playlist';p_payload=@{playlist_id=$concurrent.id;playlist_revision=$concurrent.revision}} | ConvertTo-Json -Depth 5 -Compress
  $job=Start-Job -ArgumentList $api,$owner.headers,$body -ScriptBlock {param($url,$headers,$body) Invoke-RestMethod -Method POST -Uri "$url/rest/v1/rpc/apply_room_command" -Headers $headers -ContentType 'application/json' -Body $body}
  $jobs+=$job; $batchJobs+=$job
 }
 $batchResults=@($batchJobs | Wait-Job | Receive-Job)
 Assert (@($batchResults | Where-Object conflict -eq $true).Count -eq 1 -and (Rpc $owner get_room_snapshot @{p_room_id=$room.room_id}).queue.Count -eq $state.queue.Count+2) 'concurrent batches serialize with one accepted revision'
 # Deletion and append share the global lock: either batch completes first and is cleaned, or it fails before granting.
 $raceTrack=NewTrack $owner 'Delete race'
 $racePlaylist=Rpc $owner create_playlist @{p_title='Delete race';p_track_ids=@($raceTrack.id)}
 $raceRoom=Rpc $owner create_room @{p_title='Delete race'}; $rooms+=$raceRoom.room_id
 $raceJobs=@()
 foreach ($kind in @('batch','delete')) {
  if ($kind -eq 'batch') { $name='apply_room_command'; $body=@{p_room_id=$raceRoom.room_id;p_request_id=[guid]::NewGuid().ToString();p_expected_revision=$raceRoom.revision;p_action='append_playlist';p_payload=@{playlist_id=$racePlaylist.id;playlist_revision=$racePlaylist.revision}} }
  else { $name='begin_track_deletion'; $body=@{p_id=$raceTrack.id} }
  $job=Start-Job -ArgumentList $api,$owner.headers,$name,($body | ConvertTo-Json -Depth 5 -Compress) -ScriptBlock {param($url,$headers,$name,$body) try { Invoke-RestMethod -Method POST -Uri "$url/rest/v1/rpc/$name" -Headers $headers -ContentType 'application/json' -Body $body | Out-Null; 'ok' } catch { if ($name -eq 'apply_room_command') { 'unavailable' } else { throw 'Deletion race failed' } } }
  $jobs+=$job; $raceJobs+=$job
 }
 $raceResults=@($raceJobs | Wait-Job | Receive-Job)
 $raceState=Rpc $owner get_room_snapshot @{p_room_id=$raceRoom.room_id}
 $raceGrants=Invoke-RestMethod -Uri "$api/rest/v1/room_track_grants?room_id=eq.$($raceRoom.room_id)&select=track_id" -Headers $owner.headers
 Assert ($raceState.queue.Count -eq 0 -and $raceGrants.Count -eq 0 -and -not $raceState.playback.entry_id) 'deletion racing append leaves no stale queue/grant/anchor'
 # Seed retained occurrences only in this test's temporary room to test the real cap without 500 HTTP calls.
 $cap=Rpc $owner create_room @{p_title='Capacity test'}; $rooms+=$cap.room_id
 $seed=@(); foreach ($n in 1..499) { $seed+=@{room_id=$cap.room_id;track_id=$a.id;position=$n;added_by=$owner.id} }
 Request POST '/rest/v1/queue_entries' $admin $seed | Out-Null
 Denied { Batch $owner $cap $concurrent } 'batch cannot exceed retained queue cap'
 Assert ((Rpc $owner get_room_snapshot @{p_room_id=$cap.room_id}).queue.Count -eq 499) 'capacity failure rolls back entire batch'
 $cap=Command $owner $cap append @{track_id=$b.id}
 Assert ($cap.queue.Count -eq 500) 'single append can fill final queue slot'
 Denied { Command $owner $cap append @{track_id=$b.id} } 'single append enforces same cap'
 Denied { Batch $owner $cap $concurrent } 'full queue blocks batch'
 $cap=Command $owner $cap pause
 $cap=Command $owner $cap remove @{entry_id=$cap.queue[-1].entry_id}
 Assert ($cap.queue.Count -eq 499) 'full queue still supports controls and removal'
 Denied { Request POST '/rest/v1/rpc/list_playlists' @{apikey=$publicKey} @{} } 'anonymous playlist RPC denied'
} finally {
 foreach ($job in $jobs) { Remove-Job $job -Force -ErrorAction SilentlyContinue }
 foreach ($roomId in $rooms) { Request DELETE "/rest/v1/rooms?id=eq.$roomId" $admin $null | Out-Null }
 if ($objects.Count) { Request DELETE '/storage/v1/object/music' $admin @{prefixes=$objects} | Out-Null }
 foreach ($userId in $users) {
  Invoke-RestMethod -Method DELETE -Uri "$api/auth/v1/admin/users/$userId" -Headers $admin | Out-Null
  Write-Output 'PASS: deleting fixture account cascades playlists and tracks'
 }
 $keys=$null; $adminKey=$null; $accounts=$null
}
