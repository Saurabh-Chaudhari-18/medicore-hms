import Link from "next/link";
import { Badge } from "@/components/ui";
import { formatINR } from "@/lib/format";
import { claimBadge, claimStatusLabel, isScheme } from "@/lib/money";
import type { IpdBill, PayerShare } from "@/lib/types";

const basisLabel: Record<PayerShare["basis"], string> = {
  NONE: "no claim yet",
  ESTIMATE: "estimate, as claimed",
  PREAUTH: "as pre-authorised",
  APPROVED: "approved",
  PAID: "approved and paid",
};

/** On the inpatient bill: what the scheme or insurer covers and what the patient pays. Nothing for self pay. */
export function PayerBillSplit({ bill, linkClaim = true }: { bill: IpdBill; linkClaim?: boolean }) {
  const p = bill.payer;
  if (!p || p.payerType === "SELF") return null;
  const scheme = isScheme(p.payerType);
  const cells: { label: string; value: string; hint?: string; tone?: string }[] = [
    { label: `${p.payerLabel} covers`, value: formatINR(p.covered), hint: basisLabel[p.basis] },
    { label: "Patient pays", value: formatINR(p.patientShare), hint: scheme && p.claimId ? "cashless under the scheme" : "what the payer does not cover" },
  ];
  if (Number(p.notRecoverable) > 0) {
    cells.push({ label: "Above the package", value: formatINR(p.notRecoverable), hint: "not recoverable from the patient", tone: "text-marigold-700" });
  }
  cells.push({
    label: "Received from payer", value: formatINR(p.payerPaid),
    hint: Number(p.payerBalance) > 0 ? `${formatINR(p.payerBalance)} still to come` : Number(p.shortPaid) > 0 ? `${formatINR(p.shortPaid)} short of approval` : undefined,
  });
  return (
    <div className="rounded-lg border border-brand-100 bg-brand-50/50">
      <div className="flex flex-wrap items-center gap-2 border-b border-brand-100 px-5 py-2.5 text-sm">
        <span className="font-medium">{p.payerLabel}</span>
        {p.payerName && <span className="text-slate-500">· {p.payerName}</span>}
        {p.claimNumber && (
          <span className="ml-auto flex items-center gap-2">
            {linkClaim && p.claimId ? <Link href={`/claims/${p.claimId}`} className="text-brand-600 hover:underline">{p.claimNumber}</Link> : p.claimNumber}
            {p.claimStatus && <Badge value={claimBadge[p.claimStatus]} label={claimStatusLabel[p.claimStatus]} />}
          </span>
        )}
      </div>
      <div className={`grid sm:grid-cols-2 ${cells.length === 4 ? "lg:grid-cols-4" : "lg:grid-cols-3"}`}>
        {cells.map((c, i) => (
          <div key={c.label} className={`px-5 py-3 ${i > 0 ? "border-t border-brand-100 sm:border-t-0 sm:border-l" : ""}`}>
            <p className="text-[13px] text-slate-500">{c.label}</p>
            <p className={`mt-0.5 font-condensed text-2xl font-semibold leading-none ${c.tone ?? ""}`}>{c.value}</p>
            {c.hint && <p className="mt-1 text-xs text-slate-500">{c.hint}</p>}
          </div>
        ))}
      </div>
      {!p.claimId && (
        <p className="border-t border-brand-100 px-5 py-2 text-xs text-slate-500">
          No live claim: the patient pays the whole bill until a claim is opened again.
        </p>
      )}
    </div>
  );
}

/** The same split as lines under the totals of the printed bill. */
export function PayerBillPrintLines({ bill }: { bill: IpdBill }) {
  const p = bill.payer;
  if (!p || p.payerType === "SELF") return null;
  return (
    <>
      <p className="flex justify-between"><span>Covered by {p.payerLabel}{p.payerName ? ` (${p.payerName})` : ""}{p.amountFinal ? "" : ", expected"}</span><span className="whitespace-nowrap pl-3">− {formatINR(p.covered)}</span></p>
      {Number(p.notRecoverable) > 0 && <p className="flex justify-between text-slate-600"><span>Above the package, borne by the hospital</span><span className="whitespace-nowrap pl-3">− {formatINR(p.notRecoverable)}</span></p>}
      <p className="flex justify-between border-t border-slate-300 pt-1 font-semibold"><span>Patient&apos;s share</span><span>{formatINR(p.patientShare)}</span></p>
    </>
  );
}
