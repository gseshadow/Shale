# Server regression baseline

Detached worktree at 4e285892. Java 21.0.8, Windows. Run from the worktree root.

    mvn -pl shale-server -am "-Dtest=McpProductionOffBootTest,ShaleServerServiceConfigurationTest" "-Dsurefire.failIfNoSpecifiedTests=false" test

The normal process environment reproduced all three McpProductionOffBootTest failures at isolatedOrdinaryConfiguration line 30. SHALE_AUTH_TOKEN_SECRET must be absent. Repeating in a disposable PowerShell process after running the following command reproduced the same three failures and three ShaleServerServiceConfigurationTest errors reporting missing required SHALE_AUTH_TOKEN_SECRET.

    Get-ChildItem Env:SHALE* | ForEach-Object { [Environment]::SetEnvironmentVariable($_.Name,$null,'Process') }

These match the participant branch critical runs with the corresponding environments. The second procedure does not guarantee Java sees null rather than an empty variable. Both signatures predate the participant changes. No server configuration or security behavior changed. Never publish the raw assertion logs because they may contain inherited secrets.

The detached baseline also failed CaseDaoCasesGridQueryTest.allSortFamiliesUseTheSameBoundedQueryContract line 85. The test looked for an if statement and the base uses a conditional expression. The branch asserts that only date sorts add the date projection. Settings tests previously expected a 17-row directory and exact whitespace around the result check. RequestedFrom selector CSS stores the same RGB components as decimals. No date ordering or Requested From behavior was changed.

## Additional baseline and verification

The unchanged detached worktree and the implementation both fail these two additional intake assertions with Java 21 on this machine.

    mvn -pl shale-ui -am '-Dtest=NewIntakeConfiguredDatesStep3UiContractTest,NewIntakeRuntimeLayoutRegressionTest' '-Dsurefire.failIfNoSpecifiedTests=false' test

- NewIntakeConfiguredDatesStep3UiContractTest line 44 compares the first occurrence of setSaving(true) with form validation. The earlier date customization dialog contains that substring too.
- NewIntakeRuntimeLayoutRegressionTest line 135 compares rendered empty Parties height with preferred height at unspecified width. The mismatch is reproducible on the base. Its precise layout cause remains unverified.

The ordinary selected run and mvn test failed only the three MCP boot assertions. Removing the variable from a fresh PowerShell test process, instead of setting a blank string, passed all three boot tests. Leave the normal environment intact for the other test processes. No repository authentication or MCP changes are required.

    # In a disposable PowerShell process only
    Remove-Item Env:SHALE_AUTH_TOKEN_SECRET -ErrorAction SilentlyContinue
    mvn -pl shale-server -am '-Dtest=McpProductionOffBootTest' '-Dsurefire.failIfNoSpecifiedTests=false' test

    # In a new process with normal settings
    python -B build/test-selection/select_tests.py --base 4e285892 --head HEAD > ../participant-selector.json
    $selection=Get-Content ../participant-selector.json -Raw | ConvertFrom-Json
    $classes=($selection.selected_command -split ' ')[4].Replace(',com.shale.server.mcp.McpProductionOffBootTest','')
    if ($classes -match 'McpProductionOffBootTest'){throw 'split failed'}
    if($classes -notmatch '^-Dtest=[a-zA-Z0-9_.,$]+$'){throw 'Unexpected selector output'}
    mvn -pl 'shale-core,shale-data,shale-server,shale-ui' -am $classes '-Dsurefire.failIfNoSpecifiedTests=false' test
    mvn '-Dsurefire.excludes=**/McpProductionOffBootTest.java' test

The split selected run passed 458 tests at a4666f05. The split critical run passed 291 tests. Each also has three successful separately executed boot cases. These counts overlap. The selector command was unchanged at 00df472b. The final focused check passed 195 tests including UI and organization workflows.

    mvn -pl shale-ui -am '-Dtest=SettingsCaseTeamRoleAdministrationTest,SettingsFxmlLoadTest,DefinitionManagementVisibilityTest,SettingsDirectoryContractTest,PartyWindowPhase8FPresentationContractTest,CaseOrganizationCardIntegrationTest,CaseTeamRoleDefinitionContractTest,ParticipantGroupsTest,NewOrganizationSemanticControlsTest,OrganizationFxmlLoadTest,OrganizationTypeAssignmentStageTest,CaseServiceAdapterTest,CaseDaoCaseUpdatesQueryTest,CaseSummaryDaoContractTest,CaseSummaryUserDetailContractTest,UserScheduleCalendarTest,CaseSearchPagingJdbcTest,RequestedFromWorkflowDialogTest,CaseDaoCasesGridQueryTest,CaseDaoRelatedContactsQueryTest,CaseLinkSharesPhase533ContactLoadingTest,CaseLinkSharesPhase534CasePartiesTest,CaseSummaryRelatedCasesContractTest,RequestedFromCasePartiesQueryTest,CaseTimelineCoverageContractTest,ContactCardCredentialProductionPathTest,PartyAssignmentContractTest,PartyAssignmentsTest,CaseDaoPartyRoleSystemKeySafetyTest,CaseDaoPartySideSystemKeySafetyTest,EntityActionAuditEventTest,CaseTeamMemberRolesPhase2ContractTest,CaseDaoCaseOverviewPrimaryLegalAssistantQueryTest,CaseOverviewPrimaryLegalAssistantViewTest,CaseTeamEditorStateTest,TeamEditorDialogPhase3ContractTest,CaseOverviewCardEditorsTest,CaseOverviewResponsibleAttorneyEligibilityTest' '-Dsurefire.failIfNoSpecifiedTests=false' test

## Synthetic verification

    mvn -Pui-visual -pl shale-ui -am '-Dtest=ParticipantVisualTest' '-Dsurefire.failIfNoSpecifiedTests=false' test

This JavaFX harness uses synthetic data and writes Light and Dark PNGs for two widths under shale-ui/target/participant-previews. It runs in the visual profile.

    SqlLocalDB.exe create ShaleParticipant2037 -s
    & ./docs/sql/Test-ParticipantMigration.ps1
    SqlLocalDB.exe stop ShaleParticipant2037

The fixture creates a new GUID-named synthetic database and retains it for inspection. SQL Server LocalDB 16 passed the schema and repeated conversion checks, including collision exclusion, projected role overrides, legacy flags, removal and restoration, and tenant filtering. This does not exercise the application over JDBC against a restored tenant or validate deployment grants. Interactive keyboard and multi-session checks remain open. See the [manual checklist](../architecture/participant-migration.md).
