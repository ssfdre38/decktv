$ErrorActionPreference = "Stop"

$Root = Split-Path -Parent $MyInvocation.MyCommand.Path
$Sdk = "$env:LOCALAPPDATA\Android\Sdk"
$BuildTools = "$Sdk\build-tools\34.0.0"
$AndroidJar = "$Sdk\platforms\android-34\android.jar"
$JavaBin = "C:\Program Files\Java\jdk-17\bin"
if (-not (Test-Path "$JavaBin\javac.exe")) {
    $JavaBin = "$env:JAVA_HOME\bin"
}

$BuildDir = Join-Path $Root "build"
$ObjDir = Join-Path $BuildDir "obj"
$GenDir = Join-Path $BuildDir "gen"
$ResCompiled = Join-Path $BuildDir "res_compiled"
$DexDir = Join-Path $BuildDir "dex"
$DrawableDir = Join-Path $Root "res\drawable-xhdpi"

New-Item -ItemType Directory -Force -Path $BuildDir, $ObjDir, $GenDir, $ResCompiled, $DexDir, $DrawableDir | Out-Null

# 1. Generate crisp TV banner (320x180) and app icon (192x192) PNGs via System.Drawing
Add-Type -AssemblyName System.Drawing

function New-DeckAssets {
    # TV Banner 320x180
    $bmp = New-Object System.Drawing.Bitmap(320, 180)
    $g = [System.Drawing.Graphics]::FromImage($bmp)
    $g.SmoothingMode = [System.Drawing.Drawing2D.SmoothingMode]::AntiAlias
    $g.TextRenderingHint = [System.Drawing.Text.TextRenderingHint]::AntiAliasGridFit

    $rect = New-Object System.Drawing.Rectangle(0, 0, 320, 180)
    $bgBrush = New-Object System.Drawing.Drawing2D.LinearGradientBrush(
        $rect,
        [System.Drawing.Color]::FromArgb(255, 10, 16, 30),
        [System.Drawing.Color]::FromArgb(255, 14, 34, 56),
        35
    )
    $g.FillRectangle($bgBrush, $rect)

    # Subtle accent bar on left
    $accentBrush = New-Object System.Drawing.SolidBrush([System.Drawing.Color]::FromArgb(255, 34, 211, 238))
    $g.FillRectangle($accentBrush, 24, 52, 6, 76)

    # Grid icon glyph
    $cardBrush = New-Object System.Drawing.SolidBrush([System.Drawing.Color]::FromArgb(45, 34, 211, 238))
    $pen = New-Object System.Drawing.Pen([System.Drawing.Color]::FromArgb(220, 34, 211, 238), 2.5)
    $g.FillRectangle($cardBrush, 224, 48, 32, 32)
    $g.DrawRectangle($pen, 224, 48, 32, 32)
    $g.FillRectangle($cardBrush, 264, 48, 32, 32)
    $g.DrawRectangle($pen, 264, 48, 32, 32)
    $g.FillRectangle($cardBrush, 224, 88, 72, 32)
    $g.DrawRectangle($pen, 224, 88, 72, 32)

    $titleFont = New-Object System.Drawing.Font("Segoe UI", 28, [System.Drawing.FontStyle]::Bold)
    $subFont = New-Object System.Drawing.Font("Segoe UI", 10, [System.Drawing.FontStyle]::Bold)
    $whiteBrush = New-Object System.Drawing.SolidBrush([System.Drawing.Color]::FromArgb(255, 248, 250, 252))
    $cyanBrush = New-Object System.Drawing.SolidBrush([System.Drawing.Color]::FromArgb(255, 56, 189, 248))

    $g.DrawString("DeckTV", $titleFont, $whiteBrush, 42, 48)
    $g.DrawString("POWER-USER LAUNCHER", $subFont, $cyanBrush, 44, 102)

    $bmp.Save((Join-Path $DrawableDir "tv_banner.png"), [System.Drawing.Imaging.ImageFormat]::Png)
    $g.Dispose()
    $bmp.Dispose()

    # App Icon 192x192
    $ibmp = New-Object System.Drawing.Bitmap(192, 192)
    $ig = [System.Drawing.Graphics]::FromImage($ibmp)
    $ig.SmoothingMode = [System.Drawing.Drawing2D.SmoothingMode]::AntiAlias
    $irect = New-Object System.Drawing.Rectangle(0, 0, 192, 192)
    $ibg = New-Object System.Drawing.Drawing2D.LinearGradientBrush(
        $irect,
        [System.Drawing.Color]::FromArgb(255, 10, 16, 30),
        [System.Drawing.Color]::FromArgb(255, 14, 52, 74),
        45
    )
    $ig.FillRectangle($ibg, $irect)
    $ipen = New-Object System.Drawing.Pen([System.Drawing.Color]::FromArgb(255, 34, 211, 238), 6)
    $icard = New-Object System.Drawing.SolidBrush([System.Drawing.Color]::FromArgb(55, 34, 211, 238))
    $ig.FillRectangle($icard, 36, 38, 52, 48)
    $ig.DrawRectangle($ipen, 36, 38, 52, 48)
    $ig.FillRectangle($icard, 104, 38, 52, 48)
    $ig.DrawRectangle($ipen, 104, 38, 52, 48)
    $ig.FillRectangle($icard, 36, 102, 120, 50)
    $ig.DrawRectangle($ipen, 36, 102, 120, 50)

    $ibmp.Save((Join-Path $DrawableDir "app_icon.png"), [System.Drawing.Imaging.ImageFormat]::Png)
    $ig.Dispose()
    $ibmp.Dispose()
}

