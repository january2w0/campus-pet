$ErrorActionPreference = 'Stop'

$project = (Resolve-Path -LiteralPath $PSScriptRoot).ProviderPath
$target = Join-Path $project 'target'
$distribution = Join-Path $target 'windows'
$installed = Join-Path $distribution 'CampusPet'
$launcher = Join-Path $installed 'CampusPet.exe'
$jpackage = (Get-Command jpackage.exe -ErrorAction Stop).Source

function Get-BuildDirectory([string] $Path, [string] $Parent) {
    $folder = Get-Item -LiteralPath $Path -Force
    if (!$folder.PSIsContainer -or $folder.Parent.FullName -ne $Parent -or
        ($folder.Attributes -band [IO.FileAttributes]::ReparsePoint)) {
        throw "예상한 빌드 폴더가 아닙니다. $Path"
    }
    return $folder.FullName
}

function Assert-LauncherClosed {
    $open = Get-Process -Name CampusPet -ErrorAction SilentlyContinue |
        Where-Object { $_.Path -eq $launcher }
    if ($open) { throw '캠퍼스 펫을 종료한 뒤 다시 빌드하세요.' }
}

Assert-LauncherClosed
Push-Location -LiteralPath $project
try {
    & (Join-Path $project 'mvnw.cmd') -q package
    if ($LASTEXITCODE -ne 0) { throw "Maven 빌드에 실패했습니다. 종료 코드 $LASTEXITCODE" }
} finally {
    Pop-Location
}

$target = Get-BuildDirectory $target $project
$stage = Join-Path $target ('.windows-package-' + [guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $stage | Out-Null
$previous = Join-Path $stage 'previous'
$keepStage = $false
try {
    $stage = Get-BuildDirectory $stage $target
    $inputFolder = Join-Path $stage 'input'
    $imageFolder = Join-Path $stage 'image'
    New-Item -ItemType Directory -Path $inputFolder | Out-Null
    $jar = Join-Path $target 'campus-pet.jar'
    Copy-Item -LiteralPath $jar -Destination $inputFolder
    Copy-Item -LiteralPath (Join-Path $target 'lib') -Destination $inputFolder -Recurse
    $pom = [xml](Get-Content -LiteralPath (Join-Path $project 'pom.xml') -Raw)
    $arguments = @(
        '--type', 'app-image', '--name', 'CampusPet', '--app-version', $pom.project.version
        '--input', $inputFolder, '--dest', $imageFolder
        '--icon', (Join-Path $project 'src/main/packaging/windows/CampusPet.ico')
        '--main-jar', 'campus-pet.jar', '--main-class', 'campuspet.CampusPet'
        '--add-modules', 'java.desktop,java.sql,java.logging,java.naming,java.management,java.net.http,jdk.crypto.ec,jdk.unsupported,jdk.zipfs'
        '--java-options', '-Xms24m'
    )
    & $jpackage @arguments
    if ($LASTEXITCODE -ne 0) { throw "Windows 실행본 생성에 실패했습니다. 종료 코드 $LASTEXITCODE" }

    $imageFolder = Get-BuildDirectory $imageFolder $stage
    $packaged = Get-BuildDirectory (Join-Path $imageFolder 'CampusPet') $imageFolder
    Get-Item -LiteralPath (Join-Path $packaged 'CampusPet.exe') -ErrorAction Stop | Out-Null
    Assert-LauncherClosed
    New-Item -ItemType Directory -Path $distribution -Force | Out-Null
    $distribution = Get-BuildDirectory $distribution $target
    if (Test-Path -LiteralPath $installed) {
        $installed = Get-BuildDirectory $installed $distribution
        Get-Item -LiteralPath (Join-Path $installed 'app\CampusPet.cfg') -ErrorAction Stop | Out-Null
        [IO.Directory]::Move($installed, $previous)
    }
    try {
        [IO.Directory]::Move($packaged, $installed)
    } catch {
        if (Test-Path -LiteralPath $previous) {
            $keepStage = $true
            $previous = Get-BuildDirectory $previous $stage
            [IO.Directory]::Move($previous, $installed)
            $keepStage = $false
        }
        throw
    }
    Write-Output $launcher
} finally {
    if (!$keepStage) {
        $stage = Get-BuildDirectory $stage $target
        Remove-Item -LiteralPath $stage -Recurse -Force
    }
}
