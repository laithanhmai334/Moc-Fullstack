export function Bottle({
  type = "green",
  label = "SKINCARE",
}: {
  type?: string;
  label?: string;
}) {
  return (
    <div className={`bottle ${type}`} aria-hidden="true">
      <b>mộc</b>
      <small>
        {label}
        <br />
        SKIN & SOUL
        <br />
        ——
        <br />
        EVERY DAY
      </small>
    </div>
  );
}
