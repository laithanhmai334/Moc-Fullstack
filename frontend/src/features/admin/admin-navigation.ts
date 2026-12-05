export const adminSections = {
  orders: { label: "Đơn hàng", href: "/admin?tab=orders" },
  deliveries: { label: "Phân công giao hàng", href: "/admin/deliveries" },
  exchanges: { label: "Đổi hàng", href: "/admin?tab=exchanges" },
  products: { label: "Sản phẩm", href: "/admin" },
  advertisements: { label: "Quảng cáo", href: "/admin?tab=advertisements" },
  stock: { label: "Phiếu nhập kho", href: "/admin?tab=stock" },
  options: { label: "Danh mục & loại da", href: "/admin?tab=options" },
  customers: { label: "Khách hàng", href: "/admin?tab=customers" },
  reviews: { label: "Đánh giá", href: "/admin?tab=reviews" },
  reports: { label: "Báo cáo", href: "/admin?tab=reports" },
};

export type AdminSection = keyof typeof adminSections;
export type AdminTab = Exclude<AdminSection, "deliveries">;

export const adminGroups: ReadonlyArray<{
  label: string;
  sections: readonly AdminSection[];
}> = [
  { label: "Vận hành", sections: ["orders", "deliveries", "exchanges"] },
  { label: "Danh mục & kho", sections: ["products", "advertisements", "stock", "options"] },
  { label: "Khách hàng & đánh giá", sections: ["customers", "reviews"] },
];

export function resolveAdminTab(tab: string | string[] | undefined): AdminTab {
  if (
    typeof tab === "string" &&
    tab !== "deliveries" &&
    Object.hasOwn(adminSections, tab)
  ) {
    return tab as AdminTab;
  }
  return "products";
}
