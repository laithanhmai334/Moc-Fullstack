import { notFound } from "next/navigation";
import { ShipperExchangeOriginalOrder } from "@/features/delivery/ShipperExchangeDetail";
import { isLongId } from "@/lib/ids";

export default async function Page({ params, searchParams }: PageProps<"/shipper/returns/[id]/order">) {
  const [{ id }, { task }] = await Promise.all([params, searchParams]);
  if (!isLongId(id)) notFound();
  const kind = task === "pickup" || task === "delivery" ? task : undefined;
  return <ShipperExchangeOriginalOrder key={id} id={id} kind={kind} />;
}