Write-Host "[1/6] Generating TV banner & icon assets..."
New-DeckAssets

Write-Host "[2/6] Compiling resources with aapt2..."
& "$BuildTools\aapt2.exe" compile --dir (Join-Path $Root "res") -o (Join-Path $ResCompiled "resources.zip")
if ($LASTEXITCODE -ne 0) { throw "aapt2 compile failed" }

$UnsignedApk = Join-Path $BuildDir "decktv-unsigned.apk"
& "$BuildTools\aapt2.exe" link `
    -I $AndroidJar `
    --manifest (Join-Path $Root "AndroidManifest.xml") `
    --java $GenDir `
    -o $UnsignedApk `
    (Join-Path $ResCompiled "resources.zip")
if ($LASTEXITCODE -ne 0) { throw "aapt2 link failed" }

Write-Host "[3/6] Compiling Java sources..."
Remove-Item -Recurse -Force $ObjDir -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Force -Path $ObjDir | Out-Null
$JavaFiles = @(Get-ChildItem -Path (Join-Path $Root "src"), $GenDir -Filter "*.java" -Recurse | Select-Object -ExpandProperty FullName)
& "$JavaBin\javac.exe" -encoding UTF-8 --release 11 -classpath $AndroidJar -d $ObjDir $JavaFiles
if ($LASTEXITCODE -ne 0) { throw "javac failed" }

Write-Host "[4/6] Dexing with d8..."
$ClassesJar = Join-Path $BuildDir "classes.jar"
& "$JavaBin\jar.exe" cf $ClassesJar -C $ObjDir .
if ($LASTEXITCODE -ne 0) { throw "jar cf failed" }
& "$BuildTools\d8.bat" --lib $AndroidJar --min-api 28 --output $DexDir $ClassesJar
if ($LASTEXITCODE -ne 0) { throw "d8 failed" }

Write-Host "[5/6] Packaging classes.dex & zipalign..."
Push-Location $DexDir
& "$JavaBin\jar.exe" uf $UnsignedApk classes.dex
if ($LASTEXITCODE -ne 0) { Pop-Location; throw "jar uf failed" }
Pop-Location

$AlignedApk = Join-Path $BuildDir "decktv-aligned.apk"
& "$BuildTools\zipalign.exe" -f 4 $UnsignedApk $AlignedApk
if ($LASTEXITCODE -ne 0) { throw "zipalign failed" }

Write-Host "[6/6] Signing APK..."
$Keystore = Join-Path $BuildDir "debug.keystore"
if (-not (Test-Path $Keystore)) {
    & "$JavaBin\keytool.exe" -genkeypair -v -keystore $Keystore -storepass android -alias androiddebugkey -keypass android -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=DeckTV,O=Android,C=US" | Out-Null
    if ($LASTEXITCODE -ne 0) { throw "keytool failed" }
}

$FinalApk = Join-Path $BuildDir "DeckTV.apk"
& "$BuildTools\apksigner.bat" sign --ks $Keystore --ks-pass pass:android --key-pass pass:android --ks-key-alias androiddebugkey --out $FinalApk $AlignedApk
if ($LASTEXITCODE -ne 0) { throw "apksigner failed" }

$sizeKb = [Math]::Round((Get-Item $FinalApk).Length / 1024, 1)
Write-Host "SUCCESS: Built $FinalApk ($sizeKb KB)"
