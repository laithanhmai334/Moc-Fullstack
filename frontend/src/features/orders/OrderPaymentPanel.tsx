"use client";
import { SepayVaPayment } from "./SepayVaPayment";
import type { Order } from "@/types";
export function OrderPaymentPanel({order,admin=false,path}:{order:Order;admin?:boolean;path:string}){
 const p=order.payment;
 if(!p)return <p className="error" role="alert">Chưa tải được thông tin thanh toán.</p>;
 if(p.method==="SEPAY")return <SepayVaPayment order={order} admin={admin} path={path}/>;
 if(order.status==="CANCELLED")return <p>Đơn hàng đã hủy.</p>;
 if(p.method==="COD")return <section className="bank-payment"><strong>Thanh toán khi nhận hàng (COD)</strong><p>{p.status==="PAID"?"Đã thanh toán":"Chưa thanh toán · Thu tiền khi giao hàng"}</p></section>;
 return <p>Phương thức cũ · {p.status==="PAID"?"Đã thanh toán":"Liên hệ cửa hàng để đối soát"}</p>;
}
