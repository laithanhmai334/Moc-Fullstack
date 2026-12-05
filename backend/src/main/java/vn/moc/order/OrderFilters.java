package vn.moc.order;

import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import vn.moc.common.ApiException;

public record OrderFilters(
    @Positive Long orderId,
    @PositiveOrZero Long minTotal,
    @PositiveOrZero Long maxTotal,
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
    PriceSort sort,
    @PositiveOrZero Long beforeTotal) {

  public enum PriceSort { PRICE_ASC, PRICE_DESC }

  private static final ZoneId STORE_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

  void appendTo(StringBuilder query, List<Object> args) {
    if (minTotal != null && maxTotal != null && minTotal > maxTotal) {
      throw ApiException.bad("Giá tối thiểu phải nhỏ hơn hoặc bằng giá tối đa");
    }
    if (from != null && to != null && from.isAfter(to)) {
      throw ApiException.bad("Ngày bắt đầu phải trước hoặc bằng ngày kết thúc");
    }
    add(query, args, " AND o.id=?", orderId);
    add(query, args, " AND o.total>=?", minTotal);
    add(query, args, " AND o.total<=?", maxTotal);
    if (from != null) add(query, args, " AND o.created_at>=?", from.atStartOfDay(STORE_ZONE).toOffsetDateTime());
    if (to != null) add(query, args, " AND o.created_at<?", to.plusDays(1).atStartOfDay(STORE_ZONE).toOffsetDateTime());
  }

  void appendPage(StringBuilder query, List<Object> args, Long before, int limit) {
    if (sort == null) {
      add(query, args, " AND o.id<?", before);
      query.append(" ORDER BY o.id DESC LIMIT ?");
    } else {
      boolean ascending = sort == PriceSort.PRICE_ASC;
      if (before != null) {
        if (beforeTotal == null) throw ApiException.bad("Thiếu tổng tiền để phân trang theo giá");
        query.append(ascending ? " AND (o.total,o.id)>(?,?)" : " AND (o.total,o.id)<(?,?)");
        args.add(beforeTotal);
        args.add(before);
      }
      query.append(ascending ? " ORDER BY o.total ASC, o.id ASC LIMIT ?" : " ORDER BY o.total DESC, o.id DESC LIMIT ?");
    }
    args.add(limit);
  }

  private static void add(StringBuilder query, List<Object> args, String condition, Object value) {
    if (value != null) {
      query.append(condition);
      args.add(value);
    }
  }
}
