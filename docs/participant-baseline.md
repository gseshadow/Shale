# Server regression baseline

Detached worktree at 4e285892. Java 21.0.8, Windows. Run from the worktree root.

    mvn -pl shale-server -am "-Dtest=McpProductionOffBootTest,ShaleServerServiceConfigurationTest" "-Dsurefire.failIfNoSpecifiedTests=false" test

The normal process environment reproduced all three McpProductionOffBootTest failures at isolatedOrdinaryConfiguration line 30. SHALE_AUTH_TOKEN_SECRET must be absent. Repeating in a disposable PowerShell process after running the following command reproduced the same three failures and three ShaleServerServiceConfigurationTest errors reporting missing required SHALE_AUTH_TOKEN_SECRET.

    Get-ChildItem Env:SHALE* | ForEach-Object { [Environment]::SetEnvironmentVariable($_.Name,$null,'Process') }

These match the participant branch critical runs with the corresponding environments. The second procedure does not guarantee Java sees null rather than an empty variable. Both signatures predate the participant changes. No server configuration or security behavior changed. Never publish the raw assertion logs because they may contain inherited secrets.
