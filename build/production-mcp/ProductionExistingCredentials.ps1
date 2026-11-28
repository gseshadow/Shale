# Existing original credentials only. Import never prompts, connects, rotates or generates passwords.
Set-StrictMode -Version Latest
function Assert-OriginalCredentialShape($Expected,$Records){
 $roles=@('AiCaseDataRuntime','AiCaseDataCatalogVerifier','AiIntegrationBootstrap')
 if(@($Expected).Count -ne 3 -or @($Records).Count -ne 3 -or @($Expected.Role|Select-Object -Unique).Count -ne 3 -or @($Expected.User|Select-Object -Unique).Count -ne 3){throw 'ORIGINAL_THREE_REQUIRED'}
 $seen=[Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
 foreach($e in $Expected){
  if($e.Role -cnotin $roles -or $e.User -cnotmatch '^[A-Za-z0-9_]{1,128}$'){throw 'ORIGINAL_IDENTITY_SCOPE_REFUSED'}
  $r=@($Records|Where-Object {$_.User -ceq $e.User -and $_.Role -ceq $e.Role})
  if($r.Count -ne 1 -or [string]::IsNullOrEmpty($r[0].Secret) -or $r[0].Secret.Length -gt 128){throw 'ORIGINAL_SECRET_SHAPE_REFUSED'}
  if(-not $seen.Add($r[0].Secret)){throw 'ORIGINAL_PASSWORDS_NOT_INDEPENDENT'}
 }
}
function Read-OriginalCredentialStore([string]$Path,[string]$Binding,$Expected){
 $envelope=Get-Content -LiteralPath $Path -Raw|ConvertFrom-Json
 if(-not $IsWindows -or $envelope.Version -ne 1 -or $envelope.Kind -cne 'ORIGINAL_SERVICE_CREDENTIALS_V1' -or $envelope.Mode -cne 'DPAPI-CurrentUser' -or $envelope.Target -cne 'shale.database.windows.net/Shale' -or $envelope.Count -ne 3 -or $envelope.Binding -cne $Binding){throw 'ORIGINAL_STORE_BINDING_REFUSED'}
 $plain=$null
 try{
  $plain=[Security.Cryptography.ProtectedData]::Unprotect([Convert]::FromBase64String($envelope.Ciphertext),[Text.Encoding]::UTF8.GetBytes($Binding),[Security.Cryptography.DataProtectionScope]::CurrentUser)
  $records=@([Text.Encoding]::UTF8.GetString($plain)|ConvertFrom-Json)
  Assert-OriginalCredentialShape $Expected $records
  return $records
 } finally {if($plain){[Security.Cryptography.CryptographicOperations]::ZeroMemory($plain)}}
}
function Save-OriginalCredentialStore([string]$Path,[string]$Binding,$Expected,$Records){
 Assert-OriginalCredentialShape $Expected $Records
 if(-not $IsWindows){throw 'WINDOWS_PROTECTED_STORAGE_REQUIRED'}
 if(Test-Path -LiteralPath $Path){throw 'ORIGINAL_STORE_EXISTS_NO_OVERWRITE'}
 $plain=[Text.Encoding]::UTF8.GetBytes(($Records|Select-Object User,Role,Secret|ConvertTo-Json -Compress))
 try{
  $cipher=[Security.Cryptography.ProtectedData]::Protect($plain,[Text.Encoding]::UTF8.GetBytes($Binding),[Security.Cryptography.DataProtectionScope]::CurrentUser)
  $envelope=@{Version=1;Kind='ORIGINAL_SERVICE_CREDENTIALS_V1';Mode='DPAPI-CurrentUser';Target='shale.database.windows.net/Shale';Binding=$Binding;Count=3;Ciphertext=[Convert]::ToBase64String($cipher)}
  $bytes=[Text.Encoding]::UTF8.GetBytes(($envelope|ConvertTo-Json -Compress))
  $stream=[IO.FileStream]::new($Path,[IO.FileMode]::CreateNew,[IO.FileAccess]::Write,[IO.FileShare]::None,4096,[IO.FileOptions]::WriteThrough)
  try{$stream.Write($bytes,0,$bytes.Length);$stream.Flush($true)}finally{$stream.Dispose()}
 }finally{[Security.Cryptography.CryptographicOperations]::ZeroMemory($plain)}
 $verified=@(Read-OriginalCredentialStore $Path $Binding $Expected)
 foreach($r in $Records){$v=@($verified|Where-Object {$_.User -ceq $r.User -and $_.Role -ceq $r.Role});if($v.Count -ne 1 -or $v[0].Secret -cne $r.Secret){throw 'ORIGINAL_STORE_ROUNDTRIP_FAILED'}}
 $verified=$null
 return @{Count=3;Mode='DPAPI-CurrentUser';CipherSHA256=(Get-FileHash -LiteralPath $Path).Hash;RoundtripVerified=$true}
}
