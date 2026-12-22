import { money } from "@/lib/api";

export function CatalogPrice({ price, listPrice, discountPercent }: {
  price: number;
  listPrice?: number;
  discountPercent?: number;
}) {
  return (
    <>
      {money(price)}
      {listPrice !== undefined && listPrice > price && (
        <span className="catalog-list-price">
          <s aria-label={"Giá niêm yết " + money(listPrice)}>{money(listPrice)}</s>
          {discountPercent ? " −" + discountPercent + "%" : ""}
        </span>
      )}
    </>
  );
}
