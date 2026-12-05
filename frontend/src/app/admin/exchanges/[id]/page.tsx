import { notFound } from "next/navigation";
import { AdminWorkspace } from "@/features/admin/AdminWorkspace";
import { AdminExchangeDetail } from "@/features/aftersale/AdminExchangeDetail";
import { adminExchangeListHref } from "@/features/aftersale/adminExchangeNavigation";
import { isLongId } from "@/lib/ids";

export default async function Page({
  params,
  searchParams,
}: PageProps<"/admin/exchanges/[id]">) {
  const [{ id }, query] = await Promise.all([params, searchParams]);
  if (!isLongId(id)) notFound();
  return (
    <AdminWorkspace section="exchanges" detail>
      <AdminExchangeDetail
        key={id}
        id={id}
        backHref={adminExchangeListHref(query.status, query.page)}
      />
    </AdminWorkspace>
  );
}
