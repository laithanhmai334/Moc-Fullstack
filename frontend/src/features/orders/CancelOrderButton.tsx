"use client";
import { useState } from "react";
import { api,json,message } from "@/lib/api";
import type { Order } from "@/types";
export function CancelOrderButton({order,path,onCancelled}:{order:Order;path:string;onCancelled:(order:Order)=>void}){
 const [busy,setBusy]=useState(false),[error,setError]=useState("");
 if(order.status!=="PENDING" || order.payment?.status!=="UNPAID" || !["COD","SEPAY"].includes(order.payment.method))return null;
 async function cancel(){
  if(!window.confirm("Hủy đơn hàng này? Vui lòng dừng thanh toán nếu đơn bị hủy."))return;
  setBusy(true);setError("");
  try{const updated=await api<Order>(`${path}/cancel`,json("POST",{}));onCancelled(updated);}
  catch(e){setError(message(e));}finally{setBusy(false);}
 }
 return <div className="order-cancel-actions">
  <button type="button" className="chip order-cancel-button" disabled={busy} onClick={()=>void cancel()}>{busy?"Đang hủy…":"Hủy đơn hàng"}</button>
  {error&&<p className="error" role="alert">{error}</p>}
 </div>;
}
