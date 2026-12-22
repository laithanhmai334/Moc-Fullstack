const fs=require('fs'),sharp=require('../../../frontend/node_modules/sharp')
const rows=f=>fs.readFileSync(f,'utf8').trim().split(/\r?\n/).map(r=>r.split('|'))
const cases=[...rows('flows.psv'),...rows('extra.psv')]
const groups=[
['Danh tính và truy cập',1,2,3,4,14,48],
['Tìm kiếm và tư vấn',5,6,7,8,9,10],
['Giỏ hàng và giao dịch',11,12,13,15,16,17],
['Điều phối đơn bán',18,19,20,21,22,23],
['Bảo quản kiện và thu hộ',24,25,26,27,28,29],
['Hoàn tiền và đổi hàng',30,31,32,33,34,35],
['Sản phẩm và nguồn cung',36,37,38,39,40,41],
['Nhân sự và trách nhiệm',42,43,44,45,46,47],
['Điều hành cửa hàng',49,50,51,52,53,54],
['Kho và nhân sự',55,56,57,58,59,60]]
const ink='#183345',teal='#115951'
let svg=''
const line=(x,y,a,b,d=false)=>svg+='<path d="M'+x+' '+y+' L'+a+' '+b+'" stroke="'+ink+'" stroke-width="2.4" '+(d?'stroke-dasharray="10 7"':'')+'/>'
const rect=(x,y,w,h,c='#edf4f5')=>svg+='<rect x="'+x+'" y="'+y+'" width="'+w+'" height="'+h+'" fill="'+c+'" stroke="'+ink+'" stroke-width="2"/>'
function txt(x,y,s,size=29,weight=400,align='middle',width=1200){
const props=s.length*size*.51>width?' textLength="'+width+'" lengthAdjust="spacingAndGlyphs"':''
svg+='<text font-family="Arial" x="'+x+'" y="'+y+'" font-size="'+size+'" font-weight="'+weight+'" text-anchor="'+align+'" fill="'+ink+'"'+props+'>'+s.replaceAll('&','&amp;')+'</text>'}
function actor(x,y,s){svg+='<circle cx="'+x+'" cy="'+y+'" r="16" fill="white" stroke="'+ink+'" stroke-width="3"/>'
line(x,y+16,x,y+55);line(x-30,y+28,x+30,y+28);line(x,y+55,x-23,y+78);line(x,y+55,x+23,y+78);txt(x,y+111,s,28,600)}
function arrow(x,y,z,s,d=false){
line(x,y,z,y,d)
let e=z+(x>z?17:-17)
svg+='<path d="M'+e+' '+(y-9)+' L'+z+' '+y+' L'+e+' '+(y+9)+(d?'':' Z')+'" stroke="'+ink+'" stroke-width="3" fill="'+(d?'none':ink)+'"/>'
txt((x+z)/2,y-13,s,28,400,'middle',Math.abs(x-z)-26)}
async function save(name,h){
const data='<svg width="1440" height="'+h+'" xmlns="http://www.w3.org/2000/svg"><rect width="100%" height="100%" fill="white"/>'+svg+'</svg>'
svg=''
await sharp(Buffer.from(data)).png().toFile(name+'.png')}
async function main(){
for(const [i,c] of cases.entries()){
if(c.length!==12) throw Error(i)
const [tc,title,who,domain,req,check,yes,action,ok,no,err]=c
rect(4,4,1430,925,'white')
rect(4,4,186,50)
txt(95,39,'sd   UC'+(i+1+'').padStart(2,'0'),28,700)
actor(166,86,who)
rect(563,105,314,82);txt(720,157,who==='SePay'?'Webhook':'Giao diện Mộc',31,600)
rect(1111,105,300,82);txt(1261,157,domain,31,600,'middle',274)
for(const x of [166,720,1261])line(x,203,x,900,true)
arrow(166,280,720,req)
arrow(720,355,1261,check)
rect(32,395,1363,471,'none');rect(32,395,96,50);txt(80,430,'alt',29,700)
txt(167,433,'['+yes+']',29,600,'start')
line(1261,474,1344,474);line(1344,474,1344,517);arrow(1344,517,1261,'')
txt(1225,502,action,29,400,'end',480)
arrow(1261,575,720,ok,true)
arrow(720,625,166,'Hiển thị kết quả',true)
line(32,659,1395,659,true)
txt(167,701,'['+no+']',29,600,'start')
arrow(1261,764,720,err,true)
arrow(720,829,166,'Thông báo tình trạng',true)
await save('seq'+i,936)
}
for(const [i,[name,...ids]] of groups.entries()){
rect(378,10,1045,1120,'white')
txt(900,62,'Mộc • '+name,35,700)
const actors=[...new Set(ids.map(n=>cases[n-1][2]))]
actors.forEach((a,k)=>{
const y=575+(k-(actors.length-1)/2)*Math.min(215,978/Math.max(1,actors.length-1))
actor(165,y-50,a)
ids.forEach((n,j)=>{if(cases[n-1][2]===a)line(222,y,496,161+172*j)})})
ids.forEach((n,j)=>{
const y=161+172*j
svg+='<ellipse cx="913" cy="'+y+'" rx="417" ry="70" fill="#eef6f4" stroke="'+teal+'" stroke-width="2.5"/>'
txt(913,y+10,'UC'+String(n).padStart(2,'0')+'  '+cases[n-1][1],30,500,'middle',762)})
await save('use'+i,1140)}
fs.writeFileSync('groups.json',JSON.stringify(groups))
}
main()
