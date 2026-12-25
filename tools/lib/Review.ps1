# Visual review of one screenshot by a vision-capable model, through the OpenCode CLI that is already signed
# in on this machine. Dot-source from tools/verify.ps1.
#
# Why this exists: OCR can only confirm that words are present. It cannot tell that a label runs past the
# edge of its row or overlaps its neighbour. A vision model can, so every screenshot is also reviewed.

$script:DefaultReviewModel = "opencode-go/kimi-k3.1-pro-fast"

# Returns [pscustomobject]@{ ok; problems; labelsVisible; raw }.
# ok is $false when the model reports a defect, or when its answer cannot be read. Both count as a failure,
# because an unreadable review must not be mistaken for a pass.
function Invoke-VisualReview {
    param(
        [Parameter(Mandatory)][string]$ImagePath,
        [Parameter(Mandatory)][string]$StepKind,
        [string[]]$ExpectedLabels = @(),
        [string]$Model = $script:DefaultReviewModel
    )
    $labels = if ($ExpectedLabels.Count -gt 0) { ($ExpectedLabels -join "; ") } else { "none listed" }
    $prompt = @(
        "You are checking one screenshot of KeybindsGalore, a Minecraft mod that shows keybind conflict menus.",
        "Screen type: $StepKind.",
        "Action labels that should be visible on this screen: $labels.",
        "Look at the image and report only real layout defects: text cut off by the window or box edge,",
        "text running outside its row or box, labels overlapping each other, unreadable text, a blank or",
        "missing screen, or a raw translation key such as keybindsgalore.something.",
        "Do not report style preferences.",
        "Reply with ONLY one JSON object and no other text, in this form:",
        '{"ok": true, "problems": [], "labelsVisible": []}',
        "Set ok to false if there is any defect. In problems, describe each defect in a few words.",
        "In labelsVisible, list the action labels you can read in full."
    ) -join " "

    # The CLI writes its answer to the error stream in some versions, so both streams are captured.
    # Under "Stop", PowerShell turns the CLI's stderr lines into a terminating error, so relax it for this call.
    $previousPreference = $ErrorActionPreference
    $ErrorActionPreference = "Continue"
    try {
        $reply = & opencode run -m $Model -f $ImagePath $prompt 2>&1 | ForEach-Object { "$_" }
    } finally {
        $ErrorActionPreference = $previousPreference
    }
    $text = (($reply -join "`n") -replace "\x1b\[[0-9;]*[A-Za-z]", "")
    $match = [regex]::Match($text, '\{[\s\S]*\}')
    if (-not $match.Success) {
        return [pscustomobject]@{ ok = $false; problems = @("review reply had no JSON object"); labelsVisible = @(); raw = $text }
    }
    try {
        $parsed = $match.Value | ConvertFrom-Json
        [pscustomobject]@{
            ok            = [bool]$parsed.ok
            problems      = @($parsed.problems | Where-Object { $_ })
            labelsVisible = @($parsed.labelsVisible | Where-Object { $_ })
            raw           = $text
        }
    } catch {
        [pscustomobject]@{ ok = $false; problems = @("review reply was not valid JSON"); labelsVisible = @(); raw = $text }
    }
}
