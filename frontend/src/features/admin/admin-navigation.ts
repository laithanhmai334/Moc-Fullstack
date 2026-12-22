export const adminSections = {
  myFaults: { label: "Lỗi của tôi", href: "/faults" },
  myPayroll: { label: "Lương của tôi", href: "/staff/payroll" },
  orders: { label: "Đơn hàng", href: "/admin?tab=orders" },
  purchases: { label: "Nhà cung cấp & đơn mua", href: "/admin?tab=purchases" },
  inventory: { label: "Lô hàng & kiểm kê", href: "/admin?tab=inventory" },
  promotions: { label: "Mã giảm giá", href: "/admin?tab=promotions" },
  finance: { label: "Tài chính", href: "/admin?tab=finance" },
  deliveries: { label: "Quản lý shipper", href: "/admin/deliveries" },
  shipperPayroll: { label: "Lương nhân viên & shipper", href: "/admin/shipper-payroll" },
  staff: { label: "Duyệt hồ sơ & ca làm", href: "/admin/staff" },
  employees: { label: "Quản lý nhân viên", href: "/admin/employees" },
  faults: { label: "Quản lý lỗi", href: "/admin/faults" },
  exchanges: { label: "Đổi hàng", href: "/admin?tab=exchanges" },
  products: { label: "Sản phẩm", href: "/admin?tab=products" },
  advertisements: { label: "Quảng cáo", href: "/admin?tab=advertisements" },
  stock: { label: "Phiếu nhập kho", href: "/admin?tab=stock" },
  options: { label: "Danh mục & loại da", href: "/admin?tab=options" },
  customers: { label: "Khách hàng", href: "/admin?tab=customers" },
  reviews: { label: "Đánh giá", href: "/admin?tab=reviews" },
  reports: { label: "Tổng quan", href: "/admin" },
};

export type AdminSection = keyof typeof adminSections;
export type AdminTab = Exclude<AdminSection, "deliveries" | "shipperPayroll" | "employees" | "faults" | "staff" | "myFaults" | "myPayroll">;

export const adminGroups: ReadonlyArray<{
  label: string;
  sections: readonly AdminSection[];
}> = [
  { label: "Vận hành", sections: ["orders", "deliveries", "exchanges", "shipperPayroll", "employees", "faults", "staff"] },
  { label: "Danh mục & kho", sections: ["products", "advertisements", "promotions", "purchases", "stock", "inventory", "options"] },
  { label: "Khách hàng & đánh giá", sections: ["customers", "reviews"] },
];

export function resolveAdminTab(tab: string | string[] | undefined): AdminTab {
  if (
    typeof tab === "string" &&
    tab !== "myFaults" &&
    tab !== "myPayroll" &&
    tab !== "deliveries" &&
    tab !== "shipperPayroll" &&
    tab !== "employees" &&
    tab !== "faults" &&
    tab !== "staff" &&
    Object.hasOwn(adminSections, tab)
  ) {
    return tab as AdminTab;
  }
  return "reports";
}
