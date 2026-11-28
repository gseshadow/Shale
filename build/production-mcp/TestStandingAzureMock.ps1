# Test-only transport. No HTTP client or Azure command is called.
function Invoke-PrivateConfigurationApi([string]$Method,[string]$Uri,$Body=$null){
 [IO.File]::WriteAllText((Join-Path $PSScriptRoot 'mock-read-called.marker'),'called')
 if($Method -ceq 'PUT'){
  [IO.File]::WriteAllText((Join-Path $PSScriptRoot 'mock-put-called.marker'),'called')
  $Body.properties|ConvertTo-Json|Set-Content -LiteralPath (Join-Path $PSScriptRoot 'live.json');return @{}
 }
 if($Uri -like '*/config/web?*'){return @{properties=@{appCommandLine='java -jar /home/site/wwwroot/synthetic.jar'}}}
 return @{properties=(Get-Content -Raw -LiteralPath (Join-Path $PSScriptRoot 'live.json')|ConvertFrom-Json -AsHashtable)}
}
