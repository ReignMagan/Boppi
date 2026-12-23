$ErrorActionPreference = 'Stop'
$projectRef = 'syvafvejvzyomswdqetc'
$api = "https://$projectRef.supabase.co"
$keys = & "$PSScriptRoot/../../.tools/supabase.exe" projects api-keys --project-ref $projectRef --output json | ConvertFrom-Json
if ($LASTEXITCODE -ne 0) { throw 'Could not read test credentials' }
$publicKey = ($keys | Where-Object name -eq 'anon').api_key
$adminKey = ($keys | Where-Object name -eq 'service_role').api_key
if (-not $publicKey -or -not $adminKey) { throw 'Missing test credentials' }
$admin = @{ apikey=$publicKey; Authorization="Bearer $adminKey" }
$users = @()
$objects = @()
function Request($method, $path, $headers, $body) {
    Invoke-RestMethod -Method $method -Uri "$api$path" -Headers $headers -ContentType 'application/json' -Body ($body | ConvertTo-Json -Depth 6)
}
function MustDeny($action, $label) {
    $denied = $false
    try { & $action | Out-Null } catch { $denied = $true }
    if (-not $denied) { throw "Permission check failed: $label" }
    Write-Output "PASS: $label"
}
try {
    $accounts = @()
    foreach ($number in 1..2) {
        $email = "boppi-check-$([guid]::NewGuid().ToString('N'))@example.com"
        $password = [guid]::NewGuid().ToString('N') + 'aA7!'
        $user = Request POST '/auth/v1/admin/users' $admin @{email=$email;password=$password;email_confirm=$true}
        $users += $user.id
        $session = Request POST '/auth/v1/token?grant_type=password' @{apikey=$publicKey} @{email=$email;password=$password}
        $accounts += @{id=$user.id;headers=@{apikey=$publicKey;Authorization="Bearer $($session.access_token)"}}
    }
    $owner=$accounts[0]; $stranger=$accounts[1]
    $id=[guid]::NewGuid().ToString()
    $reservation=@{p_id=$id;p_title='Permission test';p_artist='Temporary';p_duration_ms=1000;p_size_bytes=4}
    $row=Request POST '/rest/v1/rpc/reserve_upload' $owner.headers $reservation
    $retry=Request POST '/rest/v1/rpc/reserve_upload' $owner.headers $reservation
    if ($row.id -ne $retry.id) { throw 'Reservation retry duplicated a track' }
    Write-Output 'PASS: reservation retry is idempotent'
    $foreign=Invoke-RestMethod -Uri "$api/rest/v1/tracks?select=id" -Headers $stranger.headers
    if ($foreign.Count -ne 0) { throw 'Private tracks leaked' }
    Write-Output 'PASS: another account cannot list private tracks'
    MustDeny { Request POST '/rest/v1/rpc/finalize_upload' $stranger.headers @{p_id=$id} } 'another account cannot finalize uploads'
    MustDeny { Request POST '/rest/v1/rpc/finalize_upload' $owner.headers @{p_id=$id} } 'missing objects cannot become ready'
    MustDeny { Request POST '/rest/v1/rpc/reserve_upload' @{apikey=$publicKey} $reservation } 'anonymous reservations are blocked'
    MustDeny { Request POST '/rest/v1/tracks' $owner.headers @{id=[guid]::NewGuid().ToString()} } 'direct track writes are blocked'
    MustDeny { Request POST '/rest/v1/rpc/reserve_upload' $owner.headers @{
        p_id=[guid]::NewGuid().ToString();p_title='Oversized';p_artist='Test';p_duration_ms=1000;p_size_bytes=20971521
    } } 'files larger than 20 MiB are rejected'
    $path=$row.object_path
    MustDeny {
        Invoke-RestMethod -Method POST -Uri "$api/storage/v1/object/music/$path" -Headers $stranger.headers -ContentType 'audio/mpeg' -Body ([byte[]](1,2,3,4))
    } 'another account cannot upload to the owner reservation'
    Invoke-RestMethod -Method POST -Uri "$api/storage/v1/object/music/$path" -Headers $owner.headers -ContentType 'audio/mpeg' -Body ([byte[]](1,2,3,4)) | Out-Null
    $objects += $path
    Request POST '/rest/v1/rpc/finalize_upload' $owner.headers @{p_id=$id} | Out-Null
    $ready=Invoke-RestMethod -Uri "$api/rest/v1/tracks?id=eq.$id&status=eq.ready&select=id" -Headers $owner.headers
    if ($ready.Count -ne 1) { throw 'Upload was not finalized' }
    Write-Output 'PASS: declared size and content-type matching object can be finalized'
    MustDeny { Request POST "/storage/v1/object/sign/music/$path" $stranger.headers @{expiresIn=300} } 'another account cannot obtain a playback URL'
    for ($i=0; $i -lt 4; $i++) {
        Request POST '/rest/v1/rpc/reserve_upload' $owner.headers @{
            p_id=[guid]::NewGuid().ToString();p_title='Quota test';p_artist='Temporary';p_duration_ms=1000;p_size_bytes=20971520
        } | Out-Null
    }
    MustDeny { Request POST '/rest/v1/rpc/reserve_upload' $owner.headers @{
        p_id=[guid]::NewGuid().ToString();p_title='Quota overflow';p_artist='Temporary';p_duration_ms=1000;p_size_bytes=20971520
    } } 'pending reservations count toward the 100 MiB allowance'
} finally {
    if ($objects.Count -gt 0) { Request DELETE '/storage/v1/object/music' $admin @{prefixes=$objects} | Out-Null }
    foreach ($userId in $users) { Invoke-RestMethod -Method DELETE -Uri "$api/auth/v1/admin/users/$userId" -Headers $admin | Out-Null }
    $adminKey=$null; $keys=$null; $accounts=$null
}
