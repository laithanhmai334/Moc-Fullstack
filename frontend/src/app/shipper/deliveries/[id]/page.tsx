import { notFound } from "next/navigation";
import { ShipperDeliveryPage } from "@/features/delivery/ShipperPage";
import { isLongId } from "@/lib/ids";

export default async function Page({ params }: PageProps<"/shipper/deliveries/[id]">) {
  const { id } = await params;
  if (!isLongId(id)) notFound();
  return <ShipperDeliveryPage key={id} id={id} />;
}
