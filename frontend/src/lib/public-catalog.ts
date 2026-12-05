import type { Advertisement, CatalogCard, CatalogOption, Product, ProductPage } from "@/types";

export type Category = { id: number; name: string };

async function catalogGet<T>(path: string, revalidate?: number): Promise<T | null> {
  const origin = process.env.API_INTERNAL_URL || "http://localhost:8080";
  const response = await fetch(`${origin}/api${path}`, {
    ...(revalidate ? { next: { revalidate } } : { cache: "no-store" }),
    signal: AbortSignal.timeout(4000),
  });
  if (response.status === 404 || response.status === 204) return null;
  if (!response.ok) throw new Error(`Catalog returned ${response.status}`);
  return response.json() as Promise<T>;
}

export const getCategories = () => catalogGet<Category[]>("/categories");
export const getSkinTypes = () => catalogGet<CatalogOption[]>("/skin-types");
export const getProducts = (params: URLSearchParams) => {
  const query = new URLSearchParams(params);
  query.set("cards", "true");
  return catalogGet<ProductPage<CatalogCard>>(`/products?${query}`);
};
export const getProduct = (id: string) => catalogGet<Product>(`/products/${id}`);
export const getAdvertisement = () => catalogGet<Advertisement>("/advertisements/current");
