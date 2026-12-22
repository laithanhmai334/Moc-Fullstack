$ErrorActionPreference='Stop'
Set-Location outputs/LuanVanMoc/work
$z=[IO.Compression.ZipFile]::OpenRead((Get-Item ../TruongNhaNguyen_DH52201127_LuanVan.docx).FullName)
[xml]$d=[IO.StreamReader]::new($z.GetEntry('word/document.xml').Open()).ReadToEnd()
$p=@($d.document.body.p)

function Set-Prose([int]$index,[string]$body){
$node=$p[$index]
$ts=$node.GetElementsByTagName('w:t')
if(!$ts.Count){throw "missing $index"}
$ts.Item(0).InnerText=$body
for($j=1;$j -lt $ts.Count;$j++){$ts.Item($j).InnerText=''}
}
foreach($line in (Get-Content bien-tap-chuong.txt -Encoding utf8)){
$pair=$line.Split('|',2)
Set-Prose ([int]$pair[0]) $pair[1]
}
Set-Prose 278 'Bảng 2.3. Báo giá và xác nhận đơn hàng (UC11 và UC13)'
Set-Prose 285 'Bảng 2.4. Xử lý thông báo chuyển khoản (UC17)'
Set-Prose 292 'Bảng 2.5. Bàn giao kiện hàng giữa hai người giao (UC25)'
Set-Prose 299 'Bảng 2.6. Kiểm tra điều kiện đổi sản phẩm (UC31)'
$ui=Get-Content bien-tap-anh.txt -Encoding utf8
if($ui.Count -ne 41){throw $ui.Count}
foreach($i in 0..40){Set-Prose (821+4*$i) $ui[$i]}
$dict=@{}
foreach($line in (Get-Content bien-tap-uc.txt -Encoding utf8)){
$a=$line.Split('|')
$dict[$a[0]]=$a
}
$counter=0
foreach($i in 361..816){
if($p[$i].InnerText -match '^Kỳ vọng của ([A-Z]+-\d+)\.'){
$id=$Matches[1]
$uc=$dict[$id]
if(!$uc){throw $id}
$counter++
Set-Prose ($i-5) $uc[1]
$copy=$p[$i-5].CloneNode($true)
$copy.RemoveAttribute('paraId','http://schemas.microsoft.com/office/word/2010/wordml')
$null=$p[$i-2].ParentNode.ReplaceChild($copy,$p[$i-2])
$p[$i-2]=$copy
Set-Prose ($i-2) $uc[2]
$null=$p[$i-1].ParentNode.RemoveChild($p[$i-1])
Set-Prose ($i-3) ($p[$i-3].InnerText+" (Phụ lục C, ca $id)")
$null=$p[$i].ParentNode.RemoveChild($p[$i])
$run=$p[$i].GetElementsByTagName('w:rPr')
foreach($prop in $run){foreach($bold in @($prop.ChildNodes | Where-Object LocalName -in 'b','bCs')){$null=$prop.RemoveChild($bold)}}
}}
if($counter -ne 60){throw $counter}
foreach($t in $d.document.body.tbl){
foreach($text in $t.GetElementsByTagName('w:t')){
$text.InnerText=$text.InnerText.Replace('thanh toán đã thanh toán','đã xác nhận thanh toán').Replace('thu tiền khi giao đúng tiền','COD và thu đủ tiền').Replace('Chỉ 1 đơn 620.000.','Chỉ tạo một đơn trị giá 620.000 đồng.').Replace('Số chưa đọc giảm đúng 1','Số thông báo chưa đọc giảm một').Replace('Công cụ kiểm thử máy chủ từ chối','Máy chủ từ chối')
}}
$out=[IO.Compression.ZipFile]::Open("$PSScriptRoot/bientap2.docx",'Create')
try{
foreach($e in $z.Entries){
$stream=$out.CreateEntry($e.FullName).Open()
if($e.FullName -eq 'word/document.xml'){$writer=[IO.StreamWriter]::new($stream,[Text.UTF8Encoding]::new($false));$writer.Write($d.OuterXml);$writer.Flush()}
else{$s=$e.Open();$s.CopyTo($stream);$s.Dispose()}
$stream.Dispose()
}
}finally{$out.Dispose();$z.Dispose()}
$counter

