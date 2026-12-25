# Real operating-system key input for the harness. Dot-source from tools/verify.ps1.
# Sends hardware scancodes to the foreground window, so the game receives the same input a player's
# keyboard produces. Nothing is injected into the mod.

Add-Type -TypeDefinition @"
using System;
using System.Runtime.InteropServices;
public static class KbgInput {
    [DllImport("user32.dll")] public static extern bool SetForegroundWindow(IntPtr hWnd);
    [DllImport("user32.dll")] public static extern IntPtr GetForegroundWindow();
    [DllImport("user32.dll")] public static extern void keybd_event(byte bVk, byte bScan, uint dwFlags, UIntPtr dwExtraInfo);
    public const uint KEYEVENTF_KEYUP = 0x0002;
    public const uint KEYEVENTF_SCANCODE = 0x0008;
    public const byte VK_MENU = 0x12;
}
"@

# Virtual-key code VK_K (0x4B) and scancode set 1 for the letter K.
$script:VirtualKeyK = [byte]0x4B
$script:ScanCodeK = [byte]0x25

function Get-MinecraftWindow {
    param([string]$RepoRoot)
    $gameProcesses = Get-CimInstance Win32_Process -Filter "Name='javaw.exe' OR Name='java.exe'" |
        Where-Object { $_.CommandLine -and $_.CommandLine.Contains($RepoRoot) }
    foreach ($p in $gameProcesses) {
        $proc = Get-Process -Id $p.ProcessId -ErrorAction SilentlyContinue
        if ($proc -and $proc.MainWindowHandle -ne [IntPtr]::Zero -and $proc.MainWindowTitle -like 'Minecraft*') {
            return $proc
        }
    }
    $null
}

function Set-GameFocus {
    param([Parameter(Mandatory)][System.Diagnostics.Process]$Window)
    # Windows only lets a process take focus after it has received input. A harmless Alt tap first
    # satisfies that rule, which is the standard workaround for SetForegroundWindow.
    [KbgInput]::keybd_event([KbgInput]::VK_MENU, 0, 0, [UIntPtr]::Zero)
    [KbgInput]::keybd_event([KbgInput]::VK_MENU, 0, [KbgInput]::KEYEVENTF_KEYUP, [UIntPtr]::Zero)
    [void][KbgInput]::SetForegroundWindow($Window.MainWindowHandle)
    Start-Sleep -Milliseconds 400
    [KbgInput]::GetForegroundWindow() -eq $Window.MainWindowHandle
}

function Send-KeyTap {
    param([byte]$VirtualKey, [byte]$ScanCode)
    [KbgInput]::keybd_event($VirtualKey, $ScanCode, 0, [UIntPtr]::Zero)
    Start-Sleep -Milliseconds 120
    [KbgInput]::keybd_event($VirtualKey, $ScanCode, [KbgInput]::KEYEVENTF_KEYUP, [UIntPtr]::Zero)
}
