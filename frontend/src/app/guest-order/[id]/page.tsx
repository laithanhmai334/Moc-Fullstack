import { notFound } from "next/navigation";
import { OrderDetail } from "@/features/orders/OrderDetail";
import { isLongId } from "@/lib/ids";

export const metadata = { robots: { index: false, follow: false } };

export default async function Page({ params, searchParams }: PageProps<"/guest-order/[id]">) {
  const { id } = await params;
  if (!isLongId(id)) notFound();
  const { placed } = await searchParams;
  return <main><OrderDetail id={id} placed={placed === "1"} guest /></main>;
}
