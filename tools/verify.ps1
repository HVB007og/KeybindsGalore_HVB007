# One-command verification for KeybindsGalore.
#
#   .\tools\verify.ps1                 build + unit tests + in-game scenarios and sweeps
#   .\tools\verify.ps1 -SkipBuild      only the in-game stage (reuses the last build)
#   .\tools\verify.ps1 -SkipRuntime    only build and unit tests
#   .\tools\verify.ps1 -SkipKeyInput   in-game stage without the K press (the game can stay in the background)
#   .\tools\verify.ps1 -Vision         also ask a vision model to describe each screenshot (needs KBG_VISION_KEY)
#
# Stages:
#   1. build      gradlew build: compiles and runs every JUnit test, including translation-key checks.
#   2. scenarios  launches the client once, loads the test world, presses K with real OS input, then runs
#                 every step in tools/scenarios.json. A step is one screenshot. Sweep and stress kinds make one
#                 step per conflicting key. Each screenshot is checked for: the screen drawing (pixel
#                 statistics), every action label the key should show (Windows OCR, fuzzy), and no raw
#                 translation key leaking onto the screen.
#   3. log scan   fails on mod or mixin errors and uncaught exceptions in the game log.
#
# Output: build/verify/report.md (per-step table and findings), build/verify/results.json, and the
# screenshots in run/screenshots/. Exit code 0 means every stage passed.
param(
    [switch]$SkipBuild,
    [switch]$SkipRuntime,
    [switch]$SkipReview,
    [string]$ReviewModel = "opencode-go/kimi-k3.1-pro-fast",
    [switch]$SkipKeyInput,
    [string]$WorldName = "KBG Test World",
    [string]$WorldTemplate = "New World (1)",
    [int]$ReadyTimeoutSec = 300,
    [int]$ScenarioTimeoutSec = 600,
    [string]$JavaHome = "C:\Program Files\JetBrains\IntelliJ IDEA 2026.2.0.1\jbr"
)

$ErrorActionPreference = "Stop"
$repo = Split-Path -Parent $PSScriptRoot
Set-Location -LiteralPath $repo
. "$PSScriptRoot\lib\Visual.ps1"
. "$PSScriptRoot\lib\Input.ps1"
. "$PSScriptRoot\lib\Review.ps1"

$env:JAVA_HOME = $JavaHome
$env:Path = "$JavaHome\bin;$env:Path"

$out = Join-Path $repo "build\verify"
New-Item -ItemType Directory -Force -Path $out | Out-Null
$run = Join-Path $repo "run"
$log = Join-Path $run "logs\latest.log"
$marker = Join-Path $run "keybindsgalore-dev-scenarios"
$resultFile = Join-Path $run "keybindsgalore-dev-scenarios.result"
$manifestFile = Join-Path $run "keybindsgalore-dev-scenarios.manifest"
$langFile = Join-Path $repo "src\main\resources\assets\keybindsgalore\lang\en_us.json"
$readyLine = "Dev scenario ready: waiting for key input"
$captureReachedLine = "Dev scenario key input reached: capture screen"
$rawKeyMarker = "keybindsgalore"

$stages = [ordered]@{}
$findings = New-Object System.Collections.Generic.List[string]
$stepRows = New-Object System.Collections.Generic.List[object]

function Add-Finding([string]$Text) { $findings.Add($Text) | Out-Null; Write-Host "  ! $Text" }

