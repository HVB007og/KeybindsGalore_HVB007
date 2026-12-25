# One-command verification for KeybindsGalore.
#
#   .\tools\verify.ps1                 build + unit tests + in-game visual and input scenarios
#   .\tools\verify.ps1 -SkipBuild      only the in-game scenarios (reuses the last build)
#   .\tools\verify.ps1 -SkipRuntime    only build and unit tests
#   .\tools\verify.ps1 -Vision         also ask a vision model to describe each screenshot (needs a key)
#
# Stages:
#   1. build       gradlew build, which compiles and runs every JUnit test, including the
#                  resource and translation checks.
#   2. scenarios   launches the client once, runs each scenario in tools/scenarios.json inside the game,
#                  presses K with real operating-system input, and checks each screenshot with Windows
#                  OCR (for the translated text the screen must show) and pixel statistics (to catch a
#                  blank frame).
#   3. log scan    fails on errors, mixin failures, or exceptions in the game log.
#
# Output: build/verify/report.md, build/verify/results.json, and the screenshots in run/screenshots/.
# Exit code 0 means every stage passed.
param(
    [switch]$SkipBuild,
    [switch]$SkipRuntime,
    [switch]$Vision,
    [switch]$SkipKeyInput,
    [string]$WorldName = "KBG Test World",
    [string]$WorldTemplate = "New World (1)",
    [int]$ReadyTimeoutSec = 300,
    [int]$ScenarioTimeoutSec = 240,
    [string]$JavaHome = "C:\Program Files\JetBrains\IntelliJ IDEA 2026.2.0.1\jbr"
)

$ErrorActionPreference = "Stop"
$repo = Split-Path -Parent $PSScriptRoot
Set-Location -LiteralPath $repo
. "$PSScriptRoot\lib\Visual.ps1"
. "$PSScriptRoot\lib\Input.ps1"

$env:JAVA_HOME = $JavaHome
$env:Path = "$JavaHome\bin;$env:Path"

$out = Join-Path $repo "build\verify"
New-Item -ItemType Directory -Force -Path $out | Out-Null
$run = Join-Path $repo "run"
$log = Join-Path $run "logs\latest.log"
$marker = Join-Path $run "keybindsgalore-dev-scenarios"
$resultFile = Join-Path $run "keybindsgalore-dev-scenarios.result"
$readyLine = "Dev scenario ready: waiting for key input"
$captureReachedLine = "Dev scenario key input reached: capture screen"

$stages = [ordered]@{}
$findings = New-Object System.Collections.Generic.List[string]
$scenarioRows = New-Object System.Collections.Generic.List[object]

function Add-Finding([string]$Text) { $findings.Add($Text) | Out-Null; Write-Host "  ! $Text" }

