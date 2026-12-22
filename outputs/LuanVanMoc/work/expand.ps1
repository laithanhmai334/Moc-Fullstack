$ErrorActionPreference='Stop'
$root=(Get-Location).Path
$cases=Import-Csv (Get-Item outputs/*/Moc-400-Testiny-Viet.csv) -Encoding utf8
$pics=Get-ChildItem 'C:/Users/truon/.codex/visualizations/2026/12/02/01a23755-b6a9-7153-8a88-5738706b7f22/moc-screens' -Recurse -Filter *.png | Sort-Object FullName
$lookup=@{}
foreach($c in $cases){$lookup[$c.title.Split(' ')[0]]=$c}
Set-Location $PSScriptRoot
Add-Type -AssemblyName System.Drawing
$base=Get-Content draft.html -Raw -Encoding utf8
$flows=Get-Content flows.psv,extra.psv -Encoding utf8
$sets=Get-Content groups.json -Raw -Encoding utf8 | ConvertFrom-Json
$steps=Get-Content steps.txt -Encoding utf8
$notes=Get-Content screens.psv -Encoding utf8
function Enc($s){[Net.WebUtility]::HtmlEncode($s)}
function Figure($name,$w,$h,$caption){
"<p class=c style='margin:0;line-height:normal'><img src='$name.png' width='$w' height='$h'></p><p class=c style='font-size:11.5pt;margin:4pt 0 7pt'><i>$caption</i></p>"
}
function Heading($level,$title){
"<h$level style='page-break-before:always'>$title</h$level>"
}
$intro=@(
'Khi khách đăng nhập, hệ thống xác định tài khoản rồi mới xét quyền trên đối tượng cụ thể. Bản ghi thông báo và đơn hàng đều có phạm vi người nhận riêng. Hai người có cùng vai trò khách hàng vẫn có thể nhận kết quả khác nhau khi mở cùng một đường dẫn.',
'Bảng hỏi dành cho người chưa xác định được loại da. Với khách đã có hồ sơ, ngân sách và thành phần cần tránh tham gia trực tiếp vào phép lọc. Kết quả gợi ý chuyển sang giỏ khi người mua tự chọn số lượng. Từ thời điểm đó, giao dịch chịu quy tắc kiểm tra giá và tồn như mọi sản phẩm khác.',
'Khi người mua xác nhận báo giá, quyền quyết định chuyển từ trình duyệt sang dịch vụ đặt hàng. Người mua và SePay tác động lên cùng đơn ở những thời điểm độc lập. Sự kiện chuyển khoản được đối chiếu ngay cả khi người dùng đã đóng trang.',
'Đơn đã xác nhận cần được điều phối theo lịch. Trước lúc lấy kiện, cửa hàng vẫn kiểm soát hiện vật tại kho. Sau lúc lấy, mọi quyết định hủy hay giao lại phải xét đến vị trí của kiện và người chịu trách nhiệm.',
'Tiền và hàng có thể chuyển giao ở hai thời điểm khác nhau. Một người đã trả kiện về kho vẫn có thể đang giữ tiền của đơn khác. Quản trị viên cần đối chiếu theo từng mã đơn, tránh dùng số dư của người giao để suy luận vị trí của kiện.',
'Đổi hàng phát sinh hai chiều vận chuyển. Mỗi chiều có thể giao cho một người khác nhau và cần bằng chứng riêng. Khoản hoàn tiền được xét theo số đã thu và lịch sử hoàn. Việc chuyển trả hiện vật cho khách vẫn cần được theo dõi độc lập.',
'Dữ liệu danh mục quyết định sản phẩm nào có thể được giới thiệu. Phiếu kho quyết định số lượng có thể phân bổ. Một đơn mua còn mở cho biết lượng dự kiến về, trong khi hàng đã nhận mới là căn cứ ghi nhận khoản phải trả.',
'Hồ sơ, ca và kết quả công việc cung cấp dữ liệu cho kỳ lương. Phản hồi về trách nhiệm phải được giải quyết trên từng sự cố. Khi quyết định bị thu hồi, tác động đến khoản chưa trả và chứng từ đã chốt cần được xét riêng.',
'Người vận hành thiết lập quảng cáo và xác nhận đơn bán. Quản trị viên đối chiếu báo cáo theo tháng với các chứng từ đầu vào. Chi phí nhập hàng đi vào giá vốn theo dòng bán nên cần tránh cộng toàn bộ giá trị đơn mua thêm lần nữa.',
'Các nghiệp vụ cuối kỳ bao gồm kiểm kê lượng thực có, đối chiếu công và ghi nhận khoản chi. Thành phần đặt hàng gọi bước phân bổ kho khi phát sinh nhu cầu xuất. Tác nhân này biểu diễn ranh giới của phân hệ kho trong kiến trúc nội bộ.')
$more=foreach($i in 0..9){
$set=$sets[$i]
$sec=$i+1
if($i -eq 0){Heading 2 '3.7 Mô hình ca sử dụng và trình tự nghiệp vụ'
'<p>Sơ đồ ca sử dụng xác định tác nhân chính của mỗi công việc. Trong sơ đồ tuần tự, thời gian đi từ trên xuống. Khung alt thể hiện một nhánh thành công và một tình huống cần xử lý. Các đường đứt biểu diễn phản hồi. Tên trên đường sống biểu thị trách nhiệm nghiệp vụ ở mức phân tích, có thể bao gồm nhiều lớp Java hoặc thành phần giao diện. Mã kiểm thử dẫn đến phụ lục C.</p>'
"<h3>3.7.$sec $($set[0])</h3>"
}else{Heading 2 "3.7.$sec $($set[0])"}
Figure "use$i" 530 420 "Hình 3.$(4+$i*7). Ca sử dụng của nhóm $($set[0].ToLower())"
"<p>$($intro[$i])</p>"
foreach($j in 1..6){
$n=$set[$j]
$code='UC{0:D2}' -f $n
$a=$flows[$n-1].Split('|')
$tc=$lookup[$a[0]]
if(!$tc){throw $a[0]}
Heading 3 "$code. $($a[1])"
"<p>$($a[11])</p>"
Figure "seq$($n-1)" 556 361 "Hình 3.$(4+$i*7+$j). Trình tự xử lý của $code"
"<p style='font-size:12pt;text-indent:0'><b>Tác nhân chính.</b> $($a[2]). <b>Dữ liệu đầu vào.</b> $($a[4]).</p>"
"<p style='font-size:12pt;text-indent:0'><b>Tình huống thử.</b> $($steps[$n-1])</p>"
"<p style='font-size:12pt;text-indent:0'><b>Kỳ vọng của $($a[0]).</b> $(Enc $tc.expected_result)</p>"
}
}
$gallery=foreach($i in 0..40){
$v=$notes[$i].Split('|')
$pic=$pics[$i]
$dim=[Drawing.Image]::FromFile($pic.FullName)
$h=[math]::Min(602,[math]::Round(578*$dim.Height/$dim.Width))
$w=[math]::Round($h*$dim.Width/$dim.Height)
$dim.Dispose()
Copy-Item -LiteralPath $pic.FullName -Destination "ui$i.png" -Force
$role=switch($i){0{'3.8 Giao diện cửa hàng công khai'} 11{'3.9 Mua hàng với tư cách khách vãng lai'} 14{'3.10 Giao diện khách hàng có tài khoản'} 22{'3.11 Giao diện quản trị cửa hàng'} 37{'3.12 Giao diện người giao hàng'}}
if($role){Heading 2 $role
if($i -eq 0){'<p style="font-size:11.5pt">Các hình 3.74 đến 3.114 được chụp từ Mộc trên Chromium với dữ liệu thử ngày 02/12/2026. Một số chức năng quản trị được mở rộng sau lần ghi hình này. Mô hình ở mục 3.7 mô tả nghiệp vụ theo mã nguồn khảo sát.</p>';$w=[math]::Round($w*0.84);$h=[math]::Round($h*0.84)}
}else{Heading 3 $v[0]}
Figure "ui$i" $w $h "Hình 3.$(74+$i). $($v[0])"
"<p>$($v[1])</p>"
}
$appendix=foreach($g in ($cases | Group-Object folder)){
$idx++
if($idx -eq 1){'<h1>PHỤ LỤC C. TIÊU CHÍ NGHIỆM THU</h1><p>Phụ lục trình bày 400 tình huống theo bộ ca kiểm thử [7]. Cột cuối ghi điều kiện để kết luận đạt. Kết quả chạy độc lập của thuật toán và số liệu tự động đã lưu được trình bày tại chương 4.</p>'}
if($idx -eq 1){"<h2>C.$idx $($g.Name)</h2>"}else{Heading 2 "C.$idx $($g.Name)"}
'<table><tr><th width=75>Mã ca</th><th width=185>Tình huống</th><th width=323>Tiêu chí chấp nhận</th></tr>'
foreach($test in $g.Group){
$parts=$test.title -split ' · ',2
"<tr><td width=75>$($parts[0])</td><td width=185>$(Enc $parts[1])</td><td width=323>$(Enc $test.expected_result)</td></tr>"
}
'</table>'
}
$base=$base.Replace('<h1>Chương 4.',($more -join '')+($gallery -join '')+'<h1>Chương 4.').Replace('</body>',($appendix -join '')+'</body>')
$base=$base.Replace('<h1>MỤC LỤC</h1>','<p class=c style="page-break-before:always;font-size:16pt"><b>MỤC LỤC</b></p>')
Set-Content expanded.html $base -Encoding utf8BOM
"Images $([regex]::Matches($base,'<img ').Count) / tests $($cases.Count) / groups $idx"

