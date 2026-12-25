# Sends a screenshot to a vision-capable model (qwen3.8-flash via the opencode-go key) and
# prints what it sees. Used to verify Minecraft UI screens autonomously.
param(
    [Parameter(Mandatory = $true)][string]$Path,
    [string]$Question = "This is a screenshot of a Minecraft mod screen. Describe what you see: any title text, any list rows and their labels, and any obvious rendering problems such as blank areas, overlapping text, or text cut off at the edges."
)

$ErrorActionPreference = "Stop"

# Optional: the OCR and pixel checks in verify.ps1 need no key. This step needs one, supplied through
# the KBG_VISION_KEY environment variable, and is skipped with a message when it is absent.
$key = $env:KBG_VISION_KEY
if (-not $key) {
    Write-Host "Vision check skipped: set KBG_VISION_KEY to an API key to enable it."
    exit 0
}

Add-Type -AssemblyName System.Drawing
$src = [System.Drawing.Image]::FromFile((Resolve-Path $Path))
$outPath = "$env:TEMP\kbg-shot.png"
if ($src.Width -gt 1280) {
    $nw = 1280
    $nh = [int][Math]::Round($src.Height * 1280.0 / $src.Width)
    $bmp = New-Object System.Drawing.Bitmap $nw, $nh
    $g = [System.Drawing.Graphics]::FromImage($bmp)
    $g.InterpolationMode = [System.Drawing.Drawing2D.InterpolationMode]::HighQualityBicubic
    $g.DrawImage($src, 0, 0, $nw, $nh)
    $g.Dispose()
    $bmp.Save($outPath, [System.Drawing.Imaging.ImageFormat]::Png)
    $bmp.Dispose()
} else {
    $outPath = (Resolve-Path $Path).Path
}
$src.Dispose()

$b64 = [Convert]::ToBase64String([IO.File]::ReadAllBytes($outPath))

$body = @{
    model = "qwen3.8-flash"
    max_tokens = 400
    messages = @(
        @{
            role = "user"
            content = @(
                @{ type = "text"; text = $Question },
                @{ type = "image"; source = @{ type = "base64"; media_type = "image/png"; data = $b64 } }
            )
        }
    )
} | ConvertTo-Json -Depth 8 -Compress

[IO.File]::WriteAllText("$env:TEMP\kbg-vis-body.json", $body, (New-Object System.Text.UTF8Encoding($false)))

$resp = curl.exe -s -X POST `
    -H "Authorization: Bearer $key" `
    -H "x-opencode-session: visual-check-$(Get-Random)" `
    -H "User-Agent: keybindsgalore-visual-check/1.0" `
    -H "Content-Type: application/json" `
    -H "anthropic-version: 2023-06-01" `
    -d "@$env:TEMP\kbg-vis-body.json" `
    "https://opencode.ai/inference/go/anthropic/v1/messages"

$json = $resp | ConvertFrom-Json
$json.content | ForEach-Object {
    if ($_.text) { Write-Output $_.text }
    elseif ($_.thinking) { Write-Output ("[thinking] " + $_.thinking) }
}
