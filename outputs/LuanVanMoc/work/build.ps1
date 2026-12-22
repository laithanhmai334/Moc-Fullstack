$ErrorActionPreference='Stop'
$groups=Import-Csv (Get-Item outputs/*/Moc-400-Testiny-Viet.csv) | Group-Object folder
$tests=Get-ChildItem backend/target/surefire-reports/TEST*.xml | ForEach-Object {([xml](Get-Content $_ -Raw)).testsuite}
Set-Location $PSScriptRoot
Add-Type -AssemblyName System.Drawing
function New-Figure($name,$labels,$arrows){
$b=[Drawing.Bitmap]::new(1500,560)
$g=[Drawing.Graphics]::FromImage($b)
$g.Clear([Drawing.Color]::White)
$g.SmoothingMode='AntiAlias'
$font=[Drawing.Font]::new('Times New Roman',25)
$fmt=[Drawing.StringFormat]::new()
$fmt.Alignment='Center'
$fmt.LineAlignment='Center'
$pen=[Drawing.Pen]::new([Drawing.Color]::DarkSlateGray,4)
$pen.EndCap='ArrowAnchor'
$pen.CustomEndCap=[Drawing.Drawing2D.AdjustableArrowCap]::new(5,6)
foreach($a in $arrows){
$i=[int]$a.Substring(0,1)
$j=[int]$a.Substring(1,1)
$x=245+505*($i%3)
$y=126+304*[math]::Floor($i/3)
$dx=($j%3)-($i%3)
$dy=[math]::Floor($j/3)-[math]::Floor($i/3)
$g.DrawLine($pen,[int]($x+210*$dx),[int]($y+86*$dy),[int]($x+295*$dx),[int]($y+218*$dy))
}
for($k=0;$k -lt 6;$k++){
$r=[Drawing.Rectangle]::new((35+505*($k%3)),(40+304*[math]::Floor($k/3)),420,172)
$g.FillRectangle([Drawing.Brushes]::AliceBlue,$r)
$g.DrawRectangle([Drawing.Pens]::DarkSlateGray,$r)
$g.DrawString($labels[$k].Replace('/','`n').Replace('`n',"`n"),$font,[Drawing.Brushes]::MidnightBlue,[Drawing.RectangleF]$r,$fmt)
}
$b.Save("$PSScriptRoot\$name.png")
$g.Dispose()
$b.Dispose()
}
New-Figure ARCH @('Next.js/Tuyến xử lý ảnh','Next.js/Ứng dụng web','Spring Boot/Dịch vụ nghiệp vụ','Roboflow/Phân loại ảnh','Python/Kiểm tra ảnh','PostgreSQL/Dữ liệu giao dịch') @('10','12','14','25','03')
New-Figure ER @('Tài khoản/0 hoặc 1 chủ','Đơn bán/1 đơn','Dòng hàng/1 đến nhiều','Sự kiện kiện hàng/0 đến nhiều','Giao hàng/0 hoặc 1','Sản phẩm/1 mã mỗi dòng') @('01','12','14','43','25')
New-Figure FLOW @('1. Khách xác nhận/Khóa yêu cầu K','2. Kiểm tra/Giá và tồn','3. Ghi giao dịch/Đơn và dòng hàng','6. Nhận lại/Mã đơn ban đầu','5. Gửi lại/Giữ khóa K','4. Mất phản hồi/Sau khi ghi') @('01','12','25','54','43')
$html=@'
<html><head><meta charset="utf-8"><style>
@page {size:595pt 842pt;margin:68pt 58pt 64pt 86pt}
body,p,td,th,h1,h2,h3{font-family:"Times New Roman";color:black}
p{font-size:13pt;line-height:145%;text-align:justify;text-indent:26pt;margin:0 0 7pt}
h1,h2,h3{page-break-after:avoid;margin:0 0 10pt}
h1{font-size:16pt;text-align:center;page-break-before:always}
h2{font-size:15pt} h3{font-size:14pt}
table{border-collapse:collapse;width:445pt;margin-bottom:9pt}
td,th{border:solid #677986 0.5pt;font-size:11.5pt;padding:3pt;vertical-align:top}
th{background:#E4EDF2;text-align:left}
.c{text-indent:0;text-align:center}
</style></head><body>
<p class=c><b>TRƯỜNG ĐẠI HỌC CÔNG NGHỆ SÀI GÒN<br>KHOA CÔNG NGHỆ THÔNG TIN</b></p>
<p class=c style="margin-top:83pt;font-size:18pt"><b>LUẬN VĂN TỐT NGHIỆP</b></p>
<p class=c style="margin-top:48pt;font-size:21pt"><b>XÂY DỰNG WEBSITE BÁN SẢN PHẨM<br>CHĂM SÓC DA</b></p>
<p class=c style="margin-top:88pt">Giảng viên hướng dẫn<br><b>ThS. LÊ HỒNG DANH</b></p>
<p class=c style="margin-top:20pt">Sinh viên thực hiện<br><b>TRƯƠNG NHÃ NGUYÊN</b><br>MSSV DH52201127</p>
<p class=c style="margin-top:65pt"><b>Thành phố Hồ Chí Minh, năm 2026</b></p>
'@
$lines=Get-Content report.txt,design.txt -Encoding utf8
$items=foreach($line in $lines){
if($line -eq '@TESTS'){
'|Lớp kiểm thử|Số lượt|Thất bại|Lỗi|Bỏ qua'
foreach($t in $tests){"|$($t.name.Split('.')[-1])|$($t.tests)|$($t.failures)|$($t.errors)|$($t.skipped)"}
}elseif($line -eq '@GROUPS'){
'|Nhóm nghiệp vụ|Số ca|Nhóm nghiệp vụ|Số ca'
for($i=0;$i -lt 14;$i++){$a=$groups[$i];$b=$groups[$i+14];if($b){"|$($a.Name)|$($a.Count)|$($b.Name)|$($b.Count)"}else{"|$($a.Name)|$($a.Count)|Tổng cộng|400"}}
}else{$line}
}
$table=$false
foreach($l in $items){
if($l.StartsWith('|')){
$tag='td'
if(!$table){$html+='<table>';$table=$true;$tag='th'}
$html+='<tr>'
foreach($v in $l.Substring(1).Split('|')){$html+="<$tag>$v</$tag>"}
$html+='</tr>'
continue
}
if($table){$html+='</table><p style="font-size:4pt;margin:0">&nbsp;</p>';$table=$false}
switch -Regex ($l){
'^#>(.*)' {$html+='<h2 style="page-break-before:always">'+$Matches[1]+'</h2>'}
'^##([0-9]+\.[0-9]+\..*)' {$html+='<h3>'+$Matches[1]+'</h3>';continue}
'^##(.*)' {$html+='<h2>'+$Matches[1]+'</h2>'}
'^#([^#>].*)' {$html+='<h1>'+$Matches[1]+'</h1>'}
'^~(.*)' {$html+='<p class=c style="font-size:12pt"><i>'+$Matches[1]+'</i></p>'}
'^@TOC' {$html+='<p>TOCPLACE</p>'}
'^@(ARCH|ER|FLOW)' {$html+='<p class=c><img width=580 height=217 src="'+$Matches[1]+'.png"></p>'}
default {$html+="<p>$l</p>"}
}
}
Set-Content draft.html ($html+'</body></html>') -Encoding utf8BOM