# 1. Build and unit tests
if (-not $SkipBuild) {
    Write-Host "== Stage 1: build and unit tests"
    attrib.exe -R "$repo\build\*" /S /D 2>&1 | Out-Null
    cmd.exe /c "gradlew.bat build --console=plain > `"$out\build.log`" 2>&1"
    $stages["build"] = if ($LASTEXITCODE -eq 0) { "PASS" } else { "FAIL" }
    $testResults = Get-ChildItem "$repo\build\test-results\test" -Filter *.xml -ErrorAction SilentlyContinue
    $tests = ($testResults | ForEach-Object { [xml](Get-Content $_.FullName -Raw) } | ForEach-Object { [int]$_.testsuite.tests } | Measure-Object -Sum).Sum
    $failures = ($testResults | ForEach-Object { [xml](Get-Content $_.FullName -Raw) } | ForEach-Object { [int]$_.testsuite.failures + [int]$_.testsuite.errors } | Measure-Object -Sum).Sum
    Write-Host "  build: $($stages['build'])  unit tests: $tests run, $failures failed"
    if ($stages["build"] -eq "FAIL") { Add-Finding "gradlew build failed; see build/verify/build.log" }
}

# 2. In-game scenarios
if (-not $SkipRuntime) {
    Write-Host "== Stage 2: in-game scenarios"
    $spec = Get-Content -LiteralPath "$PSScriptRoot\scenarios.json" -Raw -Encoding UTF8 | ConvertFrom-Json
    if ($SkipKeyInput) {
        # Key-input scenarios need the game in the foreground, so they are dropped for background runs.
        $spec.scenarios = @($spec.scenarios | Where-Object { $_.kind -ne "await-key" })
    }
    foreach ($s in $spec.scenarios) {
        Remove-Item -LiteralPath (Join-Path $run "screenshots\$($s.name).png") -ErrorAction SilentlyContinue
    }
    Remove-Item -LiteralPath $resultFile, $log -ErrorAction SilentlyContinue
    Set-Content -LiteralPath $marker -Value (($spec.scenarios | ForEach-Object { "$($_.name) $($_.kind)" }) -join "`n") -Encoding ASCII

    # The key-input step needs a world loaded, because the mod ignores K while a menu such as the
    # title screen is open. The test world is a copy of an existing save, so the real saves stay untouched.
    $worldDir = Join-Path $run "saves\$WorldName"
    if (-not (Test-Path $worldDir)) {
        Copy-Item -LiteralPath (Join-Path $run "saves\$WorldTemplate") -Destination $worldDir -Recurse
    }
    Remove-Item -LiteralPath (Join-Path $worldDir "session.lock") -ErrorAction SilentlyContinue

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
        $stages["scenarios"] = "FAIL"
        Add-Finding "client never reached the scenario start ($readyLine) within $ReadyTimeoutSec s"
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
        $deadline = (Get-Date).AddSeconds($ScenarioTimeoutSec)
        while ((Get-Date) -lt $deadline -and -not ((Test-Path $resultFile) -and (Select-String -LiteralPath $resultFile -Pattern '^END' -Quiet))) {
            Start-Sleep -Seconds 2
        }
    }

    # Stop only the game and Gradle processes that this repository started.
    Get-CimInstance Win32_Process -Filter "Name='javaw.exe' OR Name='java.exe' OR Name='cmd.exe'" |
        Where-Object { $_.CommandLine -and $_.CommandLine.Contains($repo) -and $_.CommandLine -match 'runClient|GradleWrapperMain|fabric|devlaunch|net\.minecraft' } |
        ForEach-Object { Stop-Process -Id $_.ProcessId -Force -ErrorAction SilentlyContinue }
    if (-not $gradle.HasExited) { Stop-Process -Id $gradle.Id -Force -ErrorAction SilentlyContinue }
    Remove-Item -LiteralPath $marker -ErrorAction SilentlyContinue

    $results = @{}
    if (Test-Path $resultFile) {
        foreach ($line in Get-Content -LiteralPath $resultFile) {
            $parts = $line -split ' ', 3
            if ($parts.Count -ge 2 -and $parts[0] -ne 'END') { $results[$parts[0]] = $parts }
        }
    }

    $scenarioPass = $true
    foreach ($s in $spec.scenarios) {
        $row = [ordered]@{ name = $s.name; kind = $s.kind; status = "FAIL"; detail = ""; ocrMissing = @(); stdDev = $null; ocr = "" }
        $r = $results[$s.name]
        if ($null -eq $r) {
            $row.detail = "no result reported"
        } elseif ($r[1] -ne 'PASS') {
            $row.detail = ($r[2..($r.Count - 1)] -join ' ')
        } else {
            $shot = $r[2]
            $stats = Get-ImageStats -Path $shot
            $row.stdDev = $stats.StdDev
            $row.ocr = (Get-OcrText -Path $shot)
            foreach ($key in $s.expectKeys) {
                $phrase = Get-EnglishText -Key $key -LangFile "$repo\src\main\resources\assets\keybindsgalore\lang\en_us.json"
                if (-not (Test-OcrContains -OcrText $row.ocr -Phrase $phrase)) { $row.ocrMissing += $phrase }
            }
            if ($s.PSObject.Properties['expectText']) {
                foreach ($phrase in $s.expectText) {
                    if (-not (Test-OcrContains -OcrText $row.ocr -Phrase $phrase)) { $row.ocrMissing += $phrase }
                }
            }
            if ($stats.StdDev -lt $spec.minStdDev) {
                $row.detail = "screenshot looks blank (brightness deviation $($stats.StdDev) < $($spec.minStdDev))"
            } elseif ($row.ocrMissing.Count -gt 0) {
                $row.detail = "expected text not found on screen: " + ($row.ocrMissing -join ' | ')
            } else {
                $row.status = "PASS"
                $row.detail = $shot
            }
        }
        if ($row.status -ne "PASS") { $scenarioPass = $false; Add-Finding "scenario $($s.name): $($row.detail)" }
        Write-Host ("  {0,-24} {1}  {2}" -f $s.name, $row.status, $row.detail)
        $scenarioRows.Add([pscustomobject]$row) | Out-Null
        if ($Vision -and $row.status -eq "PASS") {
            & "$PSScriptRoot\analyze-screenshot.ps1" -Path $row.detail | Out-Null
        }
    }
    $stages["scenarios"] = if ($scenarioPass) { "PASS" } else { "FAIL" }
}

