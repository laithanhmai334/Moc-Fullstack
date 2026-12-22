$ErrorActionPreference = 'Stop'

Push-Location -LiteralPath $PSScriptRoot
try {
    if (-not (Test-Path -LiteralPath '.env.local' -PathType Leaf)) {
        throw 'Create backend/.env.local with the credentials for the local PostgreSQL database.'
    }
    if (-not (Test-Path -LiteralPath 'target/moc-api-1.0.0.jar' -PathType Leaf)) {
        throw 'Run mvn -DskipTests package from backend before starting the local API.'
    }

    if (Select-String -LiteralPath '.env.local' -Pattern '^MOC_LOCAL_MAILPIT=true$' -Quiet) {
        $mailpit = Join-Path $env:LOCALAPPDATA 'Moc\Mailpit\mailpit.exe'
        if (-not (Test-Path -LiteralPath $mailpit -PathType Leaf)) {
            throw "Install Mailpit at $mailpit to use MOC_LOCAL_MAILPIT."
        }
        $listener = Get-NetTCPConnection -LocalPort 1025 -State Listen -ErrorAction SilentlyContinue
        if ($listener) {
            if ($listener.LocalAddress -ne '127.0.0.1' -or (Get-Process -Id $listener.OwningProcess).Path -ne $mailpit) {
                throw 'Port 1025 is already in use by another SMTP server.'
            }
        } else {
            $process = Start-Process -FilePath $mailpit -WindowStyle Hidden -PassThru -ArgumentList @(
                '--listen','127.0.0.1:8025','--smtp','127.0.0.1:1025','--max-age','1h',
                '--disable-version-check','--smtp-disable-rdns'
            )
            Start-Sleep -Seconds 1
            if ($process.HasExited) { throw 'Mailpit failed to start. Check ports 1025 and 8025.' }
        }
    }

    & java -jar target/moc-api-1.0.0.jar `
        '--spring.config.import=optional:file:../.env[.properties],file:./.env.local[.properties]' `
        '--spring.datasource.url=jdbc:postgresql://localhost:5432/moc' `
        '--server.address=127.0.0.1' `
        '--server.port=8080'
    if ($LASTEXITCODE -ne 0) {
        throw "The local API exited with code $LASTEXITCODE."
    }
} finally {
    Pop-Location
}
