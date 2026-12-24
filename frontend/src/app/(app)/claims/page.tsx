"use client";

import { Search } from "lucide-react";
import Link from "next/link";
import { useEffect, useState } from "react";
import { Badge, Empty, ErrorBanner, Loading, PageHeader, StatStrip } from "@/components/ui";
import { api, ApiError } from "@/lib/api";
import { formatRupees } from "@/lib/format";
import { claimBadge, claimStatusLabel, dateIST, money, payerShort } from "@/lib/money";
import { useSession } from "@/lib/session";
import type { ClaimBoard, ClaimStatus, PayerType } from "@/lib/types";

const statusFilters: [string, string][] = [
  ["OPEN", "Open claims"], ["WITH_PAYER", "With the payer"], ["DRAFT", "Draft"], ["PREAUTH_SUBMITTED", "Pre-auth submitted"],
  ["PREAUTH_APPROVED", "Pre-auth approved"], ["CLAIM_SUBMITTED", "Claim submitted"], ["APPROVED", "Approved, not paid"],
  ["PAID", "Paid"], ["CLOSED", "Paid or rejected"], ["", "All claims"],
];
const payerFilters: (PayerType | "")[] = ["", "PMJAY", "MJPJAY", "INSURANCE", "CORPORATE"];

export default function ClaimsBoardPage() {
  const me = useSession();
  const [payer, setPayer] = useState<PayerType | "">("");
  const [status, setStatus] = useState("OPEN");
  const [q, setQ] = useState("");
  const [board, setBoard] = useState<ClaimBoard | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    const params = new URLSearchParams();
    if (payer) params.set("payer", payer);
    if (status) params.set("status", status);
    if (q.trim()) params.set("q", q.trim());
    const t = setTimeout(() => {
      api<ClaimBoard>(`/claims?${params}`).then((b) => { setBoard(b); setError(null); })
        .catch((err) => setError(err instanceof ApiError ? err.message : "Could not load the claims"));
    }, q ? 250 : 0);
    return () => clearTimeout(t);
  }, [payer, status, q]);

  const t = board?.totals;
  return (
    <div>
      <PageHeader title="Claims & schemes"
                  subtitle="PM-JAY, MJPJAY, insurance and corporate claims for inpatients. Ageing counts days since the papers went to the payer."
                  actions={me.role === "ADMIN" ? <Link href="/settings/packages" className="btn-secondary">Package list</Link> : undefined} />
      <ErrorBanner message={error} />
      {t && (
        <StatStrip items={[
          { label: "Pending with payer", value: formatRupees(t.pendingAmount), hint: `${t.pendingCount} claim${t.pendingCount === 1 ? "" : "s"} · pre-auth or claim sent` },
          { label: "Approved, awaiting payment", value: formatRupees(t.approvedAmount), hint: `${t.approvedCount} claim${t.approvedCount === 1 ? "" : "s"}` },
          { label: "Received from payers", value: formatRupees(t.paidAmount), hint: `${t.paidCount} claim${t.paidCount === 1 ? "" : "s"} paid` },
          { label: "Older than 30 days", value: String(t.over30), hint: t.over30 > 0 ? <span className="text-red-700">Follow up with the payer</span> : `${t.draft} draft${t.draft === 1 ? "" : "s"} still to send` },
        ]} />
      )}

      <div className="my-5 flex flex-wrap items-center gap-3">
        <div className="flex flex-wrap gap-1.5" role="group" aria-label="Payer">
          {payerFilters.map((p) => (
            <button key={p || "all"} type="button" onClick={() => setPayer(p)} aria-pressed={payer === p}
                    className={`rounded-full border px-3 py-1 text-sm ${payer === p ? "border-ink bg-ink text-white" : "border-rule bg-white hover:border-ink-300"}`}>
              {p ? payerShort[p] : "All payers"}
            </button>
          ))}
        </div>
        <select className="input w-52" value={status} onChange={(e) => setStatus(e.target.value)} aria-label="Status">
          {statusFilters.map(([v, l]) => <option key={v || "all"} value={v}>{l}</option>)}
        </select>
        <label className="relative min-w-56 flex-1">
          <Search className="pointer-events-none absolute left-3 top-2.5 h-4 w-4 text-slate-400" aria-hidden />
          <input className="input pl-9" placeholder="Patient, UHID, claim or card number" value={q} onChange={(e) => setQ(e.target.value)} />
        </label>
      </div>

      <div className="card overflow-x-auto p-0">
        {!board ? <Loading /> : board.claims.length === 0 ? <Empty>No claims match these filters.</Empty> : (
          <table className="w-full text-left text-sm">
            <thead className="register-head">
              <tr>
                <th className="px-4">Claim</th>
                <th className="px-4">Patient</th>
                <th className="px-4">Payer</th>
                <th className="px-4">Status</th>
                <th className="px-4 text-right">Claimed</th>
                <th className="px-4 text-right">Expected / approved</th>
                <th className="px-4 text-right">Paid</th>
                <th className="px-4">Sent on</th>
                <th className="px-4 text-right">Days</th>
                <th className="px-4 text-right">Papers</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-rule">
              {board.claims.map((c) => (
                <tr key={c.id}>
                  <td className="whitespace-nowrap px-4 py-2.5"><Link href={`/claims/${c.id}`} className="font-medium text-brand-600 hover:underline">{c.claimNumber}</Link>
                    {c.packages && <p className="text-xs text-slate-500">{c.packages}</p>}</td>
                  <td className="px-4 py-2.5"><span className="whitespace-nowrap">{c.patientName}</span><p className="whitespace-nowrap text-xs text-slate-500">{c.uhid} · {c.admissionStatus === "ADMITTED" ? "in the ward" : `went home ${dateIST(c.dischargedAt)}`}</p></td>
                  <td className="px-4 py-2.5">{payerShort[c.payerType]}{c.payerName && <p className="max-w-48 truncate text-xs text-slate-500">{c.payerName}</p>}</td>
                  <td className="whitespace-nowrap px-4 py-2.5"><Badge value={claimBadge[c.status as ClaimStatus]} label={claimStatusLabel[c.status]} /></td>
                  <td className="px-4 py-2.5 text-right tabular-nums">{money(c.claimedAmount)}</td>
                  <td className="px-4 py-2.5 text-right tabular-nums">{c.status === "REJECTED" || c.status === "PREAUTH_REJECTED" ? "—" : money(c.approvedAmount ?? c.expectedAmount)}</td>
                  <td className="px-4 py-2.5 text-right tabular-nums">{money(c.paidAmount)}</td>
                  <td className="whitespace-nowrap px-4 py-2.5 text-slate-600">{dateIST(c.submittedAt)}</td>
                  <td className={`px-4 py-2.5 text-right tabular-nums ${c.ageDays !== null && c.ageDays > 30 ? "font-semibold text-red-700" : ""}`}>{c.ageDays ?? "—"}</td>
                  <td className={`px-4 py-2.5 text-right tabular-nums ${c.documentsReceived < c.documentsTotal ? "text-marigold-700" : "text-slate-500"}`}>{c.documentsReceived}/{c.documentsTotal}</td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
      </div>
    </div>
  );
}
