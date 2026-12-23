#Requires -RunAsAdministrator
[CmdletBinding()]param([switch]$ApproveInstanceChangeAndRestart)
$ErrorActionPreference='Stop'
if(!$ApproveInstanceChangeAndRestart){throw 'Explicit restart approval required'}
$key='HKLM:\SOFTWARE\Microsoft\Microsoft SQL Server\MSSQL16.SQLEXPRESS\MSSQLServer'
$tcp="$key\SuperSocketNetLib\Tcp"
$service='MSSQL$SQLEXPRESS'
$ips=@(Get-ChildItem $tcp | Where-Object PSChildName -Match '^IP\d+$')
$loop=@($ips | Where-Object {($_ | Get-ItemProperty).IpAddress -eq '127.0.0.1'})
if($loop.Count -ne 1 -or (Get-ItemProperty $tcp).Enabled -ne 0 -or (Get-ItemProperty $key).LoginMode -ne 1){throw 'Unexpected instance settings. Inspect before changing.'}
if(Get-NetTCPConnection -State Listen | Where-Object LocalPort -eq 51433){throw 'Port 51433 busy'}
Set-ItemProperty $tcp ListenOnAllIPs 0
foreach($ip in $ips){Set-ItemProperty -LiteralPath $ip.PSPath -Name Enabled -Value 0}
Set-ItemProperty -LiteralPath $loop[0].PSPath -Name TcpDynamicPorts -Value ''
Set-ItemProperty -LiteralPath $loop[0].PSPath -Name TcpPort -Value '51433'
Set-ItemProperty -LiteralPath $loop[0].PSPath -Name Enabled -Value 1
Set-ItemProperty $key LoginMode 2
Set-ItemProperty $tcp Enabled 1
Restart-Service -Name $service
Start-Sleep -Seconds 4
$pidSql=(Get-CimInstance Win32_Service -Filter "Name='MSSQL`$SQLEXPRESS'").ProcessId
$listeners=@(Get-NetTCPConnection -State Listen -OwningProcess $pidSql)
if($listeners.Count -ne 1 -or $listeners[0].LocalAddress -ne '127.0.0.1' -or $listeners[0].LocalPort -ne 51433){throw 'Check SQL Express listeners'}