# 1. Build and unit tests
if (-not $SkipBuild) {
    Write-Host "== Stage 1: build and unit tests"
    attrib.exe -R "$repo\build\*" /S /D 2>&1 | Out-Null
    cmd.exe /c "gradlew.bat build --console=plain > `"$out\build.log`" 2>&1"
    $stages["build"] = if ($LASTEXITCODE -eq 0) { "PASS" } else { "FAIL" }
    $xml = Get-ChildItem "$repo\build\test-results\test" -Filter *.xml -ErrorAction SilentlyContinue | ForEach-Object { [xml](Get-Content $_.FullName -Raw) }
    $tests = ($xml | ForEach-Object { [int]$_.testsuite.tests } | Measure-Object -Sum).Sum
    $failures = ($xml | ForEach-Object { [int]$_.testsuite.failures + [int]$_.testsuite.errors } | Measure-Object -Sum).Sum
    Write-Host "  build: $($stages['build'])  unit tests: $tests run, $failures failed"
    if ($stages["build"] -eq "FAIL") { Add-Finding "gradlew build failed; see build/verify/build.log" }
}

# 2. In-game steps
if (-not $SkipRuntime) {
    Write-Host "== Stage 2: in-game scenarios and sweeps"
    $spec = Get-Content -LiteralPath "$PSScriptRoot\scenarios.json" -Raw -Encoding UTF8 | ConvertFrom-Json
    if ($SkipKeyInput) {
        # The key step needs the game in the foreground, so it is dropped for background runs.
        $spec.scenarios = @($spec.scenarios | Where-Object { $_.kind -ne "await-key" })
    }
    $worldDir = Join-Path $run "saves\$WorldName"
    if (-not (Test-Path $worldDir)) {
        Copy-Item -LiteralPath (Join-Path $run "saves\$WorldTemplate") -Destination $worldDir -Recurse
    }
    foreach ($s in $spec.scenarios) {
        Remove-Item -LiteralPath (Join-Path $run "screenshots\$($s.name).png") -ErrorAction SilentlyContinue
    }
    Get-ChildItem -LiteralPath (Join-Path $run "screenshots") -Filter "*.png" -ErrorAction SilentlyContinue |
        Where-Object { $_.BaseName -match '^(sweep|stress)-' } | Remove-Item -ErrorAction SilentlyContinue
    Remove-Item -LiteralPath $resultFile, $manifestFile, $log -ErrorAction SilentlyContinue
    Remove-Item -LiteralPath (Join-Path $worldDir "session.lock") -ErrorAction SilentlyContinue

    $lines = $spec.scenarios | ForEach-Object {
        $limit = if ($_.PSObject.Properties['limit']) { $_.limit } else { 6 }
        "$($_.name) $($_.kind) $limit"
    }
    Set-Content -LiteralPath $marker -Value ($lines -join "`n") -Encoding ASCII

    $gradle = Start-Process -FilePath "cmd.exe" `
        -ArgumentList "/c gradlew.bat runClient --console=plain `"-PkbgQuickPlay=$WorldName`" > `"$out\runclient.log`" 2>&1" `
        -WorkingDirectory $repo -PassThru -WindowStyle Hidden
    $ready = $false
    $deadline = (Get-Date).AddSeconds($ReadyTimeoutSec)
    while ((Get-Date) -lt $deadline -and -not $ready) {
        Start-Sleep -Seconds 2
        if ((Test-Path $log) -and (Select-String -LiteralPath $log -Pattern $readyLine -SimpleMatch -Quiet)) { $ready = $true }
    }

    if (-not $ready) {
        Add-Finding "client never reached the scenario start ($readyLine) within $ReadyTimeoutSec s"
    } elseif ($SkipKeyInput) {
        Write-Host "  client ready; key step skipped (-SkipKeyInput)"
    } else {
        Write-Host "  client ready; pressing K with real keyboard input"
        Start-Sleep -Seconds 3
        $window = Get-MinecraftWindow -RepoRoot $repo
        $reached = $false
        if ($null -eq $window) {
            Add-Finding "could not find the Minecraft window to send key input to"
        } else {
            for ($attempt = 1; $attempt -le 4 -and -not $reached; $attempt++) {
                $focused = Set-GameFocus -Window $window
                Write-Host "  attempt ${attempt}: game window has focus = $focused; sending K"
                Send-KeyTap -VirtualKey $script:VirtualKeyK -ScanCode $script:ScanCodeK
                $waitUntil = (Get-Date).AddSeconds(6)
                while ((Get-Date) -lt $waitUntil -and -not $reached) {
                    Start-Sleep -Milliseconds 500
                    $reached = (Test-Path $log) -and (Select-String -LiteralPath $log -Pattern $captureReachedLine -SimpleMatch -Quiet)
                }
            }
            if (-not $reached) { Add-Finding "K press never reached the capture screen after 4 attempts" }
        }
    }

    # Wait for the run to finish, then stop it. The timeout covers the whole run, including sweeps.
    $deadline = (Get-Date).AddSeconds($ScenarioTimeoutSec)
    while ((Get-Date) -lt $deadline -and -not ((Test-Path $resultFile) -and (Select-String -LiteralPath $resultFile -Pattern '^END' -Quiet))) {
        Start-Sleep -Seconds 2
    }

    # Stop only the game and Gradle processes that this repository started.
    Get-CimInstance Win32_Process -Filter "Name='javaw.exe' OR Name='java.exe' OR Name='cmd.exe'" |
        Where-Object { $_.CommandLine -and $_.CommandLine.Contains($repo) -and $_.CommandLine -match 'runClient|GradleWrapperMain|fabric|devlaunch|net\.minecraft' } |
        ForEach-Object { Stop-Process -Id $_.ProcessId -Force -ErrorAction SilentlyContinue }
    if (-not $gradle.HasExited) { Stop-Process -Id $gradle.Id -Force -ErrorAction SilentlyContinue }
    Remove-Item -LiteralPath $marker -ErrorAction SilentlyContinue

    # Labels each key's screen must show, keyed by step name.
    $manifest = @{}
    if (Test-Path $manifestFile) {
        foreach ($line in Get-Content -LiteralPath $manifestFile -Encoding UTF8) {
            $parts = $line -split "`t", 3
            if ($parts.Count -eq 3) {
                $manifest[$parts[0]] = [pscustomobject]@{ key = $parts[1]; labels = @($parts[2] -split '\|' | Where-Object { $_ }) }
            }
        }
    }

    # One row per step the game reported, in the order it ran.
    $reported = @()
    if (Test-Path $resultFile) {
        foreach ($line in Get-Content -LiteralPath $resultFile -Encoding UTF8) {
            if ($line -eq 'END' -or $line -eq '') { continue }
            $parts = $line -split ' ', 3
            $reported += [pscustomobject]@{ name = $parts[0]; status = $parts[1]; detail = if ($parts.Count -gt 2) { $parts[2] } else { "" } }
        }
    }
    if ($reported.Count -eq 0) { Add-Finding "the game reported no results; see build/verify/runclient.log" }

    foreach ($r in $reported) {
        # Exact name first. A sweep or stress step is named "<scenario>-<index>", so match by prefix.
        $scenario = $spec.scenarios | Where-Object { $_.name -eq $r.name } | Select-Object -First 1
        if ($null -eq $scenario) {
            $scenario = $spec.scenarios | Where-Object { $r.name.StartsWith("$($_.name)-") } | Sort-Object { $_.name.Length } -Descending | Select-Object -First 1
        }
        $row = [ordered]@{ name = $r.name; status = "FAIL"; detail = ""; key = ""; missingLabels = @(); rawKeyVisible = $false; stdDev = $null; ocr = ""; review = $null; reviewProblems = @(); shot = "" }
        if ($manifest.ContainsKey($r.name)) { $row.key = $manifest[$r.name].key }
        if ($r.status -ne 'PASS') {
            $row.detail = $r.detail
        } else {
            $shot = $r.detail
            $stats = Get-ImageStats -Path $shot
            $row.stdDev = $stats.StdDev
            $row.ocr = Get-OcrText -Path $shot
            $problems = @()
            if ($stats.StdDev -lt $spec.minStdDev) { $problems += "screenshot looks blank (brightness deviation $($stats.StdDev) < $($spec.minStdDev))" }
            if ((Get-Comparable $row.ocr).Contains((Get-Comparable $rawKeyMarker))) {
                $row.rawKeyVisible = $true
                $problems += "a raw translation key is visible on screen"
            }
            if ($null -ne $scenario) {
                if ($scenario.PSObject.Properties['expectKeys']) {
                    foreach ($key in $scenario.expectKeys) {
                        $phrase = Get-EnglishText -Key $key -LangFile $langFile
                        if (-not (Test-OcrContains -OcrText $row.ocr -Phrase $phrase)) { $row.missingLabels += $phrase }
                    }
                }
                if ($scenario.PSObject.Properties['expectText']) {
                    foreach ($phrase in $scenario.expectText) {
                        if (-not (Test-OcrContains -OcrText $row.ocr -Phrase $phrase)) { $row.missingLabels += $phrase }
                    }
                }
            }
            if ($manifest.ContainsKey($r.name)) {
                foreach ($label in $manifest[$r.name].labels) {
                    if (-not (Test-OcrContains -OcrText $row.ocr -Phrase $label)) { $row.missingLabels += $label }
                }
            }
            if ($row.missingLabels.Count -gt 0) {
                $problems += "$($row.missingLabels.Count) expected label(s) not found on screen"
            }
            if ($problems.Count -eq 0) {
                $row.status = "PASS"
                $row.detail = $shot
            } else {
                $row.detail = $problems -join "; "
            }
        }
        $shotFile = Join-Path $run "screenshots\$($r.name).png"
        if (-not $SkipReview -and (Test-Path -LiteralPath $shotFile)) {
            $expected = if ($manifest.ContainsKey($r.name)) { $manifest[$r.name].labels } else { @() }
            $kind = if ($null -ne $scenario) { $scenario.kind } else { "step" }
            $row.shot = $shotFile
            $row.review = Invoke-VisualReview -ImagePath $shotFile -StepKind $kind -ExpectedLabels $expected -Model $ReviewModel
            $row.reviewProblems = @($row.review.problems)
            if (-not $row.review.ok) {
                $row.status = "FAIL"
                $row.detail = (@($row.detail) + @("visual review: " + ($row.review.problems -join ", ")) | Where-Object { $_ }) -join "; "
            }
        }
        if ($row.status -ne "PASS") { Add-Finding "step $($r.name): $($row.detail)" }
        Write-Host ("  {0,-30} {1}  {2}" -f $r.name, $row.status, $row.detail)
        $stepRows.Add([pscustomobject]$row) | Out-Null
    }
    $stages["scenarios"] = if (($stepRows | Where-Object { $_.status -ne "PASS" }).Count -eq 0 -and $reported.Count -gt 0) { "PASS" } else { "FAIL" }
    if ($SkipKeyInput -and $stages["scenarios"] -eq "PASS") { $stages["scenarios"] = "PASS (key step skipped)" }
}

