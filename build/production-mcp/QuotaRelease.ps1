# PR #2028 profile for Start-DisconnectRelease.ps1. Import defines functions only.
function Get-QuotaReleasePins {
    @{
        Source='05a4548064922ba55d4acce409e2985435b37a02'
        Candidate='CC26D19F2F119AE004CD67B7F0A19AA2D90B1EE2A494D90E2FB463C605789611'
        Original='1E1F4CE4DC1D27A62D9DE6B19E38C7BD4E59192E28579DBAED1A963B189AA626'
        Inspect='6398A5B1FA8935259AB55DD1F3566178410E165AB976B2DE0D3B79C06334658B'
        Migrate='2FA6D4B1DF4CA65A3FD305265681E654969E9FFCD084EF77760BCB44A5A17A8D'
        Restore='00C665AE8F84ADE5A8542BD1F805A460489A5B2F3C6DED171FE9A4740EA30D7C'
        Controls='B0ABD508846C22BCE68D736B453CC1E12D69A4DF55C21867D37902525AD1298D'
    }
}

function Get-QuotaReleaseOperations {
    [ordered]@{
        Upload=@('ON','Original','BASELINE',$true,'')
        Promote=@('ON','Original','BASELINE',$true,'Upload')
        AppOff=@('ON','Original','BASELINE',$true,'Promote')
        SqlOff=@('OFF','Original','BASELINE',$true,'AppOff')
        Switch=@('OFF','Original','BASELINE',$false,'SqlOff')
        AttestBaseline=@('OFF','Candidate','BASELINE',$false,'Switch')
        MigrateSql=@('OFF','Candidate','BASELINE',$false,'AttestBaseline')
        AttestUpdated=@('OFF','Candidate','UPDATED',$false,'MigrateSql')
        SqlOn=@('OFF','Candidate','UPDATED',$false,'AttestUpdated')
        AppOn=@('OFF','Candidate','UPDATED',$true,'SqlOn')
        RecoverAppOff=@('ON','','',$null,'')
        RecoverSqlOff=@('OFF','','',$true,'')
        RestoreSql=@('OFF','','UPDATED',$false,'')
        AttestRestored=@('OFF','','BASELINE',$false,'')
        RestoreApi=@('OFF','Candidate','BASELINE',$false,'AttestRestored')
        RestoreSqlOn=@('OFF','Original','BASELINE',$false,'AttestRestored')
        RestoreAppOn=@('OFF','Original','BASELINE',$true,'RestoreSqlOn')
    }
}

function Read-QuotaReceipt([string]$Action,[string]$Kind) {
    $name="$Action-$Kind"
    if (-not (Has-ReleaseState $name)) { return }
    $row=Read-ReleaseState $name
    if ($row.Action -cne $Action -or $row.Kind -cne $Kind -or $row.Source -cne $journalSource -or
        ($row.ContainsKey('Tooling') -and $row.Tooling -cne $ReviewedCommit) -or
        $row.Run -cne (Split-Path $state -Leaf) -or $row.ID -cnotmatch '\A[a-f0-9]{32}\z') { throw 'QUOTA_RECEIPT_BINDING_REFUSED' }
    return $row
}

function Assert-QuotaReceiptPair([string]$Action) {
    $i=Read-QuotaReceipt $Action 'intent'
    $c=Read-QuotaReceipt $Action 'complete'
    if ($c -and (-not $i -or $c.ID -cne $i.ID)) { throw 'QUOTA_RECEIPT_PAIR_REFUSED' }
    if ($c) { return $c }
}

