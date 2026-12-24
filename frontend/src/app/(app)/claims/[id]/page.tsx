"use client";

import { Check, Printer } from "lucide-react";
import Link from "next/link";
import { useParams } from "next/navigation";
import { FormEvent, useCallback, useEffect, useState } from "react";
import { Badge, Empty, ErrorBanner, Field, Loading, PageHeader, SuccessBanner } from "@/components/ui";
import { api, ApiError } from "@/lib/api";
import { formatDate, formatShortDateTime, todayIST } from "@/lib/format";
import { claimActionLabel, claimBadge, claimStatusLabel, isScheme, money } from "@/lib/money";
import type { ClaimAction, ClaimDetail, ClaimStatus, SchemePackage } from "@/lib/types";

const STAGES: { key: string; label: string; statuses: ClaimStatus[] }[] = [
  { key: "draft", label: "Draft", statuses: ["DRAFT"] },
  { key: "preauth", label: "Pre-authorisation", statuses: ["PREAUTH_SUBMITTED", "PREAUTH_APPROVED", "PREAUTH_REJECTED"] },
  { key: "claim", label: "Claim submitted", statuses: ["CLAIM_SUBMITTED"] },
  { key: "decision", label: "Approved", statuses: ["APPROVED", "REJECTED"] },
  { key: "paid", label: "Paid", statuses: ["PAID"] },
];

export default function ClaimDetailPage() {
  const { id } = useParams<{ id: string }>();
  const [c, setC] = useState<ClaimDetail | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  const load = useCallback(() => {
    api<ClaimDetail>(`/claims/${id}`).then(setC).catch((err) => setError(err instanceof ApiError ? err.message : "Could not load the claim"));
  }, [id]);
  useEffect(load, [load]);

  if (!c) return error ? <ErrorBanner message={error} /> : <Loading />;
  const r = c.claim;
  const stageIndex = STAGES.findIndex((s) => s.statuses.includes(r.status));
  const rejected = r.status === "REJECTED" || r.status === "PREAUTH_REJECTED";

  return (
    <div>
      <PageHeader
        title={`${r.claimNumber} · ${r.patientName}`}
        subtitle={<>{r.payerLabel}{c.payer.cardNumber ? ` · ${c.payer.cardNumber}` : ""}{r.payerName ? ` · ${r.payerName}` : ""} · <Link href={`/ipd/${r.admissionId}`} className="text-brand-600 hover:underline">{r.admissionNumber}</Link></>}
        actions={<>
          <Badge value={claimBadge[r.status]} label={claimStatusLabel[r.status]} />
          <Link href={`/print/ipd-bill/${r.admissionId}`} className="btn-secondary"><Printer className="h-4 w-4" aria-hidden />Print bill</Link>
        </>}
      />
      <SuccessBanner message={notice} />
      <ErrorBanner message={error} />

      <ol className="mb-6 grid overflow-hidden rounded-lg border border-rule bg-white sm:grid-cols-5" aria-label="Claim progress">
        {STAGES.map((s, i) => {
          const done = i < stageIndex || r.status === "PAID";
          const current = i === stageIndex;
          const bad = current && rejected;
          return (
            <li key={s.key} className={`flex items-center gap-2 px-4 py-3 text-sm ${i > 0 ? "border-t border-rule sm:border-l sm:border-t-0" : ""} ${current ? "bg-paper font-medium" : ""}`}>
              <span className={`flex h-6 w-6 shrink-0 items-center justify-center rounded-full text-xs ${bad ? "bg-red-100 text-red-700" : done ? "bg-emerald-100 text-emerald-800" : current ? "bg-brand-600 text-white" : "bg-slate-100 text-slate-500"}`}>
                {done && !current ? <Check className="h-3.5 w-3.5" aria-hidden /> : i + 1}
              </span>
              <span className={bad ? "text-red-700" : ""}>{bad ? claimStatusLabel[r.status] : current && s.key === "preauth" ? claimStatusLabel[r.status] : s.key === "decision" && r.status === "REJECTED" ? "Rejected" : s.label}</span>
            </li>
          );
        })}
      </ol>

      <div className="grid items-start gap-6 xl:grid-cols-[1fr_340px]">
        <div className="min-w-0 space-y-5">
          {c.actions.length > 0 && <NextStep c={c} onDone={(d, msg) => { setC(d); setNotice(msg); setError(null); }} />}
          {rejected && c.rejectionReason && (
            <div className="rounded-md border border-red-200 bg-red-50 px-4 py-3 text-sm text-red-800">
              <span className="font-semibold">Reason given by the payer:</span> {c.rejectionReason}
              {r.status === "REJECTED" && <p className="mt-1 text-red-700">The patient&apos;s bill now shows the whole amount as the patient&apos;s share. Change the payer on the admission or collect from the patient.</p>}
            </div>
          )}
          <Packages c={c} onSaved={(d) => { setC(d); setNotice("Claim updated."); }} onError={setError} />
          <Amounts c={c} />
        </div>

        <aside className="space-y-5">
          <Documents c={c} onSaved={setC} onError={setError} />
          <section className="card p-0">
            <h3 className="border-b border-rule px-5 py-3 font-semibold">Timeline</h3>
            <ol className="space-y-0 px-5 py-3">
              {c.events.map((e) => (
                <li key={e.id} className="relative border-l border-rule pb-4 pl-4 last:pb-0">
                  <span className="absolute -left-[5px] top-1.5 h-2.5 w-2.5 rounded-full bg-brand-600" aria-hidden />
                  <p className="text-sm font-medium">{claimStatusLabel[e.toStatus]}{e.amount !== null && <span className="font-normal"> · {money(e.amount)}</span>}</p>
                  <p className="text-xs text-slate-500">{formatShortDateTime(e.at)} · {e.byName ?? "—"}</p>
                  {e.note && <p className="mt-0.5 text-sm text-slate-700">{e.note}</p>}
                </li>
              ))}
            </ol>
          </section>
          <section className="card space-y-2 text-sm">
            <h3 className="font-semibold">Stay</h3>
            <p><span className="text-slate-500">Patient:</span> {r.patientName} ({r.uhid})</p>
            <p><span className="text-slate-500">Doctor:</span> {c.doctorName}</p>
            {c.diagnosis && <p><span className="text-slate-500">Diagnosis:</span> {c.diagnosis}</p>}
            <p><span className="text-slate-500">Admitted:</span> {formatShortDateTime(r.admittedAt)}{r.dischargedAt ? ` · discharged ${formatShortDateTime(r.dischargedAt)}` : " · still in the ward"}</p>
            {c.payer.contactName && <p><span className="text-slate-500">Claim contact:</span> {c.payer.contactName}{c.payer.contactPhone ? `, ${c.payer.contactPhone}` : ""}</p>}
            {c.payer.notes && <p className="text-slate-600">{c.payer.notes}</p>}
          </section>
        </aside>
      </div>
    </div>
  );
}

