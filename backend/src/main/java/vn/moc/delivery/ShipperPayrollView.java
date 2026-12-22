package vn.moc.delivery;

import java.time.OffsetDateTime;
import java.util.List;
import vn.moc.delivery.PayrollCalculation.*;

public record ShipperPayrollView(long shipperId, String shipperName, String month, long deliveryCount,
    long basePay, long perDeliveryPay, long totalPay, long revision, OffsetDateTime paidAt,
    long qualityBudget, long qualityBonus, long faultCount, int reductionPercent,
    String role, boolean inherited, Terms terms, Breakdown breakdown, String fingerprint,
    boolean hasProof, OffsetDateTime receivedAt, List<Discussion> discussions) {

  public record Discussion(String reason, String openedAt, String reply, String answeredAt, Long answeredBy) {}

  public boolean disputed() {
    return !discussions.isEmpty() && discussions.get(discussions.size() - 1).reply() == null;
  }
}
