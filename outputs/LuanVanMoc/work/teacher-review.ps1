$ErrorActionPreference='Stop'
[Console]::OutputEncoding=[Text.Encoding]::UTF8
Add-Type -AssemblyName System.IO.Compression.FileSystem
Add-Type -AssemblyName System.Drawing
$base='D:\Moc-Fullstack\outputs\LuanVanMoc'
$src="$base\after_teacher_review\TruongNhaNguyen_DH52201127_LuanVan.docx"
$out="$base\after_teacher_review\TruongNhaNguyen_DH52201127_LuanVan_ChinhSua.docx"
$tmp="$base\work\review-diagrams"
$null=New-Item -ItemType Directory -Force -Path $tmp
$groups=Get-Content "$PSScriptRoot\review-groups.json" -Raw -Encoding utf8 | ConvertFrom-Json
$z=[IO.Compression.ZipFile]::OpenRead($src)
function Read-Zip($name){$s=[IO.StreamReader]::new($z.GetEntry($name).Open());try{$s.ReadToEnd()}finally{$s.Dispose()}}
$d=[xml](Read-Zip 'word/document.xml')
$rels=[xml](Read-Zip 'word/_rels/document.xml.rels')
$w='http://schemas.openxmlformats.org/wordprocessingml/2006/main'
$r='http://schemas.openxmlformats.org/officeDocument/2006/relationships'
$wp='http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing'
$a='http://schemas.openxmlformats.org/drawingml/2006/main'
$ns=[Xml.XmlNamespaceManager]::new($d.NameTable); $ns.AddNamespace('w',$w);$ns.AddNamespace('r',$r);$ns.AddNamespace('wp',$wp);$ns.AddNamespace('a',$a)
$body=$d.document.body
$p=@($body.p);$t=@($body.tbl)
function SetText($node,[string]$value){$ts=@($node.SelectNodes('.//w:t',$ns));if(!$ts.Count){throw "No text node: $value"};$ts[0].InnerText=$value;for($i=1;$i -lt $ts.Count;$i++){$ts[$i].InnerText=''}}
function Remove-Node($node){if($node.ParentNode){$null=$node.ParentNode.RemoveChild($node)}}
function CloneText($node,$value){$n=$node.CloneNode($true);foreach($b in @($n.SelectNodes('.//w:bookmarkStart|.//w:bookmarkEnd',$ns))){Remove-Node $b};SetText $n $value;return ,$n}
function Before($ref,$n){$null=$body.InsertBefore($n,$ref)}
function Bold($node){foreach($run in $node.SelectNodes('./w:r|./w:pPr',$ns)){$rp=$run.SelectSingleNode('./w:rPr',$ns);if(!$rp){$rp=$d.CreateElement('w','rPr',$w);$null=$run.PrependChild($rp)};foreach($name in 'b','bCs'){$b=$rp.SelectSingleNode("w:$name",$ns);if(!$b){$b=$d.CreateElement('w',$name,$w);$null=$rp.AppendChild($b)};$null=$b.SetAttribute('val',$w,'1')}}}
foreach($i in 30,84,236,582,612){Bold $p[$i]}
# Simplify the central prose and clearly distinguish the proposed camera-only design.
$edits=@{
32='Khi mua sản phẩm chăm sóc da trên mạng, khách hàng cần chọn sản phẩm phù hợp với loại da, giá tiền và thành phần. Nếu phải mở từng sản phẩm để kiểm tra, việc lựa chọn sẽ mất nhiều thời gian.'
33='Cửa hàng cũng cần quản lý chính xác sản phẩm, tồn kho, đơn hàng, thanh toán, giao hàng, đổi hàng và nhân viên. Khi nhiều khách cùng đặt mua một sản phẩm, hệ thống phải tránh bán vượt số lượng tồn.'
34='Đề tài xây dựng website Mộc để bán sản phẩm chăm sóc da và hỗ trợ việc quản lý cửa hàng. Khách có thể tìm kiếm, phân tích da, xem gợi ý sản phẩm, đặt hàng và thanh toán. Cửa hàng có thể quản lý sản phẩm, kho, giao hàng, đổi hàng, nhân viên và tài chính.'
37='Xử lý nhiều yêu cầu cùng lúc'
38='Khi nhiều khách muốn mua cùng một sản phẩm, hệ thống phải kiểm tra tồn kho trong giao dịch cơ sở dữ liệu. Nếu khách gửi lại yêu cầu đặt hàng do mất mạng, hệ thống không được tạo thêm đơn.'
39='Kiểm tra chất lượng ảnh khi phân tích da'
40='Ảnh khuôn mặt cần đủ sáng, rõ nét và đúng góc mặt trước khi gửi đến Roboflow. Hệ thống chỉ xử lý ảnh khi khách đồng ý và không lưu ảnh khuôn mặt vào cơ sở dữ liệu.'
41='Đối soát thanh toán và bảo mật tài khoản'
42='SePay có thể gửi thông báo chuyển khoản nhiều lần hoặc gửi khi đơn đã hết hạn. Hệ thống phải kiểm tra mã giao dịch và số tiền, tránh xác nhận trùng. Tài khoản được bảo vệ bằng phiên đăng nhập, giới hạn số lần thử và xác thực hai yếu tố cho quản trị viên.'
43='Giao diện dễ sử dụng'
44='Website cần hiển thị tốt trên máy tính và điện thoại. Giao diện quản trị cần có menu rõ ràng để nhân viên tìm được chức năng cần dùng.'
46='Gợi ý sản phẩm theo kết quả phân tích da'
47='Khách hàng cần biết sản phẩm nào phù hợp với loại da của mình. Hệ thống lọc sản phẩm theo kết quả phân tích và chỉ hiển thị sản phẩm phù hợp còn hàng.'
48='Quản lý giao hàng và tiền thu hộ'
49='Sau khi giao hàng, người giao còn phải nộp tiền COD cho cửa hàng. Hệ thống theo dõi trạng thái đơn, người đang giữ kiện hàng và số tiền chưa nộp. Khi đổi người giao, cần xác nhận bàn giao rõ ràng.'
50='Quản lý hạn dùng và đổi hàng'
51='Mỹ phẩm có hạn sử dụng. Cửa hàng cần nhập và xuất hàng theo lô, ưu tiên lô hết hạn gần nhất. Khi đổi hàng, hệ thống kiểm tra thời hạn đổi, sản phẩm thay thế và số lượng còn hàng.'
54='Các chức năng của Khách hàng (gồm khách chưa đăng nhập và khách có tài khoản):'
57='Tìm hiểu loại da: theo thiết kế, khách chọn trả lời bảng câu hỏi hoặc dùng camera. Phiên bản hiện tại trả lời bảng hỏi trước và có thể bổ sung ảnh để đối chiếu kết quả.'
59='Quản lý giỏ hàng, nhập địa chỉ, xem báo giá, áp dụng mã giảm giá và đặt hàng. Khách có thể mua khi chưa đăng nhập hoặc bằng tài khoản.'
69='Các chức năng của Nhân viên bán hàng:'
74='Các chức năng của Nhân viên giao hàng (cùng tác nhân Nhân viên, nhưng có quyền khác nhân viên bán hàng):'
86='Đề tài khảo sát Hasaki và Thế Giới SkinFood để tham khảo cách trình bày sản phẩm, tìm kiếm và đặt hàng.'
90='Điểm hạn chế: việc tìm sản phẩm phù hợp loại da có thể cần nhiều thao tác. Các chức năng quản lý nội bộ của những website này không thể đánh giá đầy đủ chỉ từ giao diện công khai.'
91='Mộc áp dụng cách trình bày sản phẩm dễ xem, bộ lọc rõ ràng và quy trình đặt hàng đơn giản. Hệ thống bổ sung phân tích da, quản lý kho theo lô, đối soát thanh toán, đổi hàng và quản lý nhân viên.'
127='Bảng câu hỏi: khách trả lời bốn câu hỏi về vùng chữ T và hai má. Hệ thống tính kết quả loại da.'
128='Camera: theo thiết kế, khách có thể chọn cách này thay cho bảng hỏi, cho phép chụp ảnh và xem kết quả phân loại. Hiện tại camera chỉ là bước tùy chọn sau bảng hỏi; ảnh cần đạt kiểm tra YuNet trước khi gửi Roboflow. Kết quả chỉ mang tính tham khảo.'
153='Quản lý danh mục và loại da: thêm, đổi tên, lưu trữ và khôi phục danh mục hoặc loại da.'
181='Nhân viên bán hàng sử dụng các chức năng được cấp quyền. Nhân viên chỉ xác nhận đơn, quản lý danh mục, sản phẩm, kho và tra cứu khách hàng. Các quyết định hủy đơn, hoàn tiền, duyệt đổi hàng và chốt lương thuộc quản trị viên.'
203='Nhân viên giao hàng chỉ được làm việc sau khi hồ sơ và lịch ca đầu tiên được duyệt.'
244='Các bảng dưới đây là những bảng chính dùng trong các nghiệp vụ được trình bày trong luận văn. Sơ đồ được chia theo nhóm để dễ đọc.'
263='Các bảng dưới đây mô tả cấu trúc dữ liệu chính trong PostgreSQL. K là khóa, U là duy nhất và M là bắt buộc. Tiền được lưu theo đơn vị đồng Việt Nam.'
299='Mỗi use case quản lý một đối tượng hoặc một nghiệp vụ chính. Khách hàng gồm khách chưa đăng nhập và khách có tài khoản. Nhân viên gồm nhân viên bán hàng và nhân viên giao hàng; quyền cụ thể vẫn được phân biệt. Các hệ thống bên ngoài được vẽ bằng hình chữ nhật.'
495='Các giao diện dành cho khách gồm cửa hàng, giỏ hàng, phân tích da, đặt hàng, lịch sử đơn và thanh toán.'
584='Bộ kiểm thử nghiệp vụ có 400 ca thuộc 27 nhóm. Báo cáo kiểm thử tự động hiện có ghi nhận 49 ca Java đạt. Các bảng sau trình bày kịch bản đại diện; kết quả không đồng nghĩa toàn bộ 400 ca đã được chạy.'
616='Hệ thống đã xây dựng các chức năng chính nhưng vẫn cần tiếp tục kiểm thử và hoàn thiện trước khi vận hành thực tế.'
620='Cần kiểm thử thêm thanh toán, gửi email và tải đồng thời trên môi trường triển khai. Phần phân tích da cần bổ sung lựa chọn camera độc lập theo thiết kế mới.'
644='B.2 Minh họa phân tích da'
645='Khách trả lời bảng câu hỏi để xem loại da và gợi ý nhanh. Trong phiên bản hiện tại, khách có thể thêm ảnh khuôn mặt nếu đồng ý; ảnh đạt chất lượng được dùng để đối chiếu kết quả. Thiết kế mới cho phép chọn một trong hai phương pháp ngay từ đầu.'
}
foreach($kv in $edits.GetEnumerator()){SetText $p[[int]$kv.Key] $kv.Value}
# Remove the skin profile feature from the report, not from the database.
foreach($i in 58,129,247,270,271,272,361,362,526,527){Remove-Node $p[$i]}
Remove-Node $t[6]
foreach($i in 273,276,279,282,285,288,291,294){$s=$p[$i].InnerText; if($s -match '^3\.1\.3\.(\d+)(.*)$'){SetText $p[$i] ('3.1.3.'+([int]$Matches[1]-1)+$Matches[2])}}
foreach($i in 601,602,603,604,617,618,619,623,624,625){Remove-Node $p[$i]};Remove-Node $t[34]
foreach($row in @($t[27].tr)){if($row.InnerText -match 'TC07|hồ sơ da'){Remove-Node $row}}
foreach($row in @($t[1].tr)){if($row.InnerText -match 'Tìm hiểu da'){ $cells=@($row.tc);SetText $cells[1] 'Khách chọn bảng câu hỏi hoặc camera theo thiết kế. Phiên bản hiện tại dùng bảng hỏi trước, camera tùy chọn. Kết quả phân tích da dùng để tham khảo và gợi ý sản phẩm.'}}
foreach($row in @($t[25].tr)){if($row.InnerText -match 'Tìm hiểu da'){ $cells=@($row.tc);SetText $cells[0] 'Phân tích da';SetText $cells[1] '/skin-assessment';SetText $cells[2] 'Bảng câu hỏi và camera kiểm tra ảnh; xem kết quả và gợi ý nhanh.'}}
foreach($node in @($body.SelectNodes('.//w:t',$ns))){$s=$node.InnerText;$s=$s.Replace('khách vãng lai và khách hàng','khách hàng').Replace('Khách vãng lai / Khách hàng','Khách hàng').Replace('khách hàng và khách vãng lai','khách hàng').Replace('Khách hàng và Khách vãng lai','Khách hàng').Replace('khách vãng lai','khách chưa đăng nhập').Replace('Khách vãng lai','Khách hàng chưa đăng nhập').Replace('nhân viên & shipper','nhân viên').Replace('Nhân viên & shipper','Nhân viên').Replace('hồ sơ da và kết quả gợi ý','kết quả phân tích da').Replace('hồ sơ da','kết quả phân tích da');if($s -ne $node.InnerText){$node.InnerText=$s}}
# Drawing tools
$ink=[Drawing.Color]::FromArgb(25,30,34); $line=[Drawing.Pen]::new($ink,3)
$brush=[Drawing.SolidBrush]::new($ink);$white=[Drawing.Brushes]::White
$light=[Drawing.SolidBrush]::new([Drawing.Color]::FromArgb(238,245,242))
function Canvas($width,$height){$script:bm=[Drawing.Bitmap]::new($width,$height);$script:g=[Drawing.Graphics]::FromImage($bm);$g.Clear([Drawing.Color]::White);$g.SmoothingMode='AntiAlias';$g.TextRenderingHint='AntiAliasGridFit'}
function Txt([string]$s,[float]$x,[float]$y,[float]$width,[float]$height,[float]$size=34,[bool]$bold=$false){$style=if($bold){[Drawing.FontStyle]::Bold}else{[Drawing.FontStyle]::Regular};$font=[Drawing.Font]::new('Arial',$size,$style,[Drawing.GraphicsUnit]::Pixel);$fmt=[Drawing.StringFormat]::new();$fmt.Alignment='Center';$fmt.LineAlignment='Center';$g.DrawString($s,$font,$brush,[Drawing.RectangleF]::new($x,$y,$width,$height),$fmt);$fmt.Dispose();$font.Dispose()}
function Rect($x,$y,$ww,$hh,$fill=$white){$g.FillRectangle($fill,$x,$y,$ww,$hh);$g.DrawRectangle($line,$x,$y,$ww,$hh)}
function Ell($x,$y,$ww,$hh,$s,$size=34){$g.FillEllipse($light,$x,$y,$ww,$hh);$g.DrawEllipse($line,$x,$y,$ww,$hh);Txt $s $x $y $ww $hh $size $true}
function L($x1,$y1,$x2,$y2){$g.DrawLine($line,[int]$x1,[int]$y1,[int]$x2,[int]$y2)}
function Actor($x,$y,$name){$g.DrawEllipse($line,$x-17,$y-52,34,34);L $x ($y-18) $x ($y+29);L ($x-27) ($y-4) ($x+27) ($y-4);L $x ($y+29) ($x-22) ($y+53);L $x ($y+29) ($x+22) ($y+53);Txt $name ($x-125) ($y+59) 250 65 27 $true}
function SavePic($name){$path="$tmp\$name.png";$bm.Save($path,[Drawing.Imaging.ImageFormat]::Png);$g.Dispose();$bm.Dispose();return $path}
function UCpic($group,$index){
 Canvas 1400 650
 Rect 300 20 800 610
 Txt 'Hệ thống Mộc' 300 32 800 62 33 $true
 $actors=$group[1] -split ', ';$yy=if($actors.Count -eq 1){@(300)}elseif($actors.Count -eq 2){@(205,435)}else{@(135,310,485)}
 $label=if($group[0] -eq 'Phân tích da'){"Phân tích da`nBảng câu hỏi hoặc camera"}else{'Quản lý '+$group[0].ToLower()}
 Ell 410 255 610 140 ("UC"+$index.ToString('00')+" "+$label) 35
 for($j=0;$j -lt $actors.Count;$j++){Actor 145 $yy[$j] $actors[$j];$ey=if($actors.Count -eq 1){325}elseif($actors.Count -eq 2){300+$j*50}else{280+$j*45};$ex=[int](715-305*[Math]::Sqrt(1-[Math]::Pow(($ey-325)/70,2)));L 172 ($yy[$j]-4) $ex $ey}
 if($group[2]){Rect 1140 270 240 110;Txt ("«Hệ thống ngoài» "+$group[2]) 1145 275 230 100 25 $true;L 1020 325 1140 325}
 SavePic "uc-$index"
}
function RolePic($role,$items,$suffix){
 $h=145+($items.Count*76); Canvas 1400 $h;Rect 330 15 1050 ($h-30)
 Txt 'Hệ thống Mộc' 330 24 1050 55 35 $true
 $mid=[int]($h/2)-30;Actor 155 $mid $role
 for($j=0;$j -lt $items.Count;$j++){ $y=90+$j*76;Ell 470 $y 860 65 $items[$j] 30;L 182 ($mid-4+($j-($items.Count-1)/2)*3) 470 ($y+32)}
 SavePic "role-$suffix"
}
$newMedia=@{};$imageCount=0
function PicNode($path,$template,$maxH=6200000){
 $script:imageCount++;$id="rIdMocReview$imageCount";$target="media/moc-review-$imageCount.png"
 $relNode=$rels.CreateElement('Relationship',$rels.DocumentElement.NamespaceURI);$relNode.SetAttribute('Id',$id);$relNode.SetAttribute('Type',"$r/image");$relNode.SetAttribute('Target',$target);$null=$rels.DocumentElement.AppendChild($relNode)
 $newMedia["word/$target"]=$path
 $node=$template.CloneNode($true);$blip=$node.SelectSingleNode('.//a:blip',$ns);$null=$blip.SetAttribute('embed',$r,$id)
 $img=[Drawing.Image]::FromFile($path);$cx=4860000;$cy=[long]($cx*$img.Height/$img.Width);if($cy -gt $maxH){$cx=[long]($cx*$maxH/$cy);$cy=$maxH};$img.Dispose()
 foreach($e in $node.SelectNodes('.//wp:extent|.//a:xfrm/a:ext',$ns)){$e.SetAttribute('cx',[string]$cx);$e.SetAttribute('cy',[string]$cy)}
 $pr=$node.SelectSingleNode('.//wp:docPr',$ns);$pr.SetAttribute('id',[string](200000000+$imageCount));$pr.SetAttribute('name',"MocReview$imageCount")
 return ,$node
}
function ReplacePic($old,$path,$maxH=6200000){$n=PicNode $path $old $maxH;$null=$old.ParentNode.ReplaceChild($n,$old)}
# Role diagrams: separate by role, not by authentication or job title.
$roles=@('Quản trị viên','Nhân viên','Khách hàng')
$roleImgs=@()
for($k=0;$k -lt 3;$k++){
 $items=@($groups|Where-Object {$_[1] -match $roles[$k]}|ForEach-Object {if($_[0] -eq 'Phân tích da'){'Phân tích da'}else{'Quản lý '+$_[0].ToLower()}})
 # two columns of function names in a role diagram are avoided; split large role into two readable views.
 $half=[Math]::Ceiling($items.Count/2);$first=@($items[0..($half-1)]);$second=@($items[$half..($items.Count-1)])
 $roleImgs+=,@((RolePic $roles[$k] $first "$k-a"),(RolePic $roles[$k] $second "$k-b"))
}
foreach($k in 0..2){$idx=@(222,225,228)[$k];$cap=@(223,226,229)[$k];$first=PicNode $roleImgs[$k][0] $p[$idx];$second=PicNode $roleImgs[$k][1] $p[$idx];Before $p[$idx] $first;Before $p[$idx] $second;Remove-Node $p[$idx];SetText $p[$cap] ("Hình 2-"+($k+1)+": Sơ đồ chức năng của "+$roles[$k].ToLower())}
SetText $p[224] '2.3.2.2 Chức năng phía nhân viên'
SetText $p[227] '2.3.2.3 Chức năng phía khách hàng'
foreach($i in 230,231,232){Remove-Node $p[$i]}
# General use-case diagrams arranged by actor, each role occupies its own view.
SetText $p[233] '2.3.3 Sơ đồ use case tổng quát'
foreach($k in 0..2){foreach($part in 0..1){Before $p[234] (PicNode $roleImgs[$k][$part] $p[234]);Before $p[234] (CloneText $p[235] ("Hình 2-"+(4+($k*2)+$part)+": Use case tổng quát – "+$roles[$k]+" (phần "+($part+1)+")"))}}
Remove-Node $p[234];Remove-Node $p[235]
# Build the object-specific use case section.
$headingTemplate=$p[300].CloneNode($true);$picTemplate=$p[301].CloneNode($true);$capTemplate=$p[302].CloneNode($true);$tblTemplate=$t[18].CloneNode($true)
$n=$p[300];while($n -and $n -ne $p[340]){$next=$n.NextSibling;Remove-Node $n;$n=$next}
for($k=0;$k -lt $groups.Count;$k++){
 $q=$groups[$k];$num=$k+1;$title=if($q[0] -eq 'Phân tích da'){'Phân tích da'}else{'Quản lý '+$q[0].ToLower()}
 Before $p[340] (CloneText $headingTemplate ("3.2.1.$num Use case $title"))
 Before $p[340] (PicNode (UCpic $q $num) $picTemplate)
 Before $p[340] (CloneText $capTemplate ("Hình 3-0: Use case $title"))
 $tbl=$tblTemplate.CloneNode($true);$rows=@($tbl.tr)
 $vals=@(@('Thuộc tính','Nội dung'),@('Tên use case',("UC"+$num.ToString('00')+" – "+$title)),@('Tác nhân',($q[1]+$(if($q[2]){'; '+$q[2]}else{''}))),@('Mô tả',$q[4]),@('Điều kiện trước','Người dùng truy cập chức năng và có quyền thực hiện thao tác tương ứng.'),@('Luồng chính',$q[5]),@('Luồng ngoại lệ',$q[6]),@('Kết quả','Hệ thống hiển thị kết quả hoặc lưu thay đổi hợp lệ.'))
 for($j=0;$j -lt $rows.Count;$j++){if($j -ge $vals.Count){Remove-Node $rows[$j];continue};$cells=@($rows[$j].tc);SetText $cells[0] $vals[$j][0];SetText $cells[1] $vals[$j][1];foreach($cell in $cells){$cp=@($cell.SelectNodes('./w:p',$ns));for($m=1;$m -lt $cp.Count;$m++){Remove-Node $cp[$m]};foreach($br in @($cell.SelectNodes('.//w:br',$ns))){Remove-Node $br}}}
 Before $p[340] $tbl
}
# Reorder the original sequence diagrams by the new object groups.
$seq=@{}
for($i=342;$i -le 470;$i++){if($p[$i].ParentNode -and $p[$i].InnerText -match 'Sơ đồ tuần tự UC(\d+)'){$seq[$Matches[1]]=@($p[$i-1],$p[$i])}}
$n=$p[341];while($n -and $n -ne $p[471]){$next=$n.NextSibling;Remove-Node $n;$n=$next}
for($k=0;$k -lt $groups.Count;$k++){
 $q=$groups[$k];$num=$k+1;$title=if($q[0] -eq 'Phân tích da'){'Phân tích da'}else{'Quản lý '+$q[0].ToLower()}
 Before $p[471] (CloneText $p[341] ("3.2.2.$num Sơ đồ tuần tự $title"))
 foreach($id in ($q[3] -split ',')){if($seq.ContainsKey($id)){ $pair=$seq[$id];Before $p[471] $pair[0];$txt=$pair[1].InnerText -replace 'Hình 3-\d+: Sơ đồ tuần tự UC\d+ – ','Hình 3-0: Sơ đồ tuần tự – ';SetText $pair[1] $txt;Before $p[471] $pair[1] }}
}
# ERD drawn on separate views using real table and key names; each relation remains distinct.
function Entity($x,$y,$ww,$hh,$name,$fields){Rect $x $y $ww $hh;Rect $x $y $ww 64 $light;Txt $name $x $y $ww 64 32 $true;$f=[Drawing.Font]::new('Arial',25,[Drawing.GraphicsUnit]::Pixel);$g.DrawString(($fields -join "`n"),$f,$brush,[Drawing.RectangleF]::new($x+17,$y+74,$ww-34,$hh-75));$f.Dispose()}
function ER($name,$entities,$edges){Canvas 1400 1050;foreach($e in $edges){L $e[0] $e[1] $e[2] $e[3]};foreach($e in $entities){Entity $e[0] $e[1] $e[2] $e[3] $e[4] $e[5]};foreach($e in $edges){if($e.Count -gt 4){$dx=$e[2]-$e[0];$dy=$e[3]-$e[1];$len=[Math]::Sqrt($dx*$dx+$dy*$dy);if($len -gt 0){$dist=[Math]::Min(38,$len*0.28);$ox=$dx/$len*$dist;$oy=$dy/$len*$dist;$shift=if([Math]::Abs($dx) -lt [Math]::Abs($dy)){20}else{0};$up=if($shift){0}else{-26};Txt $e[4] ($e[0]+$ox-19+$shift) ($e[1]+$oy-15+$up) 38 30 25 $true;Txt $e[5] ($e[2]-$ox-19+$shift) ($e[3]-$oy-15+$up) 38 30 25 $true}}};SavePic $name}
$er1=ER 'erd-account-catalog' @(
 @(40,35,460,240,'app_user',@('PK id','email','name','role','enabled')),
 @(920,35,440,240,'auth_session',@('PK token_hash','FK user_id','expires_at','mfa_verified')),
 @(40,390,460,205,'category',@('PK id','name','active')),
 @(920,390,440,285,'product',@('PK id','FK category_id','FK supplier_id','sku','name','price','stock')),
 @(40,790,460,200,'supplier',@('PK id','name'))
) @(@(500,150,920,150,'1','N'),@(500,495,920,495,'1','N'),@(500,890,920,615,'1','N'))
$er2=ER 'erd-order' @(
 @(25,30,365,200,'app_user',@('PK id','email','role')),
 @(520,30,365,250,'shop_order',@('PK id','FK user_id','total','status','created_at')),
 @(25,650,365,225,'product',@('PK id','sku','name','price')),
 @(520,650,365,250,'order_item',@('PK id','FK order_id','FK product_id','quantity','unit_price')),
 @(1015,650,365,230,'order_payment',@('PK/FK order_id','method','status')),
 @(1015,30,365,230,'order_delivery',@('PK/FK order_id','FK shipper_id','status','custody'))
) @(@(390,120,520,120,'1','N'),@(700,280,700,650,'1','N'),@(390,760,520,760,'1','N'),@(885,120,1015,120,'1','1'),@(835,280,835,465,'1',''),@(835,465,1195,465,'',''),@(1195,465,1195,650,'','1'))
$er3=ER 'erd-warehouse' @(
 @(45,30,460,210,'supplier',@('PK id','name')),
 @(900,30,450,230,'purchase_order',@('PK id','FK supplier_id','due_date','created_at')),
 @(45,380,460,230,'product',@('PK id','sku','name','stock')),
 @(900,380,450,230,'purchase_line',@('PK/FK purchase_id','PK/FK product_id','quantity','unit_cost')),
 @(45,760,460,230,'stock_receipt',@('PK id','FK supplier_id','source','created_at')),
 @(900,760,450,250,'stock_lot',@('PK id','FK product_id','FK receipt_id','expiry','quantity','unit_cost'))
) @(@(505,130,900,130,'1','N'),@(1125,260,1125,380,'1','N'),@(505,485,900,485,'1','N'),@(505,870,900,870,'1','N'),@(505,560,680,560,'1',''),@(680,560,680,790,'',''),@(680,790,900,790,'','N'))
$er4=ER 'erd-aftersales' @(
 @(45,30,460,200,'shop_order',@('PK id','status','total')),
 @(900,30,450,230,'order_exchange',@('PK id','FK order_id','status','requested_at')),
 @(45,390,460,230,'product',@('PK id','sku','name')),
 @(900,390,450,250,'order_exchange_line',@('PK id','FK exchange_id','FK product_id','quantity','replacement_quantity')),
 @(45,790,460,220,'verified_order_review',@('PK/FK order_id','PK/FK product_id','rating','content')),
 @(900,790,450,220,'parcel_event',@('PK id','FK order_id','action','created_at'))
) @(@(505,120,900,120,'1','N'),@(1125,260,1125,390,'1','N'),@(505,495,900,495,'1','N'),@(275,620,275,790,'1','N'),@(505,185,620,185,'1',''),@(620,185,620,860,'',''),@(620,860,505,860,'','N'),@(505,215,720,215,'1',''),@(720,215,720,945,'',''),@(720,945,900,945,'','N'))
SetText $p[238] '3.1.1 Mô hình thực thể và quan hệ giữa các bảng chính'
ReplacePic $p[239] $er1 6800000;SetText $p[240] 'Hình 3-0: ERD tài khoản và danh mục sản phẩm'
ReplacePic $p[241] $er2 6800000;SetText $p[242] 'Hình 3-0: ERD đơn hàng và thanh toán'
Before $p[243] (PicNode $er3 $picTemplate 6800000);Before $p[243] (CloneText $capTemplate 'Hình 3-0: ERD kho và nhà cung cấp')
Before $p[243] (PicNode $er4 $picTemplate 6800000);Before $p[243] (CloneText $capTemplate 'Hình 3-0: ERD đổi hàng và đánh giá')
# Sequential captions (including existing UI screenshots) and no duplicate figure numbers.
$fig=0;foreach($node in @($body.p)){if($node.InnerText -match '^Hình 3-\d+:(.*)$'){$fig++;SetText $node ("Hình 3-"+$fig+":"+$Matches[1])}}
# Make each newly cloned paragraph ID unique and mark fields for recalculation.
$w14='http://schemas.microsoft.com/office/word/2010/wordml';$paraCounter=4096
foreach($node in $body.SelectNodes('.//w:p',$ns)){$paraCounter++;$null=$node.SetAttribute('paraId',$w14,$paraCounter.ToString('X8'))}
foreach($field in $body.SelectNodes('.//w:fldChar',$ns)){if($field.GetAttribute('fldCharType',$w) -eq 'begin'){$null=$field.SetAttribute('dirty',$w,'true')}}
# Dedicated caption style for the automatic list of figures.
$styles=[xml](Read-Zip 'word/styles.xml');$sty=$styles.CreateElement('w','style',$w);$null=$sty.SetAttribute('type',$w,'paragraph');$null=$sty.SetAttribute('styleId',$w,'MocFigureCaption')
$name=$styles.CreateElement('w','name',$w);$null=$name.SetAttribute('val',$w,'Moc Figure Caption');$null=$sty.AppendChild($name);$based=$styles.CreateElement('w','basedOn',$w);$null=$based.SetAttribute('val',$w,'Normal');$null=$sty.AppendChild($based);$null=$styles.DocumentElement.AppendChild($sty)
foreach($node in @($body.p)){if($node.InnerText -match '^Hình [23]-\d+:'){$pr=$node.SelectSingleNode('./w:pPr',$ns);if(!$pr){$pr=$d.CreateElement('w','pPr',$w);$null=$node.PrependChild($pr)};$ps=$pr.SelectSingleNode('./w:pStyle',$ns);if(!$ps){$ps=$d.CreateElement('w','pStyle',$w);$null=$pr.PrependChild($ps)};$null=$ps.SetAttribute('val',$w,'MocFigureCaption')}}
$sdts=@($body.sdt);if($sdts.Count -ge 2){$instr=@($sdts[1].SelectNodes('.//w:instrText',$ns));if($instr.Count){$instr[0].InnerText=' TOC \h \z \t "Moc Figure Caption,1" ';for($i=1;$i -lt $instr.Count;$i++){$instr[$i].InnerText=''}}}
# Keep the original title styles and update TOC fields upon opening.
$settings=[xml](Read-Zip 'word/settings.xml');$set=$settings.CreateElement('w','updateFields',$w);$null=$set.SetAttribute('val',$w,'true');$null=$settings.DocumentElement.AppendChild($set)
if(Test-Path $out){Remove-Item -LiteralPath $out -Force}
$zip=[IO.Compression.ZipFile]::Open($out,'Create')
function WriteEntry($name,$data){$entry=$zip.CreateEntry($name,[IO.Compression.CompressionLevel]::Optimal);$s=$entry.Open();try{$bytes=[Text.UTF8Encoding]::new($false).GetBytes($data);$s.Write($bytes,0,$bytes.Length)}finally{$s.Dispose()}}
try{foreach($e in $z.Entries){switch($e.FullName){'word/document.xml'{WriteEntry $e.FullName $d.OuterXml};'word/_rels/document.xml.rels'{WriteEntry $e.FullName $rels.OuterXml};'word/settings.xml'{WriteEntry $e.FullName $settings.OuterXml};'word/styles.xml'{WriteEntry $e.FullName $styles.OuterXml};default{$entry=$zip.CreateEntry($e.FullName,[IO.Compression.CompressionLevel]::Optimal);$dest=$entry.Open();$source=$e.Open();try{$source.CopyTo($dest)}finally{$source.Dispose();$dest.Dispose()}}}};foreach($k in $newMedia.Keys){$null=[IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip,$newMedia[$k],$k)}}
finally{$zip.Dispose();$z.Dispose()}
Write-Output "Saved $out, $imageCount images, $fig figure captions"




