$ErrorActionPreference = 'Stop'
Push-Location $PSScriptRoot
try {
    & dotnet publish -c Release -r win-x64 --self-contained true -p:PublishSingleFile=true -p:IncludeNativeLibrariesForSelfExtract=true -p:EnableCompressionInSingleFile=true -p:BaseOutputPath=build/production-bin/ -p:BaseIntermediateOutputPath=build/production-obj/ -p:DebugType=None -p:DebugSymbols=false -o build/publish --nologo
    if ($LASTEXITCODE -ne 0) { throw 'Publish failed.' }
    Get-FileHash build/publish/VyperiaPhoneCloner.exe
} finally { Pop-Location }
