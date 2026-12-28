import { randomUUID } from "node:crypto";
import { expect, test as base } from "@playwright/test";
import { approveShipper, MocApi, syntheticAccount, vietnamDate, type Option, type Product } from "./api";

type Actor = { api: MocApi; id: number };
type Catalog = {
  product: Product;
  replacement: Product;
  supplier: Option;
  category: Option;
};

export const test = base.extend<
  {
    actor: () => Promise<MocApi>;
    customer: Actor;
    newShipper: () => Promise<Actor>;
    shipper: Actor;
    catalog: Catalog;
  },
  { admin: MocApi }
>({
  admin: [
    async ({ playwright }, use) => {
      const baseURL = process.env.E2E_BASE_URL;
      const email = process.env.E2E_ADMIN_EMAIL;
      const password = process.env.E2E_ADMIN_PASSWORD;
      if (!baseURL || !email || !password) {
        throw new Error(
          "Cần E2E_BASE_URL, E2E_ADMIN_EMAIL và E2E_ADMIN_PASSWORD của môi trường kiểm thử.",
        );
      }
      const target = new URL(baseURL);
      if (
        !["http:", "https:"].includes(target.protocol) ||
        target.username ||
        target.password
      ) {
        throw new Error(
          "E2E_BASE_URL phải là URL HTTP(S) của ứng dụng kiểm thử.",
        );
      }
      const context = await playwright.request.newContext({
        baseURL: target.origin,
      });
      try {
        const api = new MocApi(context);
        const admin = await api.login({ email, password });
        expect(admin.role).toBe("ADMIN");
        await use(api);
      } finally {
        await context.dispose();
      }
    },
    { scope: "worker" },
  ],

  actor: async ({ playwright, baseURL }, use) => {
    if (!baseURL) throw new Error("Cần E2E_BASE_URL của môi trường kiểm thử.");
    const contexts: Awaited<
      ReturnType<typeof playwright.request.newContext>
    >[] = [];
    try {
      await use(async () => {
        const context = await playwright.request.newContext({ baseURL });
        contexts.push(context);
        return new MocApi(context);
      });
    } finally {
      await Promise.all(contexts.map((context) => context.dispose()));
    }
  },

  customer: async ({ actor }, use) => {
    const api = await actor();
    const { id } = await api.register();
    await use({ api, id });
  },

  newShipper: async ({ admin, actor }, use) => {
    await use(async () => {
      const api = await actor();
      const credentials = syntheticAccount();
      const { id } = await api.register(credentials);
      await admin.send(`/admin/delivery/users/${id}/shipper`, {
        method: "PATCH",
      });
      const shipper = await api.login(credentials);
      expect(shipper.role).toBe("SHIPPER");
      await approveShipper(api, admin, id);
      return { api, id };
    });
  },

  shipper: async ({ newShipper }, use) => {
    await use(await newShipper());
  },

  catalog: async ({ admin }, use) => {
    const [[category], [skin], [supplier]] = await Promise.all([
      admin.json<Option[]>("/categories"),
      admin.json<Option[]>("/skin-types"),
      admin.json<Option[]>("/admin/suppliers"),
    ]);
    if (!category || !skin || !supplier)
      throw new Error(
        "Thiếu danh mục, loại da hoặc nhà cung cấp từ dữ liệu seed.",
      );
    const create = (price: number) => {
      const code = randomUUID().slice(0, 12);
      return admin.json<Product>(
        "/admin/products",
        {
          method: "POST",
          data: {
            sku: `E2E-${code}`,
            name: `Sản phẩm kiểm thử ${code}`,
            description: "Sản phẩm tổng hợp dùng cho kiểm thử.",
            categoryId: category.id,
            supplierId: supplier.id,
            skins: skin.name,
            ingredients: "Glycerin",
            price,
            active: true,
            imageUrl: "/images/products/MOC-CL-001.webp",
          },
        },
        201,
      );
    };
    const product = await create(120000);
    const replacement = await create(60000);
    await admin.send("/admin/stock-receipts", {
      method: "POST",
      data: {
        requestKey: randomUUID(),
        supplierId: supplier.id,
        items: [product, replacement].map(({ id: productId }) => ({
          productId,
          quantity: 12,
          code: "E2E-LOT",
          made: vietnamDate(-30),
          expiry: vietnamDate(365),
        })),
      },
    });
    await use({ product, replacement, supplier, category });
  },
});

export { expect };
