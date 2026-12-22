$ErrorActionPreference='Stop'
Set-Location $PSScriptRoot
$z=[IO.Compression.ZipFile]::OpenRead((Get-Item ../LuanVan_Moc_DH52201127.docx).FullName)
$out=[IO.Compression.ZipFile]::Open("$PSScriptRoot/../TruongNhaNguyen_DH52201127_LuanVan.docx",'Create')
try{
foreach($e in $z.Entries){
$name=$e.FullName
$target=$out.CreateEntry($name).Open()
$stream=$e.Open()
if($name -in 'word/document.xml','word/_rels/document.xml.rels','[Content_Types].xml'){
$data=[IO.StreamReader]::new($stream).ReadToEnd()
if($name -eq 'word/_rels/document.xml.rels'){
[xml]$xml=$data
foreach($item in $xml.Relationships.Relationship){
if($item.Type.EndsWith('/image')){
$pic=[IO.Path]::GetFileName($item.Target)
if($pic -notmatch '^(ARCH|ER|FLOW|model[1-6]|use[0-9]+|seq[0-9]+|ui[0-9]+)\.png$'){throw $pic}
$item.Target="media/$pic"
$item.RemoveAttribute('TargetMode')
$count++
$images+=@($pic)
}}
$data=$xml.OuterXml
}elseif($name -eq 'word/document.xml'){$data=$data.Replace('r:link=','r:embed=')}
elseif($data -notmatch 'Extension="png"'){$data=$data.Replace('</Types>','<Default Extension="png" ContentType="image/png"/></Types>')}
$buf=[Text.Encoding]::UTF8.GetBytes($data)
$target.Write($buf,0,$buf.Length)
}else{$stream.CopyTo($target)}
$target.Dispose()
$stream.Dispose()
}
foreach($pic in $images){$null=[IO.Compression.ZipFileExtensions]::CreateEntryFromFile($out,"$PSScriptRoot/$pic","word/media/$pic")}
$count
}finally{$z.Dispose();$out.Dispose()}

