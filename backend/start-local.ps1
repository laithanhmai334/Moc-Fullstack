$ErrorActionPreference = 'Stop'

Push-Location -LiteralPath $PSScriptRoot
try {
    if (-not (Test-Path -LiteralPath '.env.local' -PathType Leaf)) {
        throw 'Create backend/.env.local with the credentials for the local PostgreSQL database.'
    }
    if (-not (Test-Path -LiteralPath 'target/moc-api-1.0.0.jar' -PathType Leaf)) {
        throw 'Run mvn -DskipTests package from backend before starting the local API.'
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