# 3. Log scan
Write-Host "== Stage 3: game log scan"
# Failures are errors from this mod, mixin failures, and uncaught exceptions. Other errors, such as
# Minecraft's Realms and account lookups that fail when the test client is offline, are reported
# as information only, so a noisy but harmless launch does not block the check.
$ownErrors = @()
$otherErrors = @()
if (Test-Path $log) {
    $lines = @(Select-String -LiteralPath $log -Pattern '/ERROR\]|Mixin apply failed|Exception in thread' |
        ForEach-Object { $_.Line })
    $ownErrors = @($lines | Where-Object { $_ -match 'keybindsgalore|Mixin apply failed|Exception in thread' })
    $otherErrors = @($lines | Where-Object { $_ -notin $ownErrors })
}
$stages["log"] = if ($ownErrors.Count -eq 0) { "PASS" } else { "FAIL" }
Write-Host "  mod or mixin error lines: $($ownErrors.Count); other error lines (informational): $($otherErrors.Count)"
if ($ownErrors.Count -gt 0) { Add-Finding "game log has $($ownErrors.Count) mod or mixin error line(s), first: $($ownErrors[0])" }

# Report
$overall = if (($stages.Values | Where-Object { $_ -eq "FAIL" }).Count -eq 0) { "PASS" } else { "FAIL" }
$report = New-Object System.Text.StringBuilder
[void]$report.AppendLine("# Verification report")
[void]$report.AppendLine("")
[void]$report.AppendLine("Generated $(Get-Date -Format 'yyyy-MM-dd HH:mm:ss'). Overall: **$overall**")
[void]$report.AppendLine("")
[void]$report.AppendLine("| Stage | Result |")
[void]$report.AppendLine("|---|---|")
foreach ($k in $stages.Keys) { [void]$report.AppendLine("| $k | $($stages[$k]) |") }
[void]$report.AppendLine("")
if ($scenarioRows.Count -gt 0) {
    [void]$report.AppendLine("## Scenarios")
    [void]$report.AppendLine("")
    foreach ($row in $scenarioRows) {
        [void]$report.AppendLine("### $($row.name) - $($row.status)")
        [void]$report.AppendLine("")
        [void]$report.AppendLine("- kind: $($row.kind), brightness deviation: $($row.stdDev)")
        [void]$report.AppendLine("- detail: $($row.detail)")
        [void]$report.AppendLine("")
        [void]$report.AppendLine("OCR text read from the screenshot:")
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
Write-FileWithRetry -Path "$out\results.json" -Content ([pscustomobject]@{ overall = $overall; stages = $stages; scenarios = $scenarioRows } | ConvertTo-Json -Depth 5)

Write-Host ""
Write-Host "Overall: $overall   (report: build/verify/report.md)"
if ($overall -eq "PASS") { exit 0 } else { exit 1 }