# 3. Log scan
Write-Host "== Stage 3: game log scan"
# Failures are errors from this mod, mixin failures, and uncaught exceptions. Other errors, such as
# Minecraft's Realms and account lookups that fail when the test client is offline, are informational only.
$ownErrors = @()
$otherErrors = @()
if (Test-Path $log) {
    $lines = @(Select-String -LiteralPath $log -Pattern '/ERROR\]|Mixin apply failed|Exception in thread' | ForEach-Object { $_.Line })
    $ownErrors = @($lines | Where-Object { $_ -match 'keybindsgalore|Mixin apply failed|Exception in thread' })
    $otherErrors = @($lines | Where-Object { $_ -notin $ownErrors })
}
$stages["log"] = if ($ownErrors.Count -eq 0) { "PASS" } else { "FAIL" }
Write-Host "  mod or mixin error lines: $($ownErrors.Count); other error lines (informational): $($otherErrors.Count)"
if ($ownErrors.Count -gt 0) { Add-Finding "game log has $($ownErrors.Count) mod or mixin error line(s), first: $($ownErrors[0])" }

# Report
$overall = if (($stages.Values | Where-Object { $_ -like "FAIL*" }).Count -eq 0) { "PASS" } else { "FAIL" }
$report = New-Object System.Text.StringBuilder
[void]$report.AppendLine("# Verification report")
[void]$report.AppendLine("")
[void]$report.AppendLine("Generated $(Get-Date -Format 'yyyy-MM-dd HH:mm:ss'). Overall: **$overall**")
[void]$report.AppendLine("")
[void]$report.AppendLine("| Stage | Result |")
[void]$report.AppendLine("|---|---|")
foreach ($k in $stages.Keys) { [void]$report.AppendLine("| $k | $($stages[$k]) |") }
[void]$report.AppendLine("")
if ($stepRows.Count -gt 0) {
    $passed = @($stepRows | Where-Object { $_.status -eq "PASS" }).Count
    [void]$report.AppendLine("## Steps: $passed of $($stepRows.Count) passed")
    [void]$report.AppendLine("")
    [void]$report.AppendLine("Visual review model: ``$ReviewModel``$(if ($SkipReview) { ' (skipped)' } else { '' })")
    [void]$report.AppendLine("")
    [void]$report.AppendLine("| Step | Key | Result | Brightness | Missing labels | Raw key | Visual review | Detail |")
    [void]$report.AppendLine("|---|---|---|---|---|---|---|---|")
    foreach ($row in $stepRows) {
        $missing = if ($row.missingLabels.Count -gt 0) { ($row.missingLabels | ForEach-Object { $_ -replace '\|', '/' }) -join "; " } else { "" }
        $detail = if ($row.status -eq "PASS") { "" } else { $row.detail -replace '\|', '/' }
        $visual = if ($null -eq $row.review) { "not run" } elseif ($row.review.ok) { "ok" } else { "defect" }
        [void]$report.AppendLine("| $($row.name) | $($row.key) | $($row.status) | $($row.stdDev) | $missing | $($row.rawKeyVisible) | $visual | $detail |")
    }
    $reviewed = @($stepRows | Where-Object { $null -ne $_.review })
    if ($reviewed.Count -gt 0) {
        [void]$report.AppendLine("")
        [void]$report.AppendLine("## Visual review")
        [void]$report.AppendLine("")
        foreach ($row in $reviewed) {
            [void]$report.AppendLine("### $($row.name): $(if ($row.review.ok) { 'ok' } else { 'defect' })")
            [void]$report.AppendLine("")
            foreach ($p in $row.review.problems) { [void]$report.AppendLine("- problem: $p") }
            if ($row.review.labelsVisible.Count -gt 0) { [void]$report.AppendLine("- labels read in full: " + ($row.review.labelsVisible -join "; ")) }
            [void]$report.AppendLine("")
        }
    }
    [void]$report.AppendLine("")
    [void]$report.AppendLine("## OCR text per step")
    [void]$report.AppendLine("")
    foreach ($row in $stepRows) {
        [void]$report.AppendLine("### $($row.name)")
        [void]$report.AppendLine("")
        [void]$report.AppendLine('```text')
        [void]$report.AppendLine($row.ocr)
        [void]$report.AppendLine('```')
        [void]$report.AppendLine("")
    }
}
if ($findings.Count -gt 0) {
    [void]$report.AppendLine("## Findings")
    [void]$report.AppendLine("")
    foreach ($f in $findings) { [void]$report.AppendLine("- $f") }
}

function Write-FileWithRetry {
    param([string]$Path, [string]$Content)
    # A report can be briefly locked by an editor preview or indexer, so retry before giving up.
    for ($attempt = 1; $attempt -le 10; $attempt++) {
        try {
            Set-Content -LiteralPath $Path -Value $Content -Encoding UTF8
            return
        } catch [System.IO.IOException] {
            Start-Sleep -Seconds 1
        }
    }
    throw "could not write $Path after 10 attempts"
}
Write-FileWithRetry -Path "$out\report.md" -Content $report.ToString()
Write-FileWithRetry -Path "$out\results.json" -Content ([pscustomobject]@{ overall = $overall; stages = $stages; steps = $stepRows } | ConvertTo-Json -Depth 5)

Write-Host ""
Write-Host "Overall: $overall   (report: build/verify/report.md)"
if ($overall -eq "PASS") { exit 0 } else { exit 1 }
