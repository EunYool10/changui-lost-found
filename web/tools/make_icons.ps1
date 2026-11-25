# Makes the web/install-page app icon PNGs (same shape as the Android launcher icon).
# Usage: powershell -ExecutionPolicy Bypass -File web/tools/make_icons.ps1
Add-Type -AssemblyName System.Drawing
$out = Join-Path $PSScriptRoot '..\icons'
New-Item -ItemType Directory -Force $out | Out-Null
$blue = [System.Drawing.Color]::FromArgb(255, 0x1F, 0x57, 0xB5)

function Draw-Icon([int]$size, [string]$file, [bool]$rounded, [double]$glyphScale) {
  $bmp = New-Object System.Drawing.Bitmap $size, $size
  $g = [System.Drawing.Graphics]::FromImage($bmp)
  $g.SmoothingMode = 'AntiAlias'
  $g.Clear([System.Drawing.Color]::Transparent)
  $u = $size / 108.0
  $brush = New-Object System.Drawing.SolidBrush $blue
  if ($rounded) {
    $r = 24 * $u
    $path = New-Object System.Drawing.Drawing2D.GraphicsPath
    $path.AddArc(0, 0, 2 * $r, 2 * $r, 180, 90)
    $path.AddArc($size - 2 * $r, 0, 2 * $r, 2 * $r, 270, 90)
    $path.AddArc($size - 2 * $r, $size - 2 * $r, 2 * $r, 2 * $r, 0, 90)
    $path.AddArc(0, $size - 2 * $r, 2 * $r, 2 * $r, 90, 90)
    $path.CloseFigure()
    $g.FillPath($brush, $path)
  } else {
    $g.FillRectangle($brush, 0, 0, $size, $size)
  }
  # Magnifier: 108-unit coordinates scaled by glyphScale around the center
  $s = $u * $glyphScale
  $cx = $size / 2.0
  $ox = $cx - 53.5 * $s
  $oy = $cx - 52.5 * $s
  $pen = New-Object System.Drawing.Pen ([System.Drawing.Color]::White), (6 * $s)
  $g.DrawEllipse($pen, [single]($ox + 33 * $s), [single]($oy + 32 * $s), [single](32 * $s), [single](32 * $s))
  $pen2 = New-Object System.Drawing.Pen ([System.Drawing.Color]::White), (7.5 * $s)
  $pen2.StartCap = 'Round'
  $pen2.EndCap = 'Round'
  $g.DrawLine($pen2, [single]($ox + 61 * $s), [single]($oy + 60 * $s), [single]($ox + 74 * $s), [single]($oy + 73 * $s))
  $bmp.Save((Join-Path $out $file), [System.Drawing.Imaging.ImageFormat]::Png)
  $g.Dispose()
  $bmp.Dispose()
}

Draw-Icon 192 'icon-192.png' $true 1.35
Draw-Icon 512 'icon-512.png' $true 1.35
Draw-Icon 512 'maskable-512.png' $false 1.1
Draw-Icon 180 'apple-touch-icon.png' $false 1.35
Draw-Icon 32 'favicon-32.png' $true 1.35
Write-Output 'icons done'
