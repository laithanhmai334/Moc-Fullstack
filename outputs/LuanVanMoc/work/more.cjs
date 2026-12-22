const fs=require('fs'),sharp=require('../../../frontend/node_modules/sharp')
const C='#163b50'
let art=''
function label(x,y,t,size=29,anchor='middle',bold=400){art+='<text font-family="Arial" font-size="'+size+'" font-weight="'+bold+'" text-anchor="'+anchor+'" x="'+x+'" y="'+y+'" fill="'+C+'">'+t+'</text>'}
function path(p,end=true){art+='<path d="'+p+'" stroke="'+C+'" stroke-width="3" fill="none" '+(end?'marker-end="url(#a)"':'')+'/>'}
function block(x,y,w,h,r=16){art+='<rect x="'+x+'" y="'+y+'" width="'+w+'" height="'+h+'" rx="'+r+'" fill="#edf5f5" stroke="'+C+'" stroke-width="3"/>'}
function circle(x,y,final=false){if(final)art+='<circle cx="'+x+'" cy="'+y+'" r="24" fill="white" stroke="'+C+'" stroke-width="3"/>'
art+='<circle cx="'+x+'" cy="'+y+'" r="16" fill="'+C+'"/>'}
function save(k){const svg='<svg width="1440" height="1080" xmlns="http://www.w3.org/2000/svg"><defs><marker id="a" markerWidth="10" markerHeight="10" refX="9" refY="5" orient="auto"><path d="M1 1 L9 5 L1 9" fill="none" stroke="'+C+'" stroke-width="1.4"/></marker></defs><rect width="100%" height="100%" fill="white"/>'+art+'</svg>';art='';return sharp(Buffer.from(svg)).png().toFile('model'+k+'.png')}
function cls(x,y,items){
block(x,y,530,253,0)
label(x+265,y+46,items[0],34,'middle',700)
path('M'+x+' '+(y+64)+'h530',false)
path('M'+x+' '+(y+184)+'h530',false)
items.slice(1).forEach((v,i)=>label(x+19,y+[110,155,230][i],v,29,'start'))}
function model(k,list,mult){
list.forEach((items,i)=>cls(i%2?880:30,14+Math.floor(i/2)*400,items))
for(let i=0;i<3;i++){
let y=139+i*400
path('M560 '+y+' H880',false)
label(609,y-16,mult[i][0]);label(830,y-16,mult[i][1])
label(720,y+40,mult[i][2],25)}
for(let i=0;i<2;i++){
let y=267+400*i
path('M295 '+y+' v147',false)
label(248,y+38,'1');label(247,y+124,mult[i+3])}
return save(k)}
function activity(k,a){
circle(480,27);path('M480 44V91')
block(125,93,710,90);label(480,148,a[0],31)
path('M480 183V249')
for(let i=0;i<2;i++){
let y=338+339*i
art+='<polygon points="133,'+y+' 480,'+(y-89)+' 827,'+y+' 480,'+(y+89)+'" fill="#f7f3e9" stroke="'+C+'" stroke-width="3"/>'
label(480,y+10,a[1+i*2])
path('M827 '+y+'H948');label(884,y-18,'[Sai]',25)
block(950,y-54,466,108);label(1183,y+9,a[2+i*2],27)
path('M1183 '+(y+54)+'v66');circle(1183,y+146,true)
path('M480 '+(y+89)+'V'+(i===0?588:859))
label(545,y+139,'[Đúng]',26)}
block(125,861,710,88);label(480,915,a[5],30)
path('M480 949V1000');circle(480,1026,true)
return save(k)}
async function main(){
await model(1,[['Đơn bán','− mã đơn, tổng tiền','− ngày giao, trạng thái','+ xác nhận()'],['Khách hàng','− mã tài khoản','− tên, trạng thái','+ xem lịch sử()'],['Dòng hàng','− số lượng, đơn giá','− giá vốn dòng','+ tính thành tiền()'],['Sản phẩm','− SKU, tên','− giá bán, tồn','+ kiểm tra tồn()'],['Dòng đổi','− lượng đổi','− giá món thay','+ kiểm tra giới hạn()'],['Yêu cầu đổi','− mã yêu cầu','− trạng thái, ngày nhận','+ duyệt()']],[['0..*','0..1','thuộc về'],['0..*','1','tham chiếu'],['1..*','1','nằm trong'],'1..*','0..*'])
await model(2,[['Nhà cung cấp','− mã đối tác','− tên, liên hệ','+ cập nhật()'],['Sản phẩm','− mã SKU','− thông tin danh mục','+ tra cứu()'],['Đơn mua','− khóa yêu cầu','− hạn thanh toán','+ nhận hàng()'],['Phiếu nhập','− mã phiếu','− thời điểm nhận','+ ghi nhận tồn()'],['Dòng mua','− số lượng','− đơn giá nhập','+ tính giá trị()'],['Mặt hàng đặt mua','− mã sản phẩm','− tên tại lúc đặt','+ đối chiếu SKU()']],[['1','0..*','cung ứng'],['0..1','0..1','sinh phiếu'],['0..*','1','tham chiếu'],'0..*','1..*'])
circle(80,117)
path('M96 117H205')
for(let [x,y,t] of [[205,67,'Chờ xác nhận'],[875,67,'Đã xác nhận'],[875,430,'Đang giao'],[875,835,'Đã giao'],[205,430,'Đã hủy']]){block(x,y,360,100,29);label(x+180,y+62,t,34)}
path('M565 117H875');label(720,91,'Chấp nhận đơn')
path('M1055 167V430');label(1070,300,'Xuất phát',28,'start')
path('M1055 530V835');label(1070,682,'Giao thành công',28,'start')
path('M385 167V430');label(405,295,'Hủy hợp lệ',28,'start')
path('M875 480H565');label(720,449,'Hủy khi đang giao',24)
path('M875 885H385V786');path('M385 530V734');circle(385,760,true)
path('M875 143H730V388H510V430');label(748,347,'Hủy theo quyền',25,'start')
await save(3)
await activity(4,['Đọc dòng hàng và lịch sử nhận','Còn hạn và còn lượng?','Dừng tạo yêu cầu','Giá thay trong giới hạn?','Chọn lại phương án','Lưu yêu cầu để kiểm tra bằng chứng'])
await activity(5,['Đọc số dư của ngăn kho được chọn','Số dư còn khớp?','Yêu cầu đọc lại sổ','Số đếm hợp lệ?','Kiểm tra lại số đếm','Ghi chênh lệch và ngày kiểm tiếp theo'])
await activity(6,['Nhận yêu cầu chốt bảng lương','Kỳ đủ điều kiện chốt?','Giữ bảng lương mở','Dữ liệu còn khớp?','Tính lại căn cứ trả','Lưu quyết toán kèm chứng từ hợp lệ'])
}
main()
