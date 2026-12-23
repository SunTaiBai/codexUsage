# Compatibility entry point for an already assembled release.
[CmdletBinding()]
param([switch]$CheckOnly)
& "$PSScriptRoot/build-release.ps1" -SignOnly -CheckOnly:$CheckOnly
