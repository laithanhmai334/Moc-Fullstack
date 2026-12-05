import { CustomerOrders } from "@/features/orders/CustomerOrders";
import { isLongId } from "@/lib/ids";
import { redirect } from "next/navigation";
export default async function Page({ searchParams }: PageProps<"/orders">) {
  const { placed } = await searchParams;
  if (typeof placed === "string" && isLongId(placed)) redirect(`/orders/${placed}?placed=1`);
  return (
    <main>
      <h1>Đơn hàng của bạn</h1>
      <CustomerOrders />
    </main>
  );
}
