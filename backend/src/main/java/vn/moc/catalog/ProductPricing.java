package vn.moc.catalog;

public final class ProductPricing {
  private ProductPricing() {}

  public static long defaultCost(long listPrice) {
    return listPrice * 70 / 100;
  }
}
