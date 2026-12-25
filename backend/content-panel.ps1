param([switch]$Configure)

$ErrorActionPreference = 'Stop'
$panel = $env:SIRIUS_CONTENT_BASE_URL
$file = Join-Path $PSScriptRoot 'data\panel-code.dpapi'

if ($Configure) {
    if (-not $panel) { $panel = Read-Host 'Organizer panel base URL (HTTPS)' }
    $uri = $null
    if (-not [Uri]::TryCreate($panel, [UriKind]::Absolute, [ref]$uri) -or
        $uri.Scheme -ne 'https' -or -not $uri.Host -or $uri.UserInfo -or $uri.Query -or $uri.Fragment) {
        throw 'Enter an HTTPS base URL without credentials, query, or fragment.'
    }
    $panel = $uri.AbsoluteUri.TrimEnd('/') -replace '/admin(/login)?$', ''
    Add-Type -AssemblyName System.Windows.Forms
    [System.Windows.Forms.Application]::EnableVisualStyles()
    $form = [System.Windows.Forms.Form]::new()
    $form.Text = 'Sirius.Biotech — подключение панели'
    $form.StartPosition = 'CenterScreen'
    $form.FormBorderStyle = 'FixedDialog'
    $form.MaximizeBox = $false
    $form.MinimizeBox = $false
    $form.TopMost = $true
    $form.ClientSize = [Drawing.Size]::new(490, 218)
    $form.Font = [Drawing.Font]::new('Segoe UI', 10)
    $label = [Windows.Forms.Label]::new()
    $label.SetBounds(20, 14, 450, 48)
    $label.Text = "Код организатора с правами «Только просмотр»`r`n$panel/admin"
    $box = [Windows.Forms.TextBox]::new()
    $box.UseSystemPasswordChar = $true
    $box.SetBounds(20, 65, 450, 30)
    $note = [Windows.Forms.Label]::new()
    $note.SetBounds(20, 106, 450, 52)
    $note.Text = 'Код будет зашифрован для вашей учётной записи Windows и использован сервером при следующих запусках.'
    $save = [Windows.Forms.Button]::new()
    $save.SetBounds(215, 167, 145, 34)
    $save.Text = 'Подключить'
    $save.Enabled = $false
    $save.DialogResult = 'OK'
    $box.Add_TextChanged({ $save.Enabled = -not [string]::IsNullOrWhiteSpace($box.Text) })
    $cancel = [Windows.Forms.Button]::new()
    $cancel.SetBounds(370, 167, 100, 34)
    $cancel.Text = 'Отмена'
    $cancel.DialogResult = 'Cancel'
    $form.AcceptButton = $save
    $form.CancelButton = $cancel
    $form.Controls.AddRange(@($label,$box,$note,$save,$cancel))
    $form.Add_Shown({ $form.Activate(); $box.Focus() | Out-Null })
    try {
        if ($form.ShowDialog() -ne 'OK') { Write-Output 'Cancelled'; return }
        $payload = @{url=$panel;code=$box.Text.Trim()} | ConvertTo-Json -Compress
        $secret = ConvertTo-SecureString -String $payload -AsPlainText -Force
        $box.Clear()
        [IO.Directory]::CreateDirectory((Split-Path -Parent $file)) | Out-Null
        [IO.File]::WriteAllText($file, (ConvertFrom-SecureString $secret))
        Write-Output 'Saved'
    } finally {
        if ($secret) { $secret.Dispose() }
        $form.Dispose()
    }
    return
}

# Keep the code bound to the address saved with it, even if the environment changes.
if ((Test-Path -LiteralPath $file) -and -not $env:SIRIUS_CONTENT_ADMIN_CODE) {
    $secret = ConvertTo-SecureString ([IO.File]::ReadAllText($file))
    try {
        $saved = [System.Net.NetworkCredential]::new('', $secret).Password | ConvertFrom-Json
        if (-not $panel -or $panel.TrimEnd('/') -ceq $saved.url) {
            $env:SIRIUS_CONTENT_BASE_URL = $saved.url
            $env:SIRIUS_CONTENT_ADMIN_CODE = $saved.code
        }
    } finally {
        $secret.Dispose()
    }
}
