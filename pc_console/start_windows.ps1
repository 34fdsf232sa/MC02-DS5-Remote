param(
    [ValidateSet("udp", "demo", "serial", "idle")]
    [string]$Mode = "udp",
    [string]$HostAddr = "127.0.0.1",
    [int]$Port = 8765,
    [string]$PicoHost = "192.168.4.1",
    [int]$PicoPort = 14550,
    [string]$SerialPort = "",
    [int]$Baud = 921600,
    [switch]$NoBrowser,
    [switch]$TcpCli,
    [switch]$Vofa,
    [string]$VofaProto = "justfloat",
    [string]$PlotJuggler = "",
    [string]$WpmUrl = "",
    [switch]$WpmAuto
)

$ErrorActionPreference = "Stop"
Set-Location $PSScriptRoot

$pyCmd = $null
if (Get-Command py -ErrorAction SilentlyContinue) {
    try { & py -3 -c "import sys; assert sys.version_info >= (3, 8)" 2>$null; if ($LASTEXITCODE -eq 0) { $pyCmd = @("py", "-3") } } catch {}
}
if (-not $pyCmd -and (Get-Command python -ErrorAction SilentlyContinue)) {
    try { & python -c "import sys; assert sys.version_info >= (3, 8)" 2>$null; if ($LASTEXITCODE -eq 0) { $pyCmd = @("python") } } catch {}
}
if (-not $pyCmd) {
    Write-Error "Python 3.8+ not found in PATH."
    exit 1
}

$argsList = @(
    "-m", "mc02_console",
    "--host", $HostAddr,
    "--port", "$Port",
    "--mode", $Mode,
    "--pico-host", $PicoHost,
    "--pico-port", "$PicoPort",
    "--baud", "$Baud"
)
if ($SerialPort) { $argsList += @("--serial-port", $SerialPort) }
if ($NoBrowser) { $argsList += "--no-browser" }
if ($TcpCli) { $argsList += "--enable-tcp-cli" }
if ($Vofa) { $argsList += @("--enable-vofa", "--vofa-proto", $VofaProto) }
if ($PlotJuggler) { $argsList += @("--plotjuggler", $PlotJuggler) }
if ($WpmUrl) { $argsList += @("--wpm-url", $WpmUrl) }
if ($WpmAuto) { $argsList += "--wpm-auto" }

if ($pyCmd.Length -gt 1) {
    & $pyCmd[0] $pyCmd[1] @argsList
} else {
    & $pyCmd[0] @argsList
}
