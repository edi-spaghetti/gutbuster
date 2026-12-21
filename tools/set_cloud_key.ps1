# Copies the Anthropic API key for the cloud text reader from this PC's Credential Manager to the home server, where the
# reader service reads it (/etc/gutbuster-parse.env, root only), and restarts the service. The key is never printed or
# put on a command line: it goes to the server over ssh's input.
#
# Store the key first, in a terminal of your own (it asks for the key without showing it):
#     cmdkey /generic:gutbuster/anthropic-api-key /user:api /pass
# Then: powershell -ExecutionPolicy Bypass -File tools\set_cloud_key.ps1 [-Server robobutler]
param([string]$Server = 'robobutler', [string]$Target = 'gutbuster/anthropic-api-key')
$ErrorActionPreference = 'Stop'

Add-Type -Namespace Gutbuster -Name Cred -MemberDefinition @'
[DllImport("advapi32.dll", CharSet=CharSet.Unicode, SetLastError=true)]
public static extern bool CredRead(string target, int type, int flags, out IntPtr cred);
[DllImport("advapi32.dll")] public static extern void CredFree(IntPtr cred);
'@
function Get-Secret([string]$Name) {
    $p = [IntPtr]::Zero
    if (-not [Gutbuster.Cred]::CredRead($Name, 1, 0, [ref]$p)) { return $null }
    try {
        # CREDENTIALW: Flags, Type, TargetName*, Comment*, LastWritten(8), BlobSize, Blob*
        $off = 8 + [IntPtr]::Size * 2 + 8
        $size = [Runtime.InteropServices.Marshal]::ReadInt32($p, $off)
        $blob = [Runtime.InteropServices.Marshal]::ReadIntPtr($p, $off + 8)
        return [Runtime.InteropServices.Marshal]::PtrToStringUni($blob, $size / 2)
    } finally { [Gutbuster.Cred]::CredFree($p) }
}

$key = Get-Secret $Target
if (-not $key) { Write-Host "No key in Credential Manager under $Target. Store it with: cmdkey /generic:$Target /user:api /pass"; exit 1 }
$key = $key.Trim()
if ($key -notmatch '^sk-ant-[A-Za-z0-9_\-]+$') { Write-Host "The stored value doesn't look like an Anthropic API key (sk-ant-...). Store it again."; exit 1 }

# Windows PowerShell mangles double quotes in arguments to ssh, so the server-side script travels base64-encoded
$script = 'umask 077; read -r k; k=$(printf %s "$k" | tr -d "\r\357\273\277"); printf "ANTHROPIC_API_KEY=%s\n" "$k" | sudo tee /etc/gutbuster-parse.env >/dev/null && sudo chmod 600 /etc/gutbuster-parse.env && sudo systemctl restart gutbuster-parse && echo saved'
$remote = 'eval $(echo ' + [Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes($script)) + ' | base64 -d)'
# no byte-order mark in front of what is piped to ssh (a BOM made the first key invalid)
$OutputEncoding = New-Object System.Text.UTF8Encoding $false
$out = $key | ssh -o ConnectTimeout=10 $Server $remote
$key = $null
if ($out -match 'saved') { Write-Host "Key saved on $Server and the reader restarted." } else { Write-Host "Saving on $Server failed: $out"; exit 1 }
