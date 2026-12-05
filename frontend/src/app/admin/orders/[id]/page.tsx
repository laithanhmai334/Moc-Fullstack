import { notFound } from "next/navigation";
import { AdminWorkspace } from "@/features/admin/AdminWorkspace";
import { OrderDetail } from "@/features/orders/OrderDetail";
import { isLongId } from "@/lib/ids";

export default async function Page({
  params,
}: PageProps<"/admin/orders/[id]">) {
  const { id } = await params;
  if (!isLongId(id)) notFound();
  return (
    <AdminWorkspace section="orders" detail>
      <OrderDetail key={id} id={id} admin />
    </AdminWorkspace>
  );
}