function Assert-QuotaStage([string]$Action,$Operations) {
    $ids=[Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
    foreach($name in $Operations.Keys) {
        $done=Assert-QuotaReceiptPair $name
        $record=Read-QuotaReceipt $name 'intent'
        if ($record -and -not $ids.Add($record.ID)) { throw 'QUOTA_DUPLICATE_INTENT_REFUSED' }
        if ($name -ceq $Action -and $record) { throw 'QUOTA_PREVIOUS_ATTEMPT_RECONCILE' }
        if ($Action -cin @('Upload','Promote','AppOff','SqlOff','Switch','AttestBaseline','MigrateSql','AttestUpdated','SqlOn','AppOn') -and
            -not $done -and $record) { throw 'QUOTA_PENDING_ATTEMPT_RECONCILE' }
    }
    $required=$Operations[$Action][4]
    if ($required -and -not (Assert-QuotaReceiptPair $required)) { throw 'QUOTA_REQUIRED_RECEIPT_MISSING' }
}

function Read-QuotaCatalog {
    Open-ReleaseSql
    Invoke-DisconnectSql $quotaInspect $credential {
        param($reader)
        $names=@('AiCimdDataAdmitV1','AiDataAdmitV1','AiExternalDataAdmitV2','AiPersistentRememberedDataAdmitV1',
            'AiRememberedDataAdmitV1','AiReserveQuotaV1')
        $rows=[Collections.Generic.List[object]]::new()
        if ($reader.FieldCount -ne 4 -or $reader.GetName(0) -cne 'Name' -or $reader.GetName(1) -cne 'ModuleState' -or
            $reader.GetName(2) -cne 'DefinitionLineEndings' -or $reader.GetName(3) -cne 'DefinitionSHA256') { throw 'QUOTA_CATALOG_RESULT_REFUSED' }
        foreach($name in $names) {
            $format=if($name -ceq 'AiReserveQuotaV1'){'CRLF'}else{'LF'}
            if (-not $reader.Read() -or $reader.IsDBNull(2) -or $reader.IsDBNull(3) -or $reader.GetString(0) -cne $name) { throw 'QUOTA_CATALOG_RESULT_REFUSED' }
            $variant=$reader.GetString(1);$sha=$reader.GetString(3)
            if ($variant -cnotin @('BASELINE','UPDATED') -or $reader.GetString(2) -cne $format -or
                $sha -cnotmatch '\A[A-F0-9]{64}\z' -or ($rows.Count -and $rows[0].Variant -cne $variant)) { throw 'QUOTA_CATALOG_DRIFT_OR_MIXED' }
            $rows.Add(@{Name=$name;Variant=$variant;Format=$format;SHA256=$sha})
        }
        if ($reader.Read() -or -not $reader.NextResult() -or $reader.FieldCount -ne 1 -or $reader.GetName(0) -cne 'DisconnectCatalogPrerequisite' -or
            -not $reader.Read() -or $reader.GetString(0) -cne 'V2_MARKERS' -or $reader.Read() -or $reader.NextResult()) { throw 'QUOTA_CATALOG_RESULT_REFUSED' }
        @{Variant=$rows[0].Variant;Fingerprints=$rows.ToArray()}
    }
}

function Get-QuotaFingerprint($Rows) {
    ($Rows | ForEach-Object { "$($_.Name)|$($_.Variant)|$($_.Format)|$($_.SHA256)" }) -join [char]10
}

function Assert-QuotaCatalog($Actual,[string]$Variant) {
    if ($Variant -and $Actual.Variant -cne $Variant) { throw 'QUOTA_CATALOG_STATE_REFUSED' }
    if ($Actual.Variant -ceq 'BASELINE') {
        if ((Read-Catalog) -cne 'V2') { throw 'QUOTA_V2_REQUIRED' }
        if ($plan -and (Get-QuotaFingerprint $Actual.Fingerprints) -cne $plan.BaselineFingerprint) {
            throw 'QUOTA_ORIGINAL_CATALOG_BYTES_REQUIRED'
        }
    }
}

function Get-QuotaInstance {
    $r=Invoke-PrivateConfigurationApi 'GET' "$arm/instances?api-version=2024-11-01"
    if ($r['value'] -isnot [array] -or $r['value'].Count -ne 1 -or $r['nextLink'] -or
        $r['value'][0]['name'] -cnotmatch '\A[A-Za-z0-9_-]{3,128}\z') { throw 'QUOTA_ONE_INSTANCE_REQUIRED' }
    $r['value'][0]['name']
}

function Read-QuotaWorker([string]$Name,[string]$Expected) {
    if ($Name -cnotmatch '\Ashale-mcp-pr202[68]-[a-f0-9]{64}\.jar\z') { throw 'QUOTA_WORKER_JAR_NAME_REQUIRED' }
    $instance=Get-QuotaInstance
    $nonce=[guid]::NewGuid().ToString('N')
    $code=[IO.File]::ReadAllText((Join-Path $PSScriptRoot 'Read-QuotaReleaseWorker.sh'))
    $code=$code.Replace('__FILE__',$Name).Replace('__NONCE__',$nonce).Replace([string][char]13,'')
    $encoded=[Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes($code))
    Write-Host "az webapp ssh -g Shale -n shale-api --subscription $subscription --instance $instance"
    Write-Host "printf '%s' '$encoded' | base64 -d | bash"
    $clock=[Diagnostics.Stopwatch]::StartNew()
    $m=[regex]::Match((Read-Host 'Paste complete SHALE_WORKER result'),'\ASHALE_WORKER ([a-f0-9]{32}) ([A-Za-z0-9_-]{3,128}) ([0-9]+:[0-9]+) ([a-f0-9]{64})\z')
    if ($clock.Elapsed.TotalMinutes -gt 10 -or -not $m.Success -or $m.Groups[1].Value -cne $nonce -or $m.Groups[2].Value -ine $instance -or
        $m.Groups[4].Value.ToUpperInvariant() -cne $Expected -or (Get-QuotaInstance) -ine $instance) { throw 'QUOTA_WORKER_PROOF_REQUIRED' }
    @{Instance=$instance;Process=$m.Groups[3].Value;SHA256=$Expected}
}

function Test-QuotaGate($Rule,[switch]$DeferServingReadback) {
    $api=Get-ReleaseApi
    if ($DeferServingReadback) {
        if ($api.App -cne $Rule[0] -or ($Rule[1] -and $api.Artifact -cne $Rule[1])) { throw 'APP_STATE_DRIFT' }
    } else {
        Assert-ReleaseApi $Rule[0] $Rule[1]
    }
    $null=Get-QuotaInstance
    $sql=Read-QuotaCatalog
    Assert-QuotaCatalog $sql $Rule[2]
    $control=Read-Controls
    if (($null -ne $Rule[3] -and $control.Enabled -ne $Rule[3]) -or $control.PolicyDigest -cne $plan.PolicyDigest) { throw 'QUOTA_CONTROL_OR_POLICY_DRIFT' }
    @{Api=$api;Sql=$sql;Control=$control}
}

function Assert-QuotaTransfer([string]$StageName) {
    $transferHash=Get-ReleaseJarHash $transfer -AllowMissing
    $candidateHash=Get-ReleaseJarHash $plan.CandidateName -AllowMissing
    if ($StageName -ceq 'Upload' -and ($transferHash -cne 'ABSENT' -or $candidateHash -cne 'ABSENT')) { throw 'QUOTA_TRANSFER_NOT_NEW' }
    if ($StageName -ceq 'Promote' -and ($transferHash -cne $plan.CandidateSHA256 -or $candidateHash -cne 'ABSENT')) { throw 'QUOTA_PROMOTION_INPUT_REFUSED' }
}

function Get-QuotaPostcondition([string]$Action,$Intent) {
    $rule=@($operations[$Action].Clone())
    switch ($Action) {
        {$_ -cin @('AppOff','RecoverAppOff')} { $rule[0]='OFF' }
        {$_ -cin @('SqlOff','RecoverSqlOff')} { $rule[3]=$false }
        'Switch' { $rule[1]='Candidate' }
        'MigrateSql' { $rule[2]='UPDATED' }
        'RestoreSql' { $rule[2]='BASELINE' }
        'RestoreApi' { $rule[1]='Original' }
        {$_ -cin @('SqlOn','RestoreSqlOn')} { $rule[3]=$true }
        {$_ -cin @('AppOn','RestoreAppOn')} { $rule[0]='ON' }
    }
    # The settings and pointer can converge before the serving JVM exits.
    $waitForWorker=$Action -cin @('Switch','RestoreApi','AppOn','RestoreAppOn','AppOff','RecoverAppOff')
    $live=Test-QuotaGate $rule -DeferServingReadback:$waitForWorker
    if ($Action -cin @('SqlOff','RecoverSqlOff','SqlOn','RestoreSqlOn')) {
        if ($live.Control.ProductVersion -ceq $Intent.Control.ProductVersion) { throw 'QUOTA_CONTROL_REVISION_NOT_ADVANCED' }
    } elseif ($live.Control.ProductVersion -cne $Intent.Control.ProductVersion) { throw 'QUOTA_CONTROL_REVISION_DRIFT' }
    if ($Action -ceq 'Upload' -and ((Get-ReleaseJarHash $transfer -AllowMissing) -cne $plan.CandidateSHA256 -or
        (Get-ReleaseJarHash $plan.CandidateName -AllowMissing) -cne 'ABSENT')) { throw 'QUOTA_UPLOAD_READBACK_REFUSED' }
    if ($Action -ceq 'Promote' -and ((Get-ReleaseJarHash $transfer -AllowMissing) -cne 'ABSENT' -or
        (Get-ReleaseJarHash $plan.CandidateName) -cne $plan.CandidateSHA256)) { throw 'QUOTA_PROMOTION_READBACK_REFUSED' }
    if ($waitForWorker) {
        $script:offOffsets=$Intent.Offsets | ConvertFrom-Json -AsHashtable
        $script:activationOffsets=$script:offOffsets
        Wait-PilotBoot ($rule[0] -ceq 'ON') -FailOnFatal -AllowWarmup
        $worker=Read-QuotaWorker $live.Api.Jar $live.Api.SHA256
        if ($worker.Instance -ceq $Intent.Worker.Instance -and $worker.Process -ceq $Intent.Worker.Process) {
            throw 'QUOTA_PRIOR_WORKER_STILL_SERVING'
        }
        $confirmed=Test-QuotaGate $rule
        if ($confirmed.Api.Jar -cne $live.Api.Jar -or $confirmed.Api.SHA256 -cne $worker.SHA256) { throw 'STARTUP_POINTER_DRIFT' }
        if ($confirmed.Control.ProductVersion -cne $Intent.Control.ProductVersion) { throw 'QUOTA_CONTROL_REVISION_DRIFT' }
        if ((Get-QuotaFingerprint $confirmed.Sql.Fingerprints) -cne (Get-QuotaFingerprint $live.Sql.Fingerprints)) {
            throw 'QUOTA_CATALOG_DRIFT_OR_MIXED'
        }
        $confirmed.Worker=$worker
        return $confirmed
    }
    return $live
}

function Invoke-QuotaOperation([string]$Action) {
    Assert-QuotaStage $Action $operations
    $isAttestation=$Action -cin @('AttestBaseline','AttestUpdated','AttestRestored')
    $before=Test-QuotaGate $operations[$Action]
    $revision=if ($Action -cin @('Upload','Promote','AppOff','SqlOff')) { $plan.OriginalVersion }
        elseif ($Action -cin @('Switch','AttestBaseline','MigrateSql','AttestUpdated','SqlOn')) {
            (Assert-QuotaReceiptPair 'SqlOff').Control.ProductVersion
        } elseif ($Action -ceq 'AppOn') { (Assert-QuotaReceiptPair 'SqlOn').Control.ProductVersion }
        elseif ($Action -ceq 'RestoreAppOn') { (Assert-QuotaReceiptPair 'RestoreSqlOn').Control.ProductVersion }
        elseif ($Action -ceq 'RecoverSqlOff') { $ObservedProductVersion }
    if (($revision -or $Action -ceq 'RecoverSqlOff') -and $revision -cne $before.Control.ProductVersion) {
        throw 'QUOTA_CONTROL_REVISION_DRIFT'
    }
    if ($Action -ceq 'RestoreSql' -and $before.Api.Artifact -cne 'Candidate') { throw 'QUOTA_CANDIDATE_REQUIRED_FOR_SQL_ROLLBACK' }
    if ($Action -ceq 'AttestRestored' -and (Read-QuotaReceipt 'RestoreSql' 'intent') -and
        -not (Assert-QuotaReceiptPair 'RestoreSql')) { throw 'QUOTA_SQL_ROLLBACK_RECONCILIATION_REQUIRED' }
    if ($Action -cin @('Upload','Promote')) { Assert-QuotaTransfer $Action }
    if ($Action -cin @('SqlOn','RestoreSqlOn')) {
        $attest=Assert-QuotaReceiptPair $(if($Action -ceq 'SqlOn'){'AttestUpdated'}else{'AttestRestored'})
        if ($attest.Control.ProductVersion -cne $before.Control.ProductVersion -or
            $attest.Control.PolicyDigest -cne $before.Control.PolicyDigest) { throw 'QUOTA_CURRENT_ATTESTATION_REQUIRED' }
    }

    $intent=@{Action=$Action; Kind='intent'; Run=(Split-Path $state -Leaf); Source=$journalSource; Tooling=$ReviewedCommit
        ID=[guid]::NewGuid().ToString('N'); Utc=[datetime]::UtcNow.ToString('o'); Control=$before.Control
        Artifact=$before.Api.Artifact; Fingerprints=$before.Sql.Fingerprints}
    if ($Action -cin @('Switch','RestoreApi','AppOn','RestoreAppOn','AppOff','RecoverAppOff','MigrateSql','RestoreSql','SqlOn','RestoreSqlOn')) {
        $intent.Worker=Read-QuotaWorker $before.Api.Jar $before.Api.SHA256
    }
    if ($Action -cin @('Switch','RestoreApi','AppOn','RestoreAppOn','AppOff','RecoverAppOff')) {
        $intent.Offsets=(Get-PilotWorker @{} -CaptureOnly).Offsets | ConvertTo-Json -Compress -Depth 5
    }
    $phrase="SHALE_PR2028_$Action"
    $clock=[Diagnostics.Stopwatch]::StartNew()
    if ((Read-Host "With the production publishing freeze in force, type $phrase to approve only $Action") -cne $phrase -or
        $clock.Elapsed.TotalMinutes -gt 15) { throw 'QUOTA_STAGE_APPROVAL_REQUIRED' }
    $again=Test-QuotaGate $operations[$Action]
    if ($again.Control.ProductVersion -cne $before.Control.ProductVersion -or $again.Api.Artifact -cne $before.Api.Artifact -or
        (Get-QuotaFingerprint $again.Sql.Fingerprints) -cne
        (Get-QuotaFingerprint $before.Sql.Fingerprints)) { throw 'QUOTA_PREWRITE_DRIFT' }
    if ($intent.ContainsKey('Worker') -and (Get-QuotaInstance) -ine $intent.Worker.Instance) { throw 'QUOTA_WORKER_INSTANCE_DRIFT' }
    if ($Action -cin @('Upload','Promote')) { Assert-QuotaTransfer $Action }
    Save-ReleaseState "$Action-intent" $intent
    $script:releaseCheck='QuotaStageOperation'
    try {
        switch ($Action) {
            'Upload' { Send-ReleaseJarTransfer $transfer }
            'Promote' { Move-ReleaseJarTransfer $transfer $plan.CandidateName 'pr2028' }
            {$_ -cin @('AppOff','RecoverAppOff','AppOn','RestoreAppOn')} {
                Assert-ReleaseApi $before.Api.App $before.Api.Artifact
                $projection=if($_ -cin @('AppOff','RecoverAppOff')){'app-off'}else{'app-on'}
                Write-PilotSettings (Read-ReleaseState $projection)
            }
            {$_ -cin @('SqlOff','RecoverSqlOff')} { $null=Read-Controls $before.Control $false }
            {$_ -cin @('SqlOn','RestoreSqlOn')} { $null=Read-Controls $before.Control $true }
            'Switch' { Set-ReleasePointer 'Original' 'Candidate' }
            'RestoreApi' { Set-ReleasePointer 'Candidate' 'Original' }
            'MigrateSql' { Invoke-DisconnectSql $quotaMigrate $credential }
            'RestoreSql' { Invoke-DisconnectSql $quotaRestore $credential }
            {$_ -cin @('AttestBaseline','AttestUpdated','AttestRestored')} {
                Invoke-QuotaReadOnlyAttestation $Action
            }
        }
        $live=Get-QuotaPostcondition $Action $intent
        Complete-QuotaOperation $intent $live
    } catch {
        if ($isAttestation) {
            $safe=Format-DisconnectReleaseFailure $Action $script:releaseCheck $_
            Save-ReleaseState "$Action-failed" @{Action=$Action;Run=$intent.Run;Source=$intent.Source;ID=$intent.ID
                Utc=[datetime]::UtcNow.ToString('o');Failure=$safe}
            throw
        }
        throw [InvalidOperationException]::new('QUOTA_OUTCOME_REQUIRES_RECONCILE_NO_RETRY',$_.Exception)
    }
}

function Complete-QuotaOperation($Intent,$Live) {
    Save-ReleaseState "$($Intent.Action)-complete" @{Action=$Intent.Action;Kind='complete';Run=$Intent.Run;Source=$Intent.Source;Tooling=$ReviewedCommit
        ID=$Intent.ID;Utc=[datetime]::UtcNow.ToString('o');Control=$Live.Control;Fingerprints=$Live.Sql.Fingerprints}
    @{Stage=$Intent.Action;Result='VERIFIED';Catalog=$Live.Sql.Variant;App=$Live.Api.App;Artifact=$Live.Api.Artifact}
}

function Get-QuotaAttestationArtifact([string]$Action) {
    if ($Action -ceq 'AttestRestored') {
        return @{Path=(Join-Path $state 'original-api.jar'); SHA256=$pins.Original}
    }
    return @{Path=(Join-Path $state 'candidate-api.jar'); SHA256=$pins.Candidate}
}

function Invoke-QuotaReadOnlyAttestation([string]$Action) {
    $jar=Get-QuotaAttestationArtifact $Action
    Assert-DisconnectReleaseHash $jar.Path $jar.SHA256
    $result=@(Invoke-TenantSettingsNativeAttestation $root $state $jar.Path $jar.SHA256 (Get-PilotSettings) -WithSettings -Stage $Action)
    if ($result.Count -ne 1 -or $result[0] -cne 'Native installation attested 19 configured SQL inputs.') {
        throw 'QUOTA_ATTESTATION_PASS_REQUIRED'
    }
    Write-Output $result[0]
}

function Test-QuotaAttestationRecovery($Intent) {
    $live=Test-QuotaGate $operations[$Intent.Action]
    $jar=Get-QuotaAttestationArtifact $Intent.Action
    Assert-DisconnectReleaseHash $jar.Path $jar.SHA256
    if ($live.Api.Artifact -cne $Intent.Artifact -or
        $live.Control.ProductVersion -cne $Intent.Control.ProductVersion -or
        $live.Control.PolicyDigest -cne $Intent.Control.PolicyDigest -or
        (Get-QuotaFingerprint $live.Sql.Fingerprints) -cne (Get-QuotaFingerprint $Intent.Fingerprints)) {
        throw 'QUOTA_ATTESTATION_INTENT_DRIFT'
    }
    return $live
}

function Invoke-QuotaAttestationRecovery($Intent) {
    $null=Test-QuotaAttestationRecovery $Intent
    $phrase="SHALE_PR2028_REATTEST_$($Intent.Action)"
    $clock=[Diagnostics.Stopwatch]::StartNew()
    if ((Read-Host "Type $phrase to approve fresh private credential use for this read-only attestation") -cne $phrase -or
        $clock.Elapsed.TotalMinutes -gt 15) { throw 'QUOTA_RECONCILE_APPROVAL_REQUIRED' }
    $null=Test-QuotaAttestationRecovery $Intent
    $attemptName="$($Intent.Action)-reattest-$([guid]::NewGuid().ToString('N'))"
    $attempt=@{Action=$Intent.Action;Run=$Intent.Run;Source=$Intent.Source;Tooling=$ReviewedCommit;ID=$Intent.ID;Utc=[datetime]::UtcNow.ToString('o')}
    Save-ReleaseState "$attemptName-started" $attempt
    try {
        $pass=Invoke-QuotaReadOnlyAttestation $Intent.Action
        $live=Test-QuotaAttestationRecovery $Intent
    } catch {
        $safe=Format-DisconnectReleaseFailure $Intent.Action $script:releaseCheck $_
        Save-ReleaseState "$attemptName-failed" ($attempt+@{Failure=$safe})
        throw
    }
    Complete-QuotaOperation $Intent $live
    Write-Output $pass
}

function Invoke-QuotaReconcile([string]$Action) {
    if ($Action -cnotin @($operations.Keys)) { throw 'QUOTA_MUTATION_ATTEMPT_REQUIRED' }
    $intent=Read-QuotaReceipt $Action 'intent'
    if (-not $intent -or (Assert-QuotaReceiptPair $Action)) { throw 'QUOTA_INCOMPLETE_INTENT_REQUIRED' }
    if ($Action -cin @('AttestBaseline','AttestUpdated','AttestRestored')) {
        Invoke-QuotaAttestationRecovery $intent
        return
    }
    $live=Get-QuotaPostcondition $Action $intent
    $phrase="SHALE_PR2028_RECONCILE_$Action"
    $clock=[Diagnostics.Stopwatch]::StartNew()
    if ((Read-Host "Type $phrase to record the independently observed outcome in local evidence") -cne $phrase -or $clock.Elapsed.TotalMinutes -gt 15) { throw 'QUOTA_RECONCILE_APPROVAL_REQUIRED' }
    $live=Get-QuotaPostcondition $Action $intent
    Complete-QuotaOperation $intent $live
}

function Capture-QuotaRelease {
    if (@(Get-ChildItem -LiteralPath $state -Force | Where-Object Name -cne 'operator.lock').Count) { throw 'QUOTA_FRESH_CAPTURE_DIRECTORY_REQUIRED' }
    Assert-DisconnectReleaseHash $ApiJar $pins.Candidate
    Assert-DisconnectReleaseHash $BaselineJar $pins.Original
    $on=Get-PilotSettings
    $fixed=@{SPRING_PROFILES_ACTIVE='azure'; SHALE_AI_CIMD_CONTRACTVERSION='UNTIL_REVOKED_V1';SHALE_AI_DATA_CONTRACTVERSION='V2'
        SHALE_AI_DATA_DATABASE='Shale';SHALE_AI_OAUTH_IDENTITY='PRODUCTION';SHALE_AI_OAUTH_PUBLICORIGIN=$origin
        SHALE_AI_OAUTH_BROWSERORIGIN=$webOrigin;SHALE_AI_ACCEPTANCE_SLOWVERIFICATION='false'}
    foreach($key in $fixed.Keys) { if($on[$key] -cne $fixed[$key]) { throw 'QUOTA_CONFIGURATION_DRIFT' } }
    foreach($key in $on.Keys) {
        if ($key -imatch '^(JAVA_OPTS|JAVA_TOOL_OPTIONS|JDK_JAVA_OPTIONS|_JAVA_OPTIONS|SPRING_APPLICATION_JSON|SPRING_CONFIG_.*|SPRING_MAIN_.*)$' -and $on[$key]) {
            throw 'QUOTA_RUNTIME_OVERRIDE_REFUSED'
        }
    }
    $off=New-TenantSettingsAppProjection $on $false ''
    Assert-TenantSettingsResumeOff $off
    $startup=Get-ReleaseStartup
    $old=Get-TenantSettingsResumeJar $startup
    if ($old -cne ('shale-mcp-pr2026-'+$pins.Original.ToLowerInvariant()+'.jar')) { throw 'QUOTA_ORIGINAL_POINTER_REQUIRED' }
    $new='shale-mcp-pr2028-'+$pins.Candidate.ToLowerInvariant()+'.jar'
    $control=Read-Controls
    $catalog=Read-QuotaCatalog
    Assert-QuotaCatalog $catalog 'BASELINE'
    if (-not $control.Enabled) { throw 'QUOTA_BASELINE_CONTROLS_ON_REQUIRED' }
    $script:plan=@{Source=$ReviewedCommit;Run=(Split-Path $state -Leaf);ReleaseSource=$pins.Source
        OriginalName=$old;OriginalStartup=$startup;OriginalSHA256=$pins.Original;CandidateName=$new;CandidateSHA256=$pins.Candidate
        CandidateStartup=$startup.Replace("/home/site/wwwroot/$old","/home/site/wwwroot/$new")
        OnFingerprint=(Get-SettingsFingerprint $on);OffFingerprint=(Get-SettingsFingerprint $off);PolicyDigest=$control.PolicyDigest;OriginalVersion=$control.ProductVersion
        BaselineFingerprint=(Get-QuotaFingerprint $catalog.Fingerprints)}
    Assert-ReleaseApi 'ON' 'Original'
    $worker=Read-QuotaWorker $old $pins.Original
    Copy-ReleaseOriginal $old (Join-Path $state 'original-api.jar')
    [IO.File]::Copy((Resolve-Path -LiteralPath $ApiJar).Path,(Join-Path $state 'candidate-api.jar'),$false)
    Assert-DisconnectReleaseHash (Join-Path $state 'candidate-api.jar') $pins.Candidate
    Assert-ReleaseApi 'ON' 'Original'
    $null=Read-Controls $control
    Assert-QuotaCatalog (Read-QuotaCatalog) 'BASELINE'
    $script:releaseCheck='QuotaCaptureEvidence'
    Save-ReleaseState 'app-on' $on
    Save-ReleaseState 'app-off' $off
    Save-ReleaseState 'baseline' @{Control=$control;Fingerprints=$catalog.Fingerprints;Worker=$worker}
    Save-ReleaseState 'plan' $plan
    @{Stage='Capture';Result='VERIFIED';Catalog='BASELINE';App='ON';Artifact='Original'}
}

function Get-QuotaJournalSource([string]$StageName,[string]$ToolingCommit,[string]$RequestedJournalCommit) {
    if (-not $RequestedJournalCommit) { return $ToolingCommit }
    # This is the sole earlier PR #2028 journal format authorized for continuation.
    if ($StageName -ceq 'Capture' -or $RequestedJournalCommit -cne 'f9a8687d008f24db6cd74c18cfd702c2d6cff9f7') {
        throw 'QUOTA_JOURNAL_COMPATIBILITY_REFUSED'
    }
    return $RequestedJournalCommit
}

function Invoke-QuotaRelease {
    $pins=Get-QuotaReleasePins
    $operations=Get-QuotaReleaseOperations
    if ($Stage -cnotin (@('Capture','Inspect','Reconcile','Verify')+@($operations.Keys)) -or
        (($Stage -ceq 'Capture') -ne ([bool]$ApiJar -and [bool]$BaselineJar)) -or
        ($Stage -cne 'Capture' -and ($ApiJar -or $BaselineJar)) -or
        (($Stage -ceq 'Reconcile') -ne [bool]$Attempt) -or $WebZip -or $PreviousWebZip -or $ApiSHA256 -or $WebSHA256 -or
        $PreviousWebSHA256 -or ($ObservedProductVersion -and $Stage -cne 'RecoverSqlOff') -or $ObservedWorkerSHA256) { throw 'QUOTA_STAGE_PARAMETERS_REFUSED' }
    if (-not $IsWindows) { throw 'QUOTA_WINDOWS_OPERATOR_REQUIRED' }
    $git=Get-TenantSettingsGit
    if ((Get-TenantSettingsCheckout $git $root -RequireClean) -cne $ReviewedCommit) { throw 'QUOTA_REVIEWED_CHECKOUT_REQUIRED' }
    & $git -C $root merge-base --is-ancestor $pins.Source $ReviewedCommit
    if ($LASTEXITCODE) { throw 'QUOTA_ARTIFACT_SOURCE_DRIFT' }
    & $git -C $root diff --quiet $pins.Source $ReviewedCommit -- shale-server shale-data shale-core shale-web pom.xml docs/sql/ai-integration
    if ($LASTEXITCODE) { throw 'QUOTA_ARTIFACT_SOURCE_DRIFT' }
    $script:previousHash=$pins.Original
    $script:catalogBatch=Read-DisconnectCatalogBatch (Join-Path $sqlPath 'until-revoked-disconnect-catalog-check.sql') $catalogHash
    $script:controlsBatch=Read-DisconnectCatalogBatch (Join-Path $PSScriptRoot 'tenant-settings/controls.sql') $pins.Controls
    $quotaInspect=Read-DisconnectCatalogBatch (Join-Path $sqlPath 'daily-quota-proposal-inspect.sql') $pins.Inspect
    $quotaMigrate=Read-DisconnectCatalogBatch (Join-Path $sqlPath 'daily-quota-proposal-migration.sql') $pins.Migrate
    $quotaRestore=Read-DisconnectCatalogBatch (Join-Path $sqlPath 'daily-quota-proposal-rollback.sql') $pins.Restore
    $evidenceRoot='C:\ShalePrivateEvidence\PR2023-production-20261215-094315'
    $state=(Resolve-Path -LiteralPath $StateDirectory).Path
    if ((Split-Path $state -Parent) -ine $evidenceRoot -or (Split-Path $state -Leaf) -cnotmatch '\Apr2028-([a-f0-9]{32})\z') {
        throw 'QUOTA_PRIVATE_STATE_REQUIRED'
    }
    $transfer="shale-transfer-$($Matches[1]).upload"
    foreach($path in 'C:\ShalePrivateEvidence',$evidenceRoot,$state) {
        if ((Get-Item -LiteralPath $path).Attributes -band [IO.FileAttributes]::ReparsePoint) { throw 'QUOTA_PRIVATE_STATE_REQUIRED' }
    }
    if ($Stage -ceq 'Capture' -and @(Get-ChildItem -LiteralPath $state -Force).Count) { throw 'QUOTA_FRESH_CAPTURE_DIRECTORY_REQUIRED' }
    if ($Stage -ceq 'Capture') { Protect-ProductionStandingDirectory -SettingsDirectory $state -QuotaRelease }
    $acl=Get-Acl -LiteralPath $state
    $rules=@($acl.GetAccessRules($true,$true,[Security.Principal.SecurityIdentifier]))
    $operator=[Security.Principal.WindowsIdentity]::GetCurrent().User.Value
    if (-not $acl.AreAccessRulesProtected -or $rules.Count -ne 2 -or $operator -cnotin @($rules.IdentityReference.Value) -or
        'S-1-5-18' -cnotin @($rules.IdentityReference.Value) -or @($rules | Where-Object {
            $_.IsInherited -or $_.AccessControlType -ne 'Allow' -or $_.FileSystemRights -ne 'FullControl'
        }).Count) { throw 'QUOTA_PRIVATE_ACL_REQUIRED' }
    $journalSource=Get-QuotaJournalSource $Stage $ReviewedCommit $JournalCommit
    if ($journalSource -cne $ReviewedCommit) {
        & $git -C $root merge-base --is-ancestor $journalSource $ReviewedCommit
        if ($LASTEXITCODE) { throw 'QUOTA_JOURNAL_COMPATIBILITY_REFUSED' }
    }
    $binding="ShaleQuotaRelease2028|$appId|$journalSource|$(Split-Path $state -Leaf)"
    $leases=[Collections.Generic.List[IDisposable]]::new()
    try {
        foreach($path in (Join-Path $evidenceRoot 'server-only-api.lock'),(Join-Path $state 'operator.lock')) {
            if ((Test-Path -LiteralPath $path) -and ((Get-Item -LiteralPath $path).Attributes -band [IO.FileAttributes]::ReparsePoint)) {
                throw 'QUOTA_LOCK_PATH_REFUSED'
            }
            $leases.Add([IO.File]::Open($path,'OpenOrCreate','ReadWrite','None'))
        }
        if ($Stage -cne 'Capture') {
            $script:plan=Read-ReleaseState 'plan'
            if ($plan.Source -cne $journalSource -or $plan.ReleaseSource -cne $pins.Source -or $plan.Run -cne (Split-Path $state -Leaf) -or
                $plan.CandidateSHA256 -cne $pins.Candidate -or $plan.OriginalSHA256 -cne $pins.Original) { throw 'QUOTA_PLAN_BINDING_REFUSED' }
            Assert-DisconnectReleaseHash (Join-Path $state 'candidate-api.jar') $pins.Candidate
            Assert-DisconnectReleaseHash (Join-Path $state 'original-api.jar') $pins.Original
        }
        $handler=[Net.Http.HttpClientHandler]::new()
        $handler.AllowAutoRedirect=$false;$handler.UseCookies=$false
        $script:client=[Net.Http.HttpClient]::new($handler)
        $client.Timeout=[timespan]::FromMinutes(3)
        $publicHandler=[Net.Http.HttpClientHandler]::new()
        $publicHandler.AllowAutoRedirect=$false;$publicHandler.UseCookies=$false
        $publicHandler.AutomaticDecompression=[Net.DecompressionMethods]::All
        $script:publicClient=[Net.Http.HttpClient]::new($publicHandler)
        $publicClient.Timeout=[timespan]::FromSeconds(25)
        Update-ProductionPilotAzureToken
        . (Join-Path $PSScriptRoot 'tenant-settings/Invoke-NativeAttestation.ps1')
        switch ($Stage) {
            'Capture' { Capture-QuotaRelease }
            'Inspect' {
                $api=Get-ReleaseApi
                @{Api=$api;Sql=(Read-QuotaCatalog);Controls=(Read-Controls)
                    Transfer=(Get-ReleaseJarHash $transfer -AllowMissing);Candidate=(Get-ReleaseJarHash $plan.CandidateName -AllowMissing)}
            }
            'Verify' {
                if (-not (Assert-QuotaReceiptPair 'AppOn')) { throw 'QUOTA_ACTIVATION_RECEIPT_REQUIRED' }
                $live=Test-QuotaGate @('ON','Candidate','UPDATED',$true,'')
                @{Api=$live.Api;Sql=$live.Sql;Worker=(Read-QuotaWorker $plan.CandidateName $pins.Candidate)}
            }
            'Reconcile' { Invoke-QuotaReconcile $Attempt }
            default { Invoke-QuotaOperation $Stage }
        }
    } finally {
        if ($client) { $client.Dispose() }
        if ($publicClient) { $publicClient.Dispose() }
        $script:credential=$null
        if ($password) { $password.Dispose() }
        foreach($lease in $leases) { $lease.Dispose() }
    }
}