// ---------------------------------------------------------------- the next step

function NextStep({ c, onDone }: { c: ClaimDetail; onDone: (d: ClaimDetail, msg: string) => void }) {
  const [action, setAction] = useState<ClaimAction>(c.actions[0]);
  const defaultAmount = (a: ClaimAction) => {
    switch (a) {
      case "SUBMIT_PREAUTH": return c.claim.claimedAmount > 0 ? String(c.claim.claimedAmount) : c.packageTotal > 0 ? String(c.packageTotal) : "";
      case "APPROVE_PREAUTH": return String(c.claim.claimedAmount);
      case "SUBMIT_CLAIM": return String(isScheme(c.claim.payerType) && c.packageTotal > 0 ? c.packageTotal : Math.min(c.billTotal, c.claim.claimedAmount > 0 ? Math.max(c.claim.claimedAmount, c.claim.preauthAmount ?? 0) : c.billTotal));
      case "APPROVE_CLAIM": return String(c.claim.claimedAmount);
      case "RECORD_PAYMENT": return String(c.claim.approvedAmount ?? "");
      default: return "";
    }
  };
  const [amount, setAmount] = useState(defaultAmount(c.actions[0]));
  const [reference, setReference] = useState("");
  const [date, setDate] = useState(todayIST());
  const [note, setNote] = useState("");
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  function choose(a: ClaimAction) {
    setAction(a);
    setAmount(defaultAmount(a));
    setReference("");
    setNote("");
    setError(null);
  }

  const needsAmount = ["SUBMIT_PREAUTH", "APPROVE_PREAUTH", "SUBMIT_CLAIM", "APPROVE_CLAIM", "RECORD_PAYMENT"].includes(action);
  const needsReason = ["REJECT_PREAUTH", "REJECT_CLAIM", "RESUBMIT_PREAUTH"].includes(action);
  const deduction = action === "APPROVE_CLAIM" ? c.claim.claimedAmount - Number(amount || 0) : 0;
  const short = action === "RECORD_PAYMENT" ? (c.claim.approvedAmount ?? 0) - Number(amount || 0) : 0;

  async function submit(e: FormEvent) {
    e.preventDefault();
    setBusy(true);
    setError(null);
    try {
      const d = await api<ClaimDetail>(`/claims/${c.claim.id}/actions`, {
        method: "POST",
        body: JSON.stringify({ action, amount: needsAmount && amount ? Number(amount) : null, reference: reference || null,
          date: action === "RECORD_PAYMENT" ? date : null, note: note || null }),
      });
      onDone(d, `${claimStatusLabel[d.claim.status]}. Saved on the timeline.`);
    } catch (err) {
      setError(err instanceof ApiError ? (Object.values(err.fields ?? {})[0] ?? err.message) : "Could not save this step");
    }
    setBusy(false);
  }

  const amountLabel: Partial<Record<ClaimAction, string>> = {
    SUBMIT_PREAUTH: "Amount asked for (₹)", APPROVE_PREAUTH: "Amount pre-authorised (₹)", SUBMIT_CLAIM: "Final amount claimed (₹)",
    APPROVE_CLAIM: "Amount approved (₹)", RECORD_PAYMENT: "Amount received in the bank (₹)",
  };
  const referenceLabel: Partial<Record<ClaimAction, string>> = {
    SUBMIT_PREAUTH: "Request number on the portal", APPROVE_PREAUTH: "Pre-authorisation number", RECORD_PAYMENT: "UTR or cheque number",
  };

  return (
    <form onSubmit={submit} className="card space-y-4 border-brand-100">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h3 className="font-semibold">Next step</h3>
        <div className="flex flex-wrap gap-1.5" role="radiogroup" aria-label="Step">
          {c.actions.map((a) => (
            <button key={a} type="button" role="radio" aria-checked={action === a} onClick={() => choose(a)}
                    className={`rounded-full border px-3 py-1 text-sm ${action === a ? "border-brand-600 bg-brand-600 text-white" : "border-rule bg-white hover:border-brand-500"}`}>
              {(() => { const t = claimActionLabel[a].replace(/^Record /, ""); return t.charAt(0).toUpperCase() + t.slice(1); })()}
            </button>
          ))}
        </div>
      </div>
      <ErrorBanner message={error} />
      <div className="grid gap-4 sm:grid-cols-3">
        {needsAmount && (
          <Field label={amountLabel[action] ?? "Amount (₹)"}
                 hint={action === "APPROVE_CLAIM" && deduction > 0 ? `Deduction ${money(deduction)}` : action === "RECORD_PAYMENT" && short > 0 ? `${money(short)} less than approved` : action === "SUBMIT_CLAIM" ? `Bill ${money(c.billTotal)}${c.packageTotal > 0 ? `, package ${money(c.packageTotal)}` : ""}` : undefined}>
            <input className="input" required inputMode="decimal" value={amount} onChange={(e) => setAmount(e.target.value.replace(/[^\d.]/g, ""))} />
          </Field>
        )}
        {referenceLabel[action] && (
          <Field label={referenceLabel[action]!}>
            <input className="input" required={action === "RECORD_PAYMENT"} maxLength={100} value={reference} onChange={(e) => setReference(e.target.value)} />
          </Field>
        )}
        {action === "RECORD_PAYMENT" && (
          <Field label="Date in the bank"><input type="date" className="input" required max={todayIST()} value={date} onChange={(e) => setDate(e.target.value)} /></Field>
        )}
        <Field label={needsReason ? (action === "RESUBMIT_PREAUTH" ? "What was added or corrected" : "Reason given by the payer")
                       : action === "APPROVE_CLAIM" ? "Reason for the deduction" : action === "RECORD_PAYMENT" ? "Note (why less, e.g. TDS)" : "Note"}
               className={needsAmount && !referenceLabel[action] ? "sm:col-span-2" : "sm:col-span-3"}>
          <input className="input" required={needsReason || (action === "APPROVE_CLAIM" && deduction > 0) || (action === "RECORD_PAYMENT" && short > 0)}
                 maxLength={500} value={note} onChange={(e) => setNote(e.target.value)} />
        </Field>
      </div>
      {action === "SUBMIT_CLAIM" && c.documents.some((d) => !d.received) && (
        <p className="text-sm text-marigold-700">Tick every document in the checklist first. The claim needs the discharge summary and final bill.</p>
      )}
      {action === "RECORD_PAYMENT" && <p className="text-xs text-slate-500">This records the money on the admission&apos;s bill as received from the payer by bank, with its own receipt number.</p>}
      <button className="btn-primary" disabled={busy}>{busy ? "Saving…" : claimActionLabel[action]}</button>
    </form>
  );
}

