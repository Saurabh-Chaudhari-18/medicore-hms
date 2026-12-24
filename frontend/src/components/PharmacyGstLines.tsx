import { formatDate, formatINR } from "@/lib/format";
import type { PharmacySale } from "@/lib/types";

/**
 * The lines of a pharmacy counter bill with HSN, GST rate, taxable value, CGST and SGST, and a summary by rate.
 * Medicines issued to an inpatient's bill show without tax lines: they are part of the treatment bill.
 */
export function PharmacyGstLines({ sale }: { sale: PharmacySale }) {
  const taxed = !sale.chargedToAdmission;
  const byRate = new Map<number, { taxable: number; cgst: number; sgst: number; total: number }>();
  if (taxed) {
    for (const l of sale.lines) {
      const rate = Number(l.gstRate ?? 0);
      const row = byRate.get(rate) ?? { taxable: 0, cgst: 0, sgst: 0, total: 0 };
      row.taxable += Number(l.taxableValue ?? l.amount);
      row.cgst += Number(l.cgst ?? 0);
      row.sgst += Number(l.sgst ?? 0);
      row.total += Number(l.amount);
      byRate.set(rate, row);
    }
  }
  const r2 = (n: number) => Math.round(n * 100) / 100;
  return (
    <>
      <table className="mb-4 w-full border-collapse text-left text-[13px]">
        <thead>
          <tr className="border-b border-slate-400">
            <th className="py-1">Medicine</th><th className="py-1">HSN</th><th className="py-1">Batch</th><th className="py-1">Expiry</th>
            <th className="py-1 text-right">Qty</th><th className="py-1 text-right">MRP</th>
            {taxed && <><th className="py-1 text-right">GST</th><th className="py-1 text-right">Taxable</th><th className="py-1 text-right">CGST</th><th className="py-1 text-right">SGST</th></>}
            <th className="py-1 text-right">Amount</th>
          </tr>
        </thead>
        <tbody>
          {sale.lines.map((l, i) => (
            <tr key={i} className="border-b border-slate-200">
              <td className="py-1">{l.medicineName}</td><td className="py-1">{l.hsnCode ?? "—"}</td><td className="py-1">{l.batchNumber}</td>
              <td className="py-1">{formatDate(l.expiryDate)}</td><td className="py-1 text-right">{l.quantity}</td>
              <td className="py-1 text-right">{formatINR(l.unitPrice)}</td>
              {taxed && <>
                <td className="py-1 text-right">{Number(l.gstRate ?? 0)}%</td><td className="py-1 text-right">{formatINR(l.taxableValue)}</td>
                <td className="py-1 text-right">{formatINR(l.cgst)}</td><td className="py-1 text-right">{formatINR(l.sgst)}</td>
              </>}
              <td className="py-1 text-right">{formatINR(l.amount)}</td>
            </tr>
          ))}
        </tbody>
        <tfoot>
          <tr className="font-semibold">
            <td colSpan={6} className="pt-2 text-right">Total</td>
            {taxed && <><td /><td className="pt-2 text-right">{formatINR(sale.taxableValue)}</td><td className="pt-2 text-right">{formatINR(sale.cgst)}</td><td className="pt-2 text-right">{formatINR(sale.sgst)}</td></>}
            <td className="pt-2 text-right">{formatINR(sale.total)}</td>
          </tr>
        </tfoot>
      </table>
      {taxed ? (
        <div className="mb-4 flex flex-wrap items-start justify-between gap-6">
          <p className="max-w-xs text-xs text-slate-600">Prices are MRP, inclusive of GST. The tax is worked back from the price: taxable value + CGST + SGST = amount.</p>
          <table className="w-80 border-collapse text-right text-[13px]">
            <thead><tr className="border-b border-slate-400"><th className="py-0.5 text-left">GST rate</th><th className="py-0.5">Taxable</th><th className="py-0.5">CGST</th><th className="py-0.5">SGST</th></tr></thead>
            <tbody>
              {[...byRate.entries()].sort((a, b) => a[0] - b[0]).map(([rate, v]) => (
                <tr key={rate} className="border-b border-slate-200">
                  <td className="py-0.5 text-left">{rate}% <span className="text-slate-500">({rate / 2}% + {rate / 2}%)</span></td>
                  <td className="py-0.5">{formatINR(r2(v.taxable))}</td><td className="py-0.5">{formatINR(r2(v.cgst))}</td><td className="py-0.5">{formatINR(r2(v.sgst))}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      ) : (
        <p className="mb-3 text-xs text-slate-600">Issued to the ward as part of the inpatient&apos;s treatment; billed on the inpatient bill without separate GST.</p>
      )}
    </>
  );
}
