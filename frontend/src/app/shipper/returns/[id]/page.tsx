import { notFound } from "next/navigation";
import { ShipperExchangeDetail } from "@/features/delivery/ShipperExchangeDetail";
import { isLongId } from "@/lib/ids";

export default async function Page({ params, searchParams }: PageProps<"/shipper/returns/[id]">) {
  const [{ id }, { task }] = await Promise.all([params, searchParams]);
  if (!isLongId(id)) notFound();
  const kind = task === "pickup" || task === "delivery" ? task : undefined;
  return <ShipperExchangeDetail key={`${id}:${kind}`} id={id} kind={kind} />;
}