// ---------------------------------------------------------------- packages and the amount claimed

function Packages({ c, onSaved, onError }: { c: ClaimDetail; onSaved: (d: ClaimDetail) => void; onError: (m: string) => void }) {
  const [list, setList] = useState<SchemePackage[]>([]);
  const [picked, setPicked] = useState<string[]>(c.packages.map((p) => p.packageId).filter(Boolean) as string[]);
  const [claimed, setClaimed] = useState(String(c.claim.claimedAmount || ""));
  const [preauthRef, setPreauthRef] = useState(c.preauthReference ?? "");
  const [adding, setAdding] = useState("");
  const editable = c.packagesEditable;

  useEffect(() => {
    if (editable) api<SchemePackage[]>(`/claims/packages?scheme=${c.claim.payerType}`).then(setList).catch(() => undefined);
  }, [editable, c.claim.payerType]);
  useEffect(() => {
    setPicked(c.packages.map((p) => p.packageId).filter(Boolean) as string[]);
    setClaimed(String(c.claim.claimedAmount || ""));
    setPreauthRef(c.preauthReference ?? "");
  }, [c]);

  async function save(body: object) {
    try {
      onSaved(await api<ClaimDetail>(`/claims/${c.claim.id}`, { method: "PUT", body: JSON.stringify(body) }));
    } catch (err) {
      onError(err instanceof ApiError ? (Object.values(err.fields ?? {})[0] ?? err.message) : "Could not save");
    }
  }

  const shown = editable ? picked.map((pid) => list.find((p) => p.id === pid)).filter(Boolean) as SchemePackage[] : [];
  return (
    <section className="card space-y-4">
      <div className="flex items-baseline justify-between">
        <h3 className="font-semibold">Packages and amount</h3>
        <p className="text-sm text-slate-500">Bill so far {money(c.billTotal)}</p>
      </div>
      {c.packages.length === 0 && !editable ? <p className="text-sm text-slate-500">No package on this claim.</p> : (
        <ul className="divide-y divide-rule rounded-md border border-rule text-sm">
          {(editable ? shown.map((p) => ({ id: p.id, code: p.code, name: p.name, amount: p.amount, sample: p.sample })) : c.packages.map((p) => ({ ...p, sample: false }))).map((p) => (
            <li key={p.id} className="flex items-center gap-3 px-3 py-2">
              <span className="w-20 font-medium">{p.code}</span>
              <span className="flex-1">{p.name}{p.sample && <span className="ml-2 text-xs text-marigold-700">sample rate</span>}</span>
              <span className="tabular-nums">{money(p.amount)}</span>
              {editable && <button type="button" className="text-sm text-red-700 hover:underline" onClick={() => setPicked(picked.filter((x) => x !== p.id))}>Remove</button>}
            </li>
          ))}
          {editable && shown.length === 0 && <li className="px-3 py-2 text-slate-500">No package chosen yet.</li>}
        </ul>
      )}
      {editable && (
        <div className="flex flex-wrap items-end gap-3">
          <Field label="Add a package" className="min-w-72 flex-1">
            <select className="input" value={adding} onChange={(e) => setAdding(e.target.value)}>
              <option value="">Choose…</option>
              {list.filter((p) => !picked.includes(p.id)).map((p) => (
                <option key={p.id} value={p.id}>{p.code} · {p.name} · ₹{Number(p.amount).toLocaleString("en-IN")}{p.sample ? " (sample)" : ""}</option>
              ))}
            </select>
          </Field>
          <button type="button" className="btn-secondary" disabled={!adding} onClick={() => { setPicked([...picked, adding]); setAdding(""); }}>Add</button>
          <button type="button" className="btn-primary" onClick={() => save({ packageIds: picked })}>Save packages</button>
        </div>
      )}
      {c.amountEditable && (
        <div className="flex flex-wrap items-end gap-3 border-t border-rule pt-4">
          <Field label="Amount to claim (₹)" hint={isScheme(c.claim.payerType) ? "A scheme pays the package rate" : "Estimate until the final bill"} className="w-48">
            <input className="input" inputMode="decimal" value={claimed} onChange={(e) => setClaimed(e.target.value.replace(/[^\d.]/g, ""))} />
          </Field>
          <Field label="Pre-authorisation number" className="min-w-48 flex-1">
            <input className="input" maxLength={60} value={preauthRef} onChange={(e) => setPreauthRef(e.target.value)} />
          </Field>
          <button type="button" className="btn-secondary" onClick={() => save({ claimedAmount: claimed ? Number(claimed) : null, preauthReference: preauthRef })}>Save amount</button>
        </div>
      )}
    </section>
  );
}

