$ErrorActionPreference='Stop'
. (Join-Path $PSScriptRoot 'ProductionInstallationInput.ps1')
$accepted=@(
 'jdbc:sqlserver://shale.database.windows.net;databaseName=Shale',
 'jdbc:sqlserver://shale.database.windows.net:1433; database = Shale ; encrypt=true;trustServerCertificate=false;',
 'jdbc:sqlserver://SHALE.database.windows.net:1433; databaseName = Shale;',
 'jdbc:sqlserver://shale.database.windows.net;database=Shale;applicationName=OfflineCheck')
foreach($url in $accepted){Assert-FixedProductionJdbcTarget $url}
$rejected=@(
 'jdbc:sqlserver://shale.database.windows.net;database=ShaleMcpAcceptance',
 'jdbc:sqlserver://other.database.windows.net;database=Shale',
 'jdbc:sqlserver://shale.database.windows.net.attacker.invalid;database=Shale',
 'jdbc:sqlserver://shale.database.windows.net:1444;database=Shale',
 'jdbc:sqlserver://shale.database.windows.net;database=Shale;databaseName=Other',
 'jdbc:sqlserver://shale.database.windows.net;database=Shale;databaseName=Shale',
 'jdbc:sqlserver://shale.database.windows.net;encrypt=true',
 'jdbc:sqlserver://shale.database.windows.net;database=ShaleExtra',
 'jdbc:sqlserver://shale.database.windows.net;database={Shale}',
 "jdbc:sqlserver://shale.database.windows.net;database=Shale`n",
 'jdbc:sqlserver://user:password@shale.database.windows.net;database=Shale',
 'jdbc:sqlserver://shale.database.windows.net;database=Other;password=OFFLINE_PRIVATE_SENTINEL')
foreach($url in $rejected){$ok=$false;try{Assert-FixedProductionJdbcTarget $url}catch{if($_.Exception.Message -cne 'FIXED_PRODUCTION_DATABASE_REQUIRED' -or $_.Exception.Message.Contains('OFFLINE_PRIVATE_SENTINEL')){throw};$ok=$true};if(-not $ok){throw 'UNSAFE_TARGET_ACCEPTED'}}
if((Get-FirstNonblankSettingKey @{primary=' ';alias='value'} @('primary','alias')) -cne 'alias'){throw 'BLANK_PRIMARY_DID_NOT_FALL_BACK'}
if((Get-FirstNonblankSettingKey @{primary='value';alias='other'} @('primary','alias')) -cne 'primary'){throw 'PRIMARY_PRECEDENCE_CHANGED'}
if((Get-FirstNonblankSettingKey @{alias='value'} @('primary','alias')) -cne 'alias'){throw 'MISSING_PRIMARY_DID_NOT_FALL_BACK'}
$ok=$false;try{Get-FirstNonblankSettingKey @{primary=' '} @('primary','alias')|Out-Null}catch{if($_.Exception.Message -cne 'CONFIGURED_SERVICE_CREDENTIAL_REQUIRED'){throw};$ok=$true};if(-not $ok){throw 'EMPTY_SETTINGS_ACCEPTED'}
$prefix='ORDINARY'
if((Get-FirstNonblankSettingKey @{ORDINARY_DB_URL=' ';ORDINARY_JDBC_URL='value'} @(($prefix+'_DB_URL'),($prefix+'_JDBC_URL'))) -cne 'ORDINARY_JDBC_URL'){throw 'COMPUTED_ALIAS_FALLBACK_FAILED'}
@{Status='PASS';AcceptedProductionFormats=$accepted.Count;RejectedUnsafeOrAmbiguousTargets=$rejected.Count;AliasPrecedenceChecks=5;AzureCalls=0;SqlConnections=0;ConnectionValuesInErrors=$false}|ConvertTo-Json
