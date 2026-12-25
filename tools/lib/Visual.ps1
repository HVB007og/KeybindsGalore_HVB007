# Shared helpers for the visual test harness. Dot-source from tools/verify.ps1.
# Everything here runs locally: Windows OCR for text, System.Drawing for pixel statistics.

Add-Type -AssemblyName System.Drawing
Add-Type -AssemblyName System.Runtime.WindowsRuntime
$null = [Windows.Storage.StorageFile, Windows.Storage, ContentType = WindowsRuntime]
$null = [Windows.Graphics.Imaging.BitmapDecoder, Windows.Foundation, ContentType = WindowsRuntime]
$null = [Windows.Media.Ocr.OcrEngine, Windows.Foundation, ContentType = WindowsRuntime]

$script:AsTaskOperation = ([System.WindowsRuntimeSystemExtensions].GetMethods() |
    Where-Object { $_.Name -eq 'AsTask' -and $_.GetParameters().Count -eq 1 -and
        $_.GetParameters()[0].ParameterType.Name -eq 'IAsyncOperation`1' })[0]

function Wait-WinRT {
    param($Operation, [type]$ResultType)
    $task = $script:AsTaskOperation.MakeGenericMethod($ResultType).Invoke($null, @($Operation))
    $task.Wait()
    $task.Result
}

function Get-OcrText {
    param([Parameter(Mandatory)][string]$Path)
    $full = (Resolve-Path -LiteralPath $Path).Path
    $file = Wait-WinRT ([Windows.Storage.StorageFile]::GetFileFromPathAsync($full)) ([Windows.Storage.StorageFile])
    $stream = Wait-WinRT ($file.OpenAsync([Windows.Storage.FileAccessMode]::Read)) ([Windows.Storage.Streams.IRandomAccessStream])
    $decoder = Wait-WinRT ([Windows.Graphics.Imaging.BitmapDecoder]::CreateAsync($stream)) ([Windows.Graphics.Imaging.BitmapDecoder])
    $bitmap = Wait-WinRT ($decoder.GetSoftwareBitmapAsync()) ([Windows.Graphics.Imaging.SoftwareBitmap])
    $engine = [Windows.Media.Ocr.OcrEngine]::TryCreateFromUserProfileLanguages()
    if ($null -eq $engine) { throw "Windows OCR has no installed language for this user profile." }
    $result = Wait-WinRT ($engine.RecognizeAsync($bitmap)) ([Windows.Media.Ocr.OcrResult])
    $stream.Dispose()
    $result.Text
}

# Letters and digits only, lower-cased, so OCR punctuation and spacing noise do not break matching.
function Get-Comparable {
    param([string]$Text)
    ($Text.ToLowerInvariant() -replace '[^a-z0-9]', '')
}

function Get-EditDistance {
    param([string]$A, [string]$B)
    $prev = 0..$B.Length
    for ($i = 1; $i -le $A.Length; $i++) {
        $cur = New-Object int[] ($B.Length + 1)
        $cur[0] = $i
        for ($j = 1; $j -le $B.Length; $j++) {
            $cost = if ($A[$i - 1] -eq $B[$j - 1]) { 0 } else { 1 }
            $cur[$j] = [Math]::Min([Math]::Min($prev[$j] + 1, $cur[$j - 1] + 1), $prev[$j - 1] + $cost)
        }
        $prev = $cur
    }
    $prev[$B.Length]
}

# OCR misreads a letter here and there ("keg" for "key", "Inspect" for "Inspector"), so a phrase counts
# as found when some run of consecutive OCR words is at least 80% similar to it. The comparison ignores
# case, spacing, and punctuation, so only the letters and digits matter.
function Test-OcrContains {
    param([string]$OcrText, [string]$Phrase, [double]$MinSimilarity = 0.8)
    $target = Get-Comparable $Phrase
    if ($target.Length -eq 0) { return $true }
    $words = @(($OcrText -split '\s+') | ForEach-Object { Get-Comparable $_ } | Where-Object { $_.Length -gt 0 })
    $targetWords = @($Phrase -split '\s+' | Where-Object { (Get-Comparable $_).Length -gt 0 }).Count
    for ($size = [Math]::Max(1, $targetWords - 1); $size -le $targetWords + 1; $size++) {
        for ($start = 0; $start + $size -le $words.Count; $start++) {
            $window = -join $words[$start..($start + $size - 1)]
            # A line cut off at the screen edge matches a prefix of the phrase, so compare against both.
            $prefixLength = [Math]::Min($target.Length, $window.Length + 3)
            foreach ($candidate in @($target, $target.Substring(0, $prefixLength))) {
                $longest = [Math]::Max($window.Length, $candidate.Length)
                $similarity = 1 - ((Get-EditDistance $window $candidate) / $longest)
                if ($similarity -ge $MinSimilarity) { return $true }
            }
        }
    }
    $false
}

function Get-EnglishText {
    param([Parameter(Mandatory)][string]$Key, [Parameter(Mandatory)][string]$LangFile)
    $lang = Get-Content -LiteralPath $LangFile -Raw -Encoding UTF8 | ConvertFrom-Json
    $value = $lang.PSObject.Properties[$Key]
    if ($null -eq $value) { throw "Translation key not found in en_us.json: $Key" }
    $value.Value
}

# Samples the image on a grid and returns its size and the standard deviation of brightness.
# A blank, black, or single-colour frame has a near-zero deviation, so this catches a frame where the
# screen failed to draw without needing to know what the screen should look like.
function Get-ImageStats {
    param([Parameter(Mandatory)][string]$Path)
    $bitmap = [System.Drawing.Bitmap]::FromFile((Resolve-Path -LiteralPath $Path).Path)
    try {
        $step = [Math]::Max(1, [int]($bitmap.Width / 120))
        $values = New-Object System.Collections.Generic.List[double]
        for ($y = 0; $y -lt $bitmap.Height; $y += $step) {
            for ($x = 0; $x -lt $bitmap.Width; $x += $step) {
                $c = $bitmap.GetPixel($x, $y)
                $values.Add(0.299 * $c.R + 0.587 * $c.G + 0.114 * $c.B)
            }
        }
        $mean = ($values | Measure-Object -Average).Average
        $variance = 0.0
        foreach ($v in $values) { $variance += ($v - $mean) * ($v - $mean) }
        [pscustomobject]@{
            Width  = $bitmap.Width
            Height = $bitmap.Height
            StdDev = [Math]::Round([Math]::Sqrt($variance / $values.Count), 2)
        }
    } finally {
        $bitmap.Dispose()
    }
}