function Amounts({ c }: { c: ClaimDetail }) {
  const r = c.claim;
  const rows: [string, string, string?][] = [
    ["Claimed", money(r.claimedAmount)],
    ["Pre-authorised", money(r.preauthAmount), c.preauthReference ? `No. ${c.preauthReference}` : undefined],
    ["Approved", money(r.approvedAmount), c.deductionAmount && Number(c.deductionAmount) > 0 ? `Deduction ${money(c.deductionAmount)}: ${c.deductionReason ?? ""}` : undefined],
    ["Paid", money(r.paidAmount), r.paidAmount ? `${formatDate(c.paidOn)} · UTR ${c.paymentReference ?? "—"} · receipt ${c.paymentReceipt ?? "—"}` : undefined],
  ];
  const s = c.share;
  return (
    <section className="card p-0">
      <h3 className="border-b border-rule px-5 py-3 font-semibold">Money</h3>
      <dl className="divide-y divide-rule text-sm">
        {rows.map(([k, v, hint]) => (
          <div key={k} className="flex flex-wrap items-baseline gap-x-4 px-5 py-2.5">
            <dt className="w-32 text-slate-500">{k}</dt>
            <dd className="w-32 text-right font-medium tabular-nums">{v}</dd>
            {hint && <dd className="flex-1 text-slate-600">{hint}</dd>}
          </div>
        ))}
      </dl>
      {s ? (
        <div className="grid border-t border-rule text-sm sm:grid-cols-3">
          <Fig label="Bill total" value={money(c.billTotal)} />
          <Fig label="Patient's share" value={money(s.patientShare)} hint={isScheme(s.payerType) ? "cashless" : undefined} />
          <Fig label={Number(s.notRecoverable) > 0 ? "Above the package" : "Still due from payer"}
               value={money(Number(s.notRecoverable) > 0 ? s.notRecoverable : s.payerBalance)}
               hint={Number(s.notRecoverable) > 0 ? "borne by the hospital" : undefined} />
        </div>
      ) : <Empty>This claim no longer counts on the bill.</Empty>}
    </section>
  );
}

