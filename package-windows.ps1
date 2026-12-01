$ErrorActionPreference = 'Stop'

$project = (Resolve-Path -LiteralPath $PSScriptRoot).ProviderPath
$target = Join-Path $project 'target'
$distribution = Join-Path $target 'windows'
$installed = Join-Path $distribution 'CampusPet'
$launcher = Join-Path $installed 'CampusPet.exe'
$jpackage = (Get-Command jpackage.exe -ErrorAction Stop).Source

# 패키지 교체와 정리를 하기 전에 경로가 예상한 프로젝트 폴더 아래인지 확인한다.
function Get-BuildDirectory([string] $Path, [string] $Parent) {
    $folder = Get-Item -LiteralPath $Path -Force
    if (!$folder.PSIsContainer -or $folder.Parent.FullName -ne $Parent -or
        ($folder.Attributes -band [IO.FileAttributes]::ReparsePoint)) {
        throw "예상한 빌드 폴더가 아닙니다. $Path"
    }
    return $folder.FullName
}

# 사용 중인 Windows 실행본을 옮기면 파일 잠금이 생길 수 있으므로 정식 실행 경로의 프로세스를 확인한다.
function Assert-LauncherClosed {
    $open = Get-Process -Name CampusPet -ErrorAction SilentlyContinue |
        Where-Object { $_.Path -eq $launcher }
    if ($open) { throw '캠퍼스 펫을 종료한 뒤 다시 빌드하세요.' }
}

function Remove-UnusedNativeEntries([string] $Folder, [string] $JarPattern, [string] $WindowsEntry, [string] $RemovePattern) {
    $jars = @(Get-ChildItem -LiteralPath $Folder -Filter '*.jar' -File | Where-Object { $_.Name -like $JarPattern })
    if ($jars.Count -ne 1) { throw "배포에 쓸 JAR를 하나만 찾을 수 있어야 합니다. $JarPattern" }
    $jar = [IO.Compression.ZipFile]::Open($jars[0].FullName, [IO.Compression.ZipArchiveMode]::Update)
    try {
        if ($null -eq $jar.GetEntry($WindowsEntry)) {
            throw "Windows x64 라이브러리를 찾을 수 없습니다. $WindowsEntry"
        }
        $unneeded = @($jar.Entries | Where-Object { $_.FullName -match $RemovePattern -and $_.FullName -ne $WindowsEntry })
        foreach ($entry in $unneeded) { $entry.Delete() }
    } finally {
        $jar.Dispose()
    }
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
# 새 실행본은 임시 폴더에서 완성한 뒤 교체해, 빌드 도중에는 기존 실행본을 사용할 수 있게 둔다.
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
    # Keep Maven's copies intact and trim native files for the Windows x64 image.
    $libraries = Join-Path $inputFolder 'lib'
    Remove-UnusedNativeEntries $libraries 'driver-bundle-*.jar' 'driver/win32_x64/node.exe' '^driver/(?:linux|mac)(?:-[^/]+)?/'
    Remove-UnusedNativeEntries $libraries 'sqlite-jdbc-*.jar' 'org/sqlite/native/Windows/x86_64/sqlitejdbc.dll' '^org/sqlite/native/(?!Windows/x86_64/)[^/]+/'
    Remove-UnusedNativeEntries $libraries 'jna-[0-9]*.jar' 'com/sun/jna/win32-x86-64/jnidispatch.dll' '^com/sun/jna/[^/]+/(?:lib)?jnidispatch\.[^/]+$'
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
            # 새 폴더를 옮기는 데 실패하면 기존 실행본을 복원한다. 복원도 실패할 때는 백업을 남긴다.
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
