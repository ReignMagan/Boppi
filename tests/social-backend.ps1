param([string]$ProjectRef='syvafvejvzyomswdqetc')
$ErrorActionPreference='Stop'
$api="https://$ProjectRef.supabase.co"
$keys=& "$PSScriptRoot/../.tools/supabase.exe" projects api-keys --project-ref $ProjectRef --output json | ConvertFrom-Json
if ($LASTEXITCODE -ne 0) { throw 'Could not read test credentials' }
$publicKey=($keys | Where-Object name -eq anon).api_key
$adminKey=($keys | Where-Object name -eq service_role).api_key
if (-not $publicKey -or -not $adminKey) { throw 'Missing test credentials' }
$admin=@{apikey=$publicKey;Authorization="Bearer $adminKey"}
$users=@(); $objects=@(); $jobs=@()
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
try {
 $accounts=@()
 foreach ($n in 1..11) {
  $email="boppi-social-$([guid]::NewGuid().ToString('N'))@example.com"; $password=[guid]::NewGuid().ToString('N')+'aA7!'
  $u=Request POST '/auth/v1/admin/users' $admin @{email=$email;password=$password;email_confirm=$true}; $users+=$u.id
  $session=Request POST '/auth/v1/token?grant_type=password' @{apikey=$publicKey} @{email=$email;password=$password}
  $accounts+=@{id=$u.id;headers=@{apikey=$publicKey;Authorization="Bearer $($session.access_token)"}}
 }
 $owner=$accounts[0]; $friend=$accounts[1]; $outsider=$accounts[10]
 $id=[guid]::NewGuid().ToString()
 $track=Rpc $owner reserve_upload @{p_id=$id;p_title='Temporary social fixture';p_artist='Test';p_duration_ms=10000;p_size_bytes=4}
 $objects+=$track.object_path
 Invoke-RestMethod -Method POST -Uri "$api/storage/v1/object/music/$($track.object_path)" -Headers $owner.headers -ContentType 'audio/mpeg' -Body ([byte[]](1,2,3,4)) | Out-Null
 Rpc $owner finalize_upload @{p_id=$id} | Out-Null
 $private=Invoke-RestMethod -Uri "$api/rest/v1/tracks?id=eq.$id&select=id" -Headers $friend.headers
 Assert ($private.Count -eq 0) 'private track hidden'
 $invite=Rpc $owner create_invitation @{p_scope='library';p_scope_id=$track.library_id}
 $oldToken=$invite.token
 $invite=Rpc $owner create_invitation @{p_scope='library';p_scope_id=$track.library_id}
 Denied { Rpc $friend join_library @{p_token=$oldToken} } 'rotated library token rejected'
 Rpc $friend join_library @{p_token=$invite.token} | Out-Null
 $shared=Invoke-RestMethod -Uri "$api/rest/v1/tracks?id=eq.$id&select=id,owner_id,library_id" -Headers $friend.headers
 Assert ($shared.Count -eq 1 -and $shared[0].owner_id -eq $owner.id) 'shared track includes ownership metadata'
 Request POST "/storage/v1/object/sign/music/$($track.object_path)" $friend.headers @{expiresIn=300} | Out-Null
 Denied { Request PATCH "/rest/v1/tracks?id=eq.$id" $friend.headers @{title='No'} } 'listener cannot edit track'
 $foreignDelete=Rpc $friend begin_track_deletion @{p_id=$id}
 Assert ($foreignDelete.deleted -and -not $foreignDelete.object_path) 'foreign deletion does not reveal track'
 $room=Rpc $owner create_room @{p_title='Temporary room'}
 $roomInvite=Rpc $owner create_invitation @{p_scope='room';p_scope_id=$room.room_id}
 $state=Rpc $friend join_room @{p_token=$roomInvite.token}
 Denied { Command $friend $state append @{track_id=$id} } 'listener cannot re-share owned-by-another track'
 Denied { Rpc $outsider get_room_snapshot @{p_room_id=$room.room_id} } 'unrelated snapshot blocked'
 Denied { Request POST '/rest/v1/room_members' $outsider.headers @{room_id=$room.room_id;user_id=$outsider.id} } 'direct membership writes blocked'
 $state=Command $owner $state append @{track_id=$id}; $first=$state.queue[0].entry_id
 $request=[guid]::NewGuid().ToString(); $old=$state
 $state=Command $owner $state append @{track_id=$id} $request
 $retry=Command $owner $old append @{track_id=$id} $request
 Assert ($retry.deduplicated -and $retry.queue.Count -eq 2) 'accepted request retry deduplicates before revision check'
 Assert ($state.queue[0].entry_id -ne $state.queue[1].entry_id) 'duplicate tracks retain distinct entry IDs'
 $stale=Command $friend $old pause
 Assert ($stale.conflict -and $stale.revision -eq $state.revision) 'stale revision returns fresh snapshot'
 $second=$state.queue[1].entry_id
 Denied { Command $friend $state reorder @{entry_ids=@($first,$second)} } 'reorder rejects current entry'
 $state=Command $friend $state play
 $state=Command $friend $state seek @{position_ms=4000}
 $state=Command $friend $state previous
 Assert ($state.playback.entry_id -eq $first -and $state.playback.position_ms -eq 0) 'previous restarts after three seconds'
 Denied { Command $friend $state advance @{entry_id=$first} } 'premature automatic advance rejected'
 $state=Command $friend $state remove @{entry_id=$first}
 Assert ($state.playback.entry_id -eq $second) 'removing current advances atomically'
 # Independent HTTP requests race against the same revision; exactly one may commit.
 foreach ($action in @('pause','next')) {
  $body=@{p_room_id=$state.room_id;p_request_id=[guid]::NewGuid().ToString();p_expected_revision=$state.revision;p_action=$action;p_payload=@{}} | ConvertTo-Json -Depth 5 -Compress
  $jobs+=Start-Job -ArgumentList $api,$friend.headers,$body -ScriptBlock {param($url,$headers,$body) Invoke-RestMethod -Method POST -Uri "$url/rest/v1/rpc/apply_room_command" -Headers $headers -ContentType 'application/json' -Body $body}
 }
 $results=@($jobs | Wait-Job | Receive-Job)
 Assert (@($results | Where-Object conflict -eq $true).Count -eq 1) 'simultaneous commands accept one revision'
 $state=Rpc $owner get_room_snapshot @{p_room_id=$room.room_id}
 $state=Command $owner $state next
 Assert (-not $state.playback.playing -and $state.playback.position_ms -eq 10000) 'queue end pauses at final duration'
 Rpc $owner revoke_library_member @{p_library_id=$track.library_id;p_user_id=$friend.id} | Out-Null
 Request POST "/storage/v1/object/sign/music/$($track.object_path)" $friend.headers @{expiresIn=300} | Out-Null
 Assert $true 'room grant survives library revocation'
 $hiddenLibrary=Invoke-RestMethod -Uri "$api/rest/v1/libraries?id=eq.$($track.library_id)&select=id" -Headers $friend.headers
 Assert ($hiddenLibrary.Count -eq 0) 'room membership never grants library access'
 $state=Rpc $owner unshare_track_from_room @{p_room_id=$room.room_id;p_track_id=$id}
 Assert ($state.queue.Count -eq 0) 'owner unshare removes every occurrence'
 Denied { Request POST "/storage/v1/object/sign/music/$($track.object_path)" $friend.headers @{expiresIn=300} } 'unshare revokes room audio'
 $state=Command $owner $state append @{track_id=$id}
 # Fill this temporary room to ten, then reject the eleventh identity.
 foreach ($a in $accounts[2..9]) { Rpc $a join_room @{p_token=$roomInvite.token} | Out-Null }
 Denied { Rpc $outsider join_room @{p_token=$roomInvite.token} } 'room capacity is ten'
 Rpc $owner begin_track_deletion @{p_id=$id} | Out-Null
 $state=Rpc $friend get_room_snapshot @{p_room_id=$room.room_id}
 Assert ($state.queue.Count -eq 0 -and -not $state.playback.playing -and -not $state.playback.entry_id) 'deletion clears current queue and playback'
 Denied { Request POST "/storage/v1/object/sign/music/$($track.object_path)" $friend.headers @{expiresIn=300} } 'deletion revokes room audio'
 Denied { Rpc $owner finalize_track_deletion @{p_id=$id} } 'quota cannot release before object removal'
 Request DELETE '/storage/v1/object/music' $owner.headers @{prefixes=@($track.object_path)} | Out-Null
 $done=Rpc $owner finalize_track_deletion @{p_id=$id}
 Assert $done.deleted 'storage removal allows deletion finalization'
 Rpc $owner finalize_track_deletion @{p_id=$id} | Out-Null
 Assert $true 'deletion finalization retry is safe'
 $pendingId=[guid]::NewGuid().ToString()
 $pending=Rpc $owner reserve_upload @{p_id=$pendingId;p_title='Cancel fixture';p_artist='Test';p_duration_ms=1000;p_size_bytes=4}
 $objects+=$pending.object_path
 Invoke-RestMethod -Method POST -Uri "$api/storage/v1/object/music/$($pending.object_path)" -Headers $owner.headers -ContentType 'audio/mpeg' -Body ([byte[]](1,2,3,4)) | Out-Null
 $cancel=Rpc $owner cancel_upload @{p_id=$pendingId}
 Assert ($cancel.status -eq 'deleting') 'pending cancel requires explicit finalization'
 Denied { Rpc $owner finalize_upload @{p_id=$pendingId} } 'cancelled upload cannot become ready'
 Denied { Rpc $owner finalize_track_deletion @{p_id=$pendingId} } 'cancel retains quota while object exists'
 Request DELETE '/storage/v1/object/music' $owner.headers @{prefixes=@($pending.object_path)} | Out-Null
 Rpc $owner finalize_track_deletion @{p_id=$pendingId} | Out-Null
 Rpc $friend leave_room @{p_room_id=$room.room_id} | Out-Null
 Denied { Rpc $friend get_room_snapshot @{p_room_id=$room.room_id} } 'leaving blocks snapshot'
 Rpc $owner close_room @{p_room_id=$room.room_id} | Out-Null
 $closed=Rpc $accounts[2] get_room_snapshot @{p_room_id=$room.room_id}
 Assert ($closed.closed -and -not $closed.playback.playing) 'remaining member observes closed room'
 Denied { Command $accounts[2] $closed play } 'closed room rejects controls'
 Denied { Rpc $friend join_room @{p_token=$roomInvite.token} } 'closed room invitation invalidated'
 # Expire a token only on the temporary owner's own library.
 $expiry=Rpc $owner create_invitation @{p_scope='library';p_scope_id=$track.library_id}
 Request PATCH "/rest/v1/invitations?scope=eq.library&scope_id=eq.$($track.library_id)" $admin @{expires_at='2000-01-01T00:00:00Z'} | Out-Null
 Denied { Rpc $outsider join_library @{p_token=$expiry.token} } 'expired invitation rejected'
 Denied { Request POST '/rest/v1/rpc/create_room' @{apikey=$publicKey} @{p_title='No'} } 'anonymous RPC blocked'
} finally {
 foreach ($job in $jobs) { Remove-Job $job -Force -ErrorAction SilentlyContinue }
 if ($objects.Count) { Request DELETE '/storage/v1/object/music' $admin @{prefixes=$objects} | Out-Null }
 foreach ($userId in $users) { Invoke-RestMethod -Method DELETE -Uri "$api/auth/v1/admin/users/$userId" -Headers $admin | Out-Null }
 $keys=$null; $adminKey=$null; $accounts=$null
}
