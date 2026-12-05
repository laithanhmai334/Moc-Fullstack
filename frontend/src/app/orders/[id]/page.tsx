import { notFound } from "next/navigation";
import { CustomerOrderDetail } from "@/features/orders/CustomerOrders";
import { isLongId } from "@/lib/ids";

export default async function Page({ params, searchParams }: PageProps<"/orders/[id]">) {
  const [{ id }, { placed }] = await Promise.all([params, searchParams]);
  if (!isLongId(id)) notFound();
  return <main><CustomerOrderDetail key={id} id={id} placed={placed === "1"} /></main>;
}
