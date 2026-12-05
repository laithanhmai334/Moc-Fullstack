const displayDate = (date: string) => date.split("-").reverse().join("/");

export function ReplacementEta({ etaFrom, promisedDate, revisedEta }: {
  etaFrom?: string | null;
  promisedDate: string;
  revisedEta?: string | null;
}) {
  const original = (
    <>
      {etaFrom && etaFrom !== promisedDate && <><time dateTime={etaFrom}>{displayDate(etaFrom)}</time> – </>}
      <time dateTime={promisedDate}>{displayDate(promisedDate)}</time>
    </>
  );
  return (
    <>
      <p className="return-pickup-date">
        <span>{revisedEta ? "Ngày giao dự kiến mới" : "Ngày giao dự kiến"}</span>
        <strong>{revisedEta ? <time dateTime={revisedEta}>{displayDate(revisedEta)}</time> : original}</strong>
      </p>
      {revisedEta && <p>Ngày giao dự kiến ban đầu · {original}</p>}
    </>
  );
}
