[CmdletBinding()]
param()

$ErrorActionPreference = 'Stop'
$repoRoot = Split-Path -Parent $PSScriptRoot
$failures = [System.Collections.Generic.List[string]]::new()

function Add-Failure {
    param([Parameter(Mandatory = $true)][string]$Message)
    $script:failures.Add($Message)
}

$requiredPaths = @(
    'CONTRIBUTING.md',
    'docs/PROJECT_CORE.md',
    'docs/ARCHITECTURE.md',
    'docs/DEPLOYMENT.md',
    'docs/DOMAIN_MODEL.md',
    'docs/INTERFACES.md',
    'docs/DECISIONS.md',
    'docs/LESSONS_LEARNED.md',
    'docs/TASK_BOARD.md',
    'docs/changes/README.md',
    'docs/decisions/README.md',
    'docs/regression/README.md',
    'docs/templates/change.md',
    '.github/pull_request_template.md'
)

foreach ($relativePath in $requiredPaths) {
    $fullPath = Join-Path $repoRoot $relativePath
    if (-not (Test-Path -LiteralPath $fullPath)) {
        Add-Failure "Missing required repository record: $relativePath"
    }
}

$trackedFiles = @(& git -C $repoRoot ls-files)
if ($LASTEXITCODE -ne 0) {
    throw 'Unable to list tracked Git files.'
}

foreach ($trackedFile in $trackedFiles) {
    $normalized = $trackedFile.Replace('\', '/')
    $leaf = Split-Path -Leaf $normalized

    if ($leaf.StartsWith('.env') -and -not $leaf.EndsWith('.example')) {
        Add-Failure "Tracked environment file is not allowed: $normalized"
    }
    if ($leaf.StartsWith('~$') -or $leaf -match '^\._') {
        Add-Failure "Tracked editor or Office temporary file is not allowed: $normalized"
    }
    if ($leaf -match '^(id_rsa|id_ed25519)(\.pub)?$' -or $leaf -match '\.(pem|p12|pfx|key)$') {
        Add-Failure "Tracked key or certificate file is not allowed: $normalized"
    }
}

$migrationDirectory = Join-Path $repoRoot 'backend/src/main/resources/db/final-schema'
$migrationVersions = @{}
Get-ChildItem -LiteralPath $migrationDirectory -File -Filter 'V*__*.sql' | ForEach-Object {
    if ($_.Name -notmatch '^V(?<version>[0-9][0-9_.]*)__.+\.sql$') {
        Add-Failure "Invalid Flyway migration name: $($_.Name)"
        return
    }

    $version = $Matches.version
    if (-not $migrationVersions.ContainsKey($version)) {
        $migrationVersions[$version] = [System.Collections.Generic.List[string]]::new()
    }
    $migrationVersions[$version].Add($_.Name)
}

foreach ($entry in $migrationVersions.GetEnumerator()) {
    if ($entry.Value.Count -gt 1) {
        Add-Failure "Duplicate Flyway version V$($entry.Key): $($entry.Value -join ', ')"
    }
}

$projectCoreText = [System.IO.File]::ReadAllText((Join-Path $repoRoot 'docs/PROJECT_CORE.md'))
$protocolReferences = @(
    [regex]::Matches($projectCoreText, 'docs/[^`\r\n]*MQTT[^`\r\n]*\.md') |
        ForEach-Object { $_.Value } |
        Select-Object -Unique
)
$protocolSource = if ($protocolReferences.Count -ge 1) {
    Join-Path $repoRoot $protocolReferences[0]
} else {
    $null
}
$protocolPublished = Join-Path $repoRoot 'frontend/public/docs/mqtt-protocol.md'
if ($null -ne $protocolSource -and (Test-Path -LiteralPath $protocolSource) -and (Test-Path -LiteralPath $protocolPublished)) {
    $sourceText = [System.IO.File]::ReadAllText($protocolSource).Replace("`r`n", "`n").Replace("`r", "`n")
    $publishedText = [System.IO.File]::ReadAllText($protocolPublished).Replace("`r`n", "`n").Replace("`r", "`n")
    if ($sourceText -cne $publishedText) {
        Add-Failure 'MQTT protocol source and frontend published copy differ.'
    }
} else {
    Add-Failure 'Unable to resolve the MQTT protocol source from PROJECT_CORE.md or find its frontend published copy.'
}

if ($failures.Count -gt 0) {
    Write-Host 'Repository governance checks failed:' -ForegroundColor Red
    foreach ($failure in $failures) {
        Write-Host " - $failure" -ForegroundColor Red
    }
    exit 1
}

Write-Host "Repository governance checks passed ($($trackedFiles.Count) tracked files, $($migrationVersions.Count) Flyway versions)." -ForegroundColor Green
