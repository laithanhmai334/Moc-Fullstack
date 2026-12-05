package vn.moc.order;
import java.time.OffsetDateTime;
public record PaymentView(String method, String status, String bankName,
    String accountNumber, String accountName, String transferContent,
    OffsetDateTime reportedAt, OffsetDateTime paidAt, String transactionRef) {}
