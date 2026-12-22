import { ShipperPayrollPage } from "@/features/delivery/ShipperPayrollPage";

export default async function Page({ searchParams }: PageProps<"/shipper/payroll">) {
  const { month } = await searchParams;
  const period = typeof month === "string" ? month : undefined;
  return <ShipperPayrollPage key={period} initialMonth={period} />;
}
