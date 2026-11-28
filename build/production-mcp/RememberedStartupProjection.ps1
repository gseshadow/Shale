# Definitions only. Returns safe startup counts/offsets, never log lines.
function Invoke-RememberedScm([string]$Command){
 $r=Invoke-PrivateConfigurationApi 'POST' ($script:scm+'/api/command') @{command=$Command;dir='/home/site/wwwroot'}
 if($r['ExitCode'] -ne 0 -or ([string]$r['Output']).Length -gt 8192){throw 'SCM_PROJECTION_FAILED'}
 return [string]$r['Output']
}
function Get-RememberedWorker($Offsets,[switch]$CaptureOnly){
 $encoded=[Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes(($Offsets|ConvertTo-Json -Compress)))
 $capture=if($CaptureOnly){'True'}else{'False'}
 $code="import glob,json,os,base64,hashlib; capture="+$capture+"; old=json.loads(base64.b64decode('"+$encoded+"')); names=sorted(glob.glob('/home/LogFiles/Application/spring.*.log')+glob.glob('/home/LogFiles/*_docker.log')+glob.glob('/home/LogFiles/StartupLogs/*_success.log')+glob.glob('/home/LogFiles/StartupLogs/*_failure.log'),key=os.path.getmtime)[-8:]; fs=[open(p,'rb') for p in names]; heads={os.path.basename(f.name):f.read(4096) for f in fs}; meta={os.path.basename(f.name):{'Size':os.fstat(f.fileno()).st_size,'Prefix':hashlib.sha256(heads[os.path.basename(f.name)]).hexdigest()} for f in fs}; [f.seek(meta[os.path.basename(f.name)]['Size'] if capture else (old.get(os.path.basename(f.name),{}).get('Size',0) if old.get(os.path.basename(f.name),{}).get('Size',0)<=meta[os.path.basename(f.name)]['Size'] and old.get(os.path.basename(f.name),{}).get('Prefix')==hashlib.sha256(heads[os.path.basename(f.name)][:min(old.get(os.path.basename(f.name),{}).get('Size',0),4096)]).hexdigest() else 0)) for f in fs]; ts=[f.read(2097152).decode('utf-8','replace') for f in fs]; [f.close() for f in fs]; print(json.dumps({'Offsets':meta,'Started':sum('Started ShaleServerApplication' in t for t in ts),'Ready':sum('AI_CASE_SQL_READINESS ready' in t for t in ts),'Disabled':sum('AI_CASE_SQL_READINESS disabled' in t for t in ts),'Fatal':sum('Application run failed' in t for t in ts)}))"

 return (Invoke-RememberedScm ('python3 -c "'+$code+'"'))|ConvertFrom-Json -AsHashtable
}
