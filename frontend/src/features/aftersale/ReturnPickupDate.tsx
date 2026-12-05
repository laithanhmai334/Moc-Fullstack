export function ReturnPickupDate({ date, customer = false }: { date?: string | null; customer?: boolean }) {
  return (
    <p className="return-pickup-date">
      {date && <span>{customer ? "Shipper sẽ đến lấy hàng từ ngày" : "Lấy hàng từ ngày"}</span>}
      <strong>{date ? <time dateTime={date}>{date.split("-").reverse().join("/")}</time> : "Chưa hẹn ngày"}</strong>
    </p>
  );
}
