# Kept for compatibility. The visual check is now part of tools/verify.ps1, which runs the same
# in-game scenarios plus the input and log checks. This wrapper runs only the in-game stage.
& "$PSScriptRoot\verify.ps1" -SkipBuild @args
exit $LASTEXITCODE
