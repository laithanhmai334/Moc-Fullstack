$ErrorActionPreference='Stop'
Set-Location $PSScriptRoot
$base=Get-Content expanded.html -Raw
$models=@(
@('Mô hình lớp của giao dịch bán','Mô hình diễn tả lớp nghiệp vụ ở mức khái niệm. Một đơn chưa liên kết có thể thiếu tài khoản khách hàng. Mỗi dòng của đơn gắn một sản phẩm, đồng thời giữ thông tin bán độc lập với dữ liệu hiện tại. Dòng đổi tham chiếu mặt hàng nguồn để giới hạn lượng có thể đổi.','Khi có nhiều lần đổi liên tiếp, định danh lần đổi nguồn bổ sung ngữ cảnh cho dòng hàng. Đây là lý do chỉ dùng mã sản phẩm sẽ không phân biệt được món mới nhận và món còn lại từ lần mua gốc.'),
@('Mô hình lớp của nghiệp vụ mua hàng','Đơn mua và phiếu nhập có vòng đời riêng. Đơn chưa nhận hàng chưa có phiếu. Phiếu nhập thủ công có thể tồn tại độc lập với đơn mua. Quan hệ tùy chọn hai đầu cho phép biểu diễn cả hai tình huống.','Thông tin mặt hàng đặt mua thể hiện góc nhìn của giao dịch. Khi đối tác đổi tên hoặc danh mục được chỉnh sửa, chứng từ vẫn cần giữ nội dung tại lúc đặt. Các phép toán trong sơ đồ mô tả trách nhiệm của lớp ở mức phân tích.'),
@('Trạng thái của đơn bán','Trạng thái đã giao và đã hủy khép lại tiến trình chính của đơn bán. Chúng có thể mở ra công việc khác như kiểm hàng, xử lý khoản chuyển đến muộn hoặc nhận yêu cầu đổi. Hình chỉ biểu diễn các bước thuộc vòng đời đơn, lược bỏ điều kiện riêng theo vai trò.','Quyền hủy ở mỗi bước khác nhau. Ví dụ, khách không thể tự hủy sau khi hàng đã xuất phát. Nếu cửa hàng xử lý hủy trong chặng giao, số lượng trở lại kho phải theo kết quả kiểm nhận.'),
@('Hoạt động xét điều kiện đổi hàng','Hai câu hỏi được kiểm tra theo thứ tự. Dòng hàng còn quyền đổi mới được xét phương án thay thế. Khi hai món thay được chọn, tổng đơn giá của cả hai phải nằm trong giới hạn áp dụng cho một đơn vị trả.','Một yêu cầu qua bước này còn phải được kiểm tra chứng cứ, chủ sở hữu và tồn thay tại lúc duyệt. Phân tách hai thời điểm giúp tránh diễn giải việc tiếp nhận yêu cầu thành cam kết đã giữ hàng.'),
@('Hoạt động kiểm kê một ngăn kho','Ngăn kho là lượng gắn với một lô cụ thể hoặc phần chưa phân lô của sản phẩm. Nhân viên ghi số trên sổ khi bắt đầu kiểm đếm, sau đó nhập số thực tế. Hai nhánh dừng tương ứng với sai lệch phiên bản và dữ liệu nhập chưa hợp lệ.','Nếu số dư đã thay đổi, cần xem giao dịch bán, nhận hoặc điều chuyển xen giữa trước khi kiểm lại. Tự động lấy chênh lệch từ số cũ có thể làm cùng một lần xuất kho bị trừ hai lần.'),
@('Hoạt động kiểm soát quyết toán lương','Mô hình bắt đầu khi quản trị viên đã tập hợp chứng từ. Kỳ lương phải đủ điều kiện xử lý. Dữ liệu dùng để chốt cần khớp dữ liệu đã được kiểm tra, bao gồm công, nhiệm vụ và các khoản điều chỉnh.','Khi một ca vừa được cập nhật, người duyệt cần xem số tiền tính lại trước khi tiếp tục. Kết quả thành công tạo căn cứ để nhân viên đối chiếu và xác nhận đã nhận tiền ở bước sau.')
)
$sections=foreach($i in 1..6){
$m=$models[$i-1]
$heading=if($i -eq 1){'<h2 style="page-break-before:always">3.13 Mô hình lớp, trạng thái và hoạt động</h2><h3>'}else{'<h3 style="page-break-before:always">'}
"$heading 3.13.$i $($m[0])</h3><p>$($m[1])</p><p class=c style='line-height:normal'><img src='model$i.png' width=560 height=420></p><p class=c style='font-size:12pt'><i>Hình 3.$(114+$i). $($m[0])</i></p><p>$($m[2])</p>"
}
$base=$base.Replace('<h1>Chương 4.',($sections -join '')+'<h1>Chương 4.')
$rows=Get-Content flows.psv,extra.psv
$matchesFig=[regex]::Matches($base,'<i>Hình 3\.(\d+)\. ([^<]+)</i>')
if($matchesFig.Count -ne 120){throw $matchesFig.Count}
$list=foreach($f in $matchesFig){
$id=[int]$f.Groups[1].Value
$name=$f.Groups[2].Value
if($name -match 'của UC(\d+)'){$name=$rows[[int]$Matches[1]-1].Split('|')[1]+' (UC'+$Matches[1]+')'}
$name=$name.Replace('Ca sử dụng của nhóm','Ca sử dụng về')
if(($id-1)%24 -eq 0){
$part=[int](($id-1)/24)+1
"<p class=c style='font-size:15pt;page-break-before:always;margin-bottom:14pt'><b>DANH MỤC HÌNH VẼ ($part/5)</b></p>"
}
"<p style='font-size:11.5pt;line-height:125%;margin:0 0 6pt;text-indent:0;text-align:left'><a style='color:#17384b;text-decoration:none' href='#fig$id'>Hình 3.$id. $name</a></p>"
$base=$base.Replace($f.Value,"<a name='fig$id'>$($f.Value)</a>")
}
$base=$base.Replace('<h1>DANH MỤC TỪ VIẾT TẮT',($list -join '')+'<h1>DANH MỤC TỪ VIẾT TẮT')
$base=$base.Replace('thanh toán đã thanh toán','đã xác nhận thanh toán').Replace('hệ thống thực hiện bước sau đây','hệ thống xử lý')
Set-Content expanded.html $base -Encoding utf8BOM
