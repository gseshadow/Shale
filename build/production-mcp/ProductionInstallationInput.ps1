# Local read-only verifier input guards. No SQL/Azure access or URL output.
Set-StrictMode -Version Latest
function Assert-FixedProductionJdbcTarget([string]$Url){
 if([string]::IsNullOrWhiteSpace($Url) -or $Url.ToCharArray().Where({[char]::IsControl($_)}).Count -gt 0){throw 'FIXED_PRODUCTION_DATABASE_REQUIRED'}
 $parts=$Url.Trim().Split(';')
 if($parts[0].Trim() -inotmatch '^jdbc:sqlserver://shale\.database\.windows\.net(?::1433)?$'){throw 'FIXED_PRODUCTION_DATABASE_REQUIRED'}
 $databases=[Collections.Generic.List[string]]::new()
 foreach($part in @($parts|Select-Object -Skip 1)){
  if([string]::IsNullOrWhiteSpace($part)){continue}
  $split=$part.IndexOf('=');if($split -lt 1){throw 'FIXED_PRODUCTION_DATABASE_REQUIRED'}
  $key=$part.Substring(0,$split).Trim()
  if($key -iin @('database','databaseName')){$databases.Add($part.Substring($split+1).Trim())}
 }
 if($databases.Count -ne 1 -or $databases[0] -ine 'Shale'){throw 'FIXED_PRODUCTION_DATABASE_REQUIRED'}
}
function Get-FirstNonblankSettingKey($Settings,[string[]]$Keys){
 foreach($key in $Keys){if($Settings.ContainsKey($key) -and -not [string]::IsNullOrWhiteSpace([string]$Settings[$key])){return $key}}
 throw 'CONFIGURED_SERVICE_CREDENTIAL_REQUIRED'
}
