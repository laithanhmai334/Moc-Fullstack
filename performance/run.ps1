param(
  [Parameter(Mandatory)][string]$JMeterHome,
  [string]$Jar="$PSScriptRoot/../backend/target/moc-api-1.0.0.jar",
  [ValidateRange(1,200)][int]$Users=30,
  [ValidateRange(1,100)][int]$Loops=5,
  [string]$Result="$env:TEMP/moc-load-$(Get-Date -Format yyyyMMdd-HHmmss)"
)
$ErrorActionPreference='Stop'
$java=(Resolve-Path "$env:JAVA_HOME/bin/java.exe").Path
$meter=(Resolve-Path "$JMeterHome/bin/ApacheJMeter.jar").Path
$jar=(Resolve-Path $Jar).Path
$plan=(Resolve-Path "$PSScriptRoot/moc.jmx").Path
if(Get-NetTCPConnection -LocalPort 18089 -State Listen -ErrorAction SilentlyContinue){throw 'Port 18089 in use'}
New-Item -ItemType Directory $Result | Out-Null
Push-Location $Result
$pg=@('-h','127.0.0.1','-p','55489','-U','moc')
$name='moc_load_'+[guid]::NewGuid().ToString('N')
try {
  createdb @pg $name
  if($LASTEXITCODE){throw 'Start the isolated PostgreSQL cluster first'}
  $created=$true
  $app=Start-Process $java -WindowStyle Hidden -PassThru -RedirectStandardOutput api.log -RedirectStandardError api.err -ArgumentList @(
    '-jar', ('"'+$jar+'"'), '--server.port=18089','--server.address=127.0.0.1',
    "--spring.datasource.url=jdbc:postgresql://127.0.0.1:55489/$name",
    '--spring.datasource.username=moc','--spring.datasource.password=load',
    '--moc.sepay.enabled=false','--moc.sepay-va.enabled=false','--moc.seed-admin-email=','--moc.seed-admin-password=')
  for($i=0;$i -lt 90;$i++){
    if($app.HasExited){throw 'API exited, see api.log'}
    try {Invoke-RestMethod http://127.0.0.1:18089/api/products/1 -TimeoutSec 2 | Out-Null; break} catch {Start-Sleep 1}
  }
  if($i -eq 90 -or !(Get-NetTCPConnection -LocalPort 18089 -State Listen -OwningProcess $app.Id)){throw 'Unexpected API instance'}
  psql @pg -X -v ON_ERROR_STOP=1 -d $name -c 'UPDATE product SET stock=1 WHERE id=1'
  if($LASTEXITCODE){throw 'Stock setup failed'}
  & $java -jar $meter -n -t $plan "-Jusers=$Users" "-Jloops=$Loops" -l samples.jtl -e -o report
  if($LASTEXITCODE){throw 'JMeter failed'}
  $rows=Import-Csv samples.jtl
  $race=@($rows | Where-Object label -eq 'Last item')
  $state=psql @pg -X -At -d $name -c 'select count(*),(select stock from product where id=1) from shop_order'
  $wins=@($race | Where-Object responseCode -eq '201').Count
  "orders|stock=$state HTTP201=$wins samples=$($rows.Count)" | Tee-Object -FilePath checks.txt
  if($state -ne '1|0' -or $wins -ne 1 -or $race.Count -ne 50 -or $rows.Count -ne (4*$Users*$Loops+50) -or ($rows | Where-Object success -ne 'true')){throw 'Check samples.jtl and checks.txt'}
} finally {
  if($app -and !$app.HasExited){$app.Kill(); $app.WaitForExit()}
  if($created){dropdb @pg $name}
  Pop-Location
}