function Fig({ label, value, hint }: { label: string; value: string; hint?: string }) {
  return (
    <div className="border-rule px-5 py-3 [&:not(:first-child)]:border-t sm:[&:not(:first-child)]:border-l sm:[&:not(:first-child)]:border-t-0">
      <p className="text-[13px] text-slate-500">{label}</p>
      <p className="font-condensed text-2xl font-semibold">{value}</p>
      {hint && <p className="text-xs text-slate-500">{hint}</p>}
    </div>
  );
}

// ---------------------------------------------------------------- documents

function Documents({ c, onSaved, onError }: { c: ClaimDetail; onSaved: (d: ClaimDetail) => void; onError: (m: string) => void }) {
  const closed = c.claim.status === "PAID" || c.claim.status === "REJECTED";
  async function toggle(key: string, received: boolean) {
    try {
      onSaved(await api<ClaimDetail>(`/claims/${c.claim.id}/documents/${key}`, { method: "PUT", body: JSON.stringify({ received }) }));
    } catch (err) {
      onError(err instanceof ApiError ? err.message : "Could not save");
    }
  }
  const done = c.documents.filter((d) => d.received).length;
  return (
    <section className="card p-0">
      <h3 className="flex items-baseline justify-between border-b border-rule px-5 py-3 font-semibold">
        Documents <span className="text-sm font-normal text-slate-500">{done} of {c.documents.length}</span>
      </h3>
      <ul className="divide-y divide-rule">
        {c.documents.map((d) => (
          <li key={d.key}>
            <label className={`flex items-start gap-3 px-5 py-2.5 text-sm ${closed ? "" : "cursor-pointer hover:bg-paper"}`}>
              <input type="checkbox" className="mt-0.5 h-4 w-4" checked={d.received} disabled={closed} onChange={(e) => toggle(d.key, e.target.checked)} />
              <span>
                {d.label}
                {d.received && d.updatedByName && <span className="block text-xs text-slate-500">{d.updatedByName}, {formatShortDateTime(d.updatedAt)}</span>}
              </span>
            </label>
          </li>
        ))}
      </ul>
    </section>
  );
}
