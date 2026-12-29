"use client";

import { PackagePlus, Plus, Search, Trash2 } from "lucide-react";
import { FormEvent, Fragment, useCallback, useEffect, useMemo, useState } from "react";
import { Empty, ErrorBanner, Field, Loading, PageHeader, StatStrip, SuccessBanner } from "@/components/ui";
import { api } from "@/lib/api";
import { formatDate, formatINR, formatShortDateTime, todayIST } from "@/lib/format";
import { useSession } from "@/lib/session";
import { errorText, issueKindLabel, newKey, storeCategoryLabel, storeMoveLabel } from "@/lib/stores";
import type {
  StoreAdmission, StoreAlerts, StoreBatch, StoreCategory, StoreIssue, StoreIssueKind, StoreItem, StoreLedger, StoreLocation,
  StoreSurgery, StoreWard,
} from "@/lib/types";

type Tab = "stock" | "issue" | "issues" | "receive" | "ledger" | "items";

/** A place as one string for the pickers: "MAIN", "OT" or "WARD:<id>". */
type Place = string;
const placeOf = (location: StoreLocation, wardId: string | null): Place => (location === "WARD" ? `WARD:${wardId}` : location);
const splitPlace = (p: Place): { from: StoreLocation; fromWardId: string | null } =>
  p.startsWith("WARD:") ? { from: "WARD", fromWardId: p.slice(5) } : { from: p as StoreLocation, fromWardId: null };

export default function StorePage() {
  const me = useSession();
  const storeStaff = me.role === "PHARMACIST" || me.role === "ADMIN";
  const [tab, setTab] = useState<Tab>("stock");
  const [items, setItems] = useState<StoreItem[] | null>(null);
  const [alerts, setAlerts] = useState<StoreAlerts | null>(null);
  const [wards, setWards] = useState<StoreWard[]>([]);
  const [ledgerItem, setLedgerItem] = useState<string>("");

  const load = useCallback(() => {
    api<StoreItem[]>(`/store/items${storeStaff ? "?all=true" : ""}`).then(setItems).catch(() => setItems([]));
    api<StoreAlerts>("/store/alerts").then(setAlerts).catch(() => undefined);
  }, [storeStaff]);
  useEffect(() => { load(); api<StoreWard[]>("/store/wards").then(setWards).catch(() => undefined); }, [load]);

  const tabs: [Tab, string][] = [["stock", "Stock"], ["issue", "Issue items"], ["issues", "Issues and returns"],
    ...(storeStaff ? [["receive", "Receive stock"] as [Tab, string]] : []), ["ledger", "Item ledger"],
    ...(storeStaff ? [["items", "Item list"] as [Tab, string]] : [])];
  const openLedger = (id: string) => { setLedgerItem(id); setTab("ledger"); };

  return (
    <div>
      <PageHeader title="OT and ward store"
                  subtitle={storeStaff ? "Consumables kept apart from the pharmacy's medicines: the main store, the theatre store and each ward's cupboard. Earliest expiry goes out first."
                    : "Use what is in your ward's cupboard or the theatre store: issue it to a patient or a surgery, record ward use, or take back what was not used. The pharmacy fills the cupboards from the main store."} />
      <div className="mb-6">
        <StatStrip items={[
          { label: "Below reorder level", value: alerts ? alerts.lowStock : "…", hint: "Whole hospital, all places" },
          { label: "Out of stock", value: alerts ? alerts.outOfStock : "…" },
          { label: "Expiring within 60 days", value: alerts ? alerts.expiringSoon : "…", hint: "Batches to use first" },
          { label: "Expired, still on a shelf", value: alerts ? alerts.expired : "…", hint: "Take off the shelf; never issued" },
        ]} />
      </div>
      <div role="tablist" className="mb-4 flex flex-wrap gap-1 border-b border-rule">
        {tabs.map(([key, label]) => (
          <button key={key} role="tab" aria-selected={tab === key} onClick={() => setTab(key)}
                  className={`-mb-px border-b-2 px-4 py-2 text-sm ${tab === key ? "border-ink font-medium text-ink" : "border-transparent text-slate-500 hover:text-ink"}`}>{label}</button>
        ))}
      </div>
      {items === null ? <Loading /> : (
        <>
          {tab === "stock" && <StockTab items={items} wards={wards} alerts={alerts} onLedger={openLedger} />}
          {tab === "issue" && <IssueTab items={items} wards={wards} storeStaff={storeStaff} onDone={load} />}
          {tab === "issues" && <IssuesTab storeStaff={storeStaff} onChanged={load} />}
          {tab === "receive" && storeStaff && <ReceiveTab items={items} onDone={load} />}
          {tab === "ledger" && <LedgerTab items={items} wards={wards} itemId={ledgerItem} setItemId={setLedgerItem} />}
          {tab === "items" && storeStaff && <ItemsTab items={items} onSaved={load} />}
        </>
      )}
    </div>
  );
}

// ------------------------------------------------------------------ stock

/** "Main 253, theatre 28, 8 wards 225": the full list is in the row's batches. */
function whereSummary(i: StoreItem): string {
  const sum = (l: StoreLocation) => i.places.filter((p) => p.location === l && p.quantity > 0);
  const main = sum("MAIN").reduce((s, p) => s + p.quantity, 0);
  const ot = sum("OT").reduce((s, p) => s + p.quantity, 0);
  const wards = sum("WARD");
  const parts = [main ? `Main ${main}` : "", ot ? `theatre ${ot}` : "",
    wards.length === 1 ? `${wards[0].placeName} ${wards[0].quantity}` : wards.length ? `${wards.length} wards ${wards.reduce((s, p) => s + p.quantity, 0)}` : ""];
  return parts.filter(Boolean).join(", ") || "—";
}

function StockTab({ items, wards, alerts, onLedger }: { items: StoreItem[]; wards: StoreWard[]; alerts: StoreAlerts | null; onLedger: (id: string) => void }) {
  const [q, setQ] = useState("");
  const [place, setPlace] = useState<Place | "ALL">("ALL");
  const [open, setOpen] = useState<string | null>(null);
  const [batches, setBatches] = useState<StoreBatch[] | null>(null);
  useEffect(() => {
    setBatches(null);
    if (open) api<StoreBatch[]>(`/store/items/${open}/batches`).then(setBatches).catch(() => setBatches([]));
  }, [open]);
  const at = (i: StoreItem) => place === "ALL" ? i.onHand : i.places.filter((p) => placeOf(p.location, p.wardId) === place).reduce((s, p) => s + p.quantity, 0);
  const shown = items.filter((i) => i.active && i.name.toLowerCase().includes(q.trim().toLowerCase()) && (place === "ALL" || at(i) > 0));
  return (
    <div className="grid gap-6 2xl:grid-cols-[1fr_22rem]">
      <div className="space-y-4">
        <div className="flex flex-wrap items-center gap-3">
          <label className="relative min-w-60 flex-1">
            <Search className="pointer-events-none absolute left-3 top-2.5 h-4 w-4 text-slate-400" aria-hidden />
            <input className="input pl-9" placeholder="Find an item" value={q} onChange={(e) => setQ(e.target.value)} />
          </label>
          <select className="input w-60" aria-label="Place" value={place} onChange={(e) => setPlace(e.target.value)}>
            <option value="ALL">All places</option><option value="MAIN">Main store</option><option value="OT">Operation theatre store</option>
            {wards.map((w) => <option key={w.id} value={`WARD:${w.id}`}>{w.name}</option>)}
          </select>
        </div>
        <div className="card overflow-x-auto p-0">
          {shown.length === 0 ? <Empty>No item matches{place !== "ALL" ? " in this place" : ""}.</Empty> : (
            <table className="w-full text-left text-sm">
              <thead className="register-head"><tr><th className="px-4">Item</th><th className="px-4 text-right">{place === "ALL" ? "In hospital" : "Here"}</th>
                <th className="px-4">Status</th><th className="px-4">Where</th><th className="px-4">Nearest expiry</th><th className="px-4 text-right">To patient</th></tr></thead>
              <tbody className="divide-y divide-rule">
                {shown.map((i) => (
                  <Fragment key={i.id}>
                    <tr className="cursor-pointer" onClick={() => setOpen(open === i.id ? null : i.id)}>
                      <td className="px-4 py-2"><span className="font-medium">{i.name}</span><span className="block text-xs text-slate-500">{storeCategoryLabel[i.category]}, per {i.unit}</span></td>
                      <td className="px-4 py-2 text-right tabular-nums">{at(i).toLocaleString("en-IN")}</td>
                      <td className="px-4 py-2">
                        {i.out ? <span className="rounded bg-red-50 px-2 py-0.5 text-xs font-medium text-red-700">Out of stock</span>
                          : i.low ? <span className="rounded bg-marigold-50 px-2 py-0.5 text-xs font-medium text-marigold-700">Low · reorder at {i.reorderLevel}</span>
                          : <span className="text-xs text-slate-500">OK</span>}
                        {i.expiringSoon && <span className="ml-1 whitespace-nowrap rounded bg-marigold-50 px-2 py-0.5 text-xs text-marigold-700">Batch expiring</span>}
                      </td>
                      <td className="px-4 py-2 text-xs text-slate-600" title={i.places.filter((p) => p.quantity > 0).map((p) => `${p.placeName} ${p.quantity}`).join(", ")}>{whereSummary(i)}</td>
                      <td className="whitespace-nowrap px-4 py-2">{i.nearestExpiry ? formatDate(i.nearestExpiry) : "—"}</td>
                      <td className="px-4 py-2 text-right tabular-nums">{i.billable && i.patientPrice != null ? formatINR(i.patientPrice) : <span className="text-xs text-slate-500">Not billed</span>}</td>
                    </tr>
                    {open === i.id && (
                      <tr className="bg-paper/60"><td colSpan={6} className="px-4 py-2">
                        {batches === null ? <Loading /> : batches.length === 0 ? <p className="text-xs text-slate-500">No stock.</p> : (
                          <table className="w-full text-xs">
                            <tbody>{batches.map((b) => (
                              <tr key={b.batchId + b.placeName}>
                                <td className="py-1 pl-4">{b.placeName}</td><td className="py-1">Batch {b.batchNumber}</td>
                                <td className="py-1">{b.expiryDate ? `exp ${formatDate(b.expiryDate)}` : "no expiry"}{b.expired ? <span className="ml-1 text-red-700">expired</span> : b.expiringSoon ? <span className="ml-1 text-marigold-700">expiring soon</span> : ""}</td>
                                <td className="py-1 text-right tabular-nums">{b.quantity}</td><td className="py-1 pl-4 text-slate-500">{b.supplier}, invoice {b.invoiceNumber}</td>
                              </tr>))}</tbody>
                          </table>
                        )}
                        <button className="mt-1 text-xs text-brand-600 hover:underline" onClick={() => onLedger(i.id)}>Open the item ledger</button>
                      </td></tr>
                    )}
                  </Fragment>
                ))}
              </tbody>
            </table>
          )}
        </div>
      </div>
      <aside className="space-y-4">
        <section className="card p-0">
          <h2 className="border-b border-rule px-4 py-2.5 font-semibold">Running low</h2>
          {!alerts ? <Loading /> : alerts.lowItems.length === 0 ? <Empty>Nothing below its reorder level.</Empty> : (
            <ul className="divide-y divide-rule text-sm">{alerts.lowItems.map((a) => (
              <li key={a.itemId} className="flex justify-between gap-3 px-4 py-2"><span>{a.name}</span>
                <span className={`whitespace-nowrap tabular-nums ${a.out ? "font-semibold text-red-700" : "text-marigold-700"}`}>{a.onHand} / {a.reorderLevel}</span></li>))}</ul>
          )}
        </section>
        <section className="card p-0">
          <h2 className="border-b border-rule px-4 py-2.5 font-semibold">Expiring or expired</h2>
          {!alerts ? <Loading /> : alerts.expiring.length === 0 ? <Empty>No batch expires in the next 60 days.</Empty> : (
            <ul className="divide-y divide-rule text-sm">{alerts.expiring.map((a, k) => (
              <li key={k} className="px-4 py-2"><span className="font-medium">{a.name}</span>
                <span className="block text-xs text-slate-600">{a.placeName}, batch {a.batchNumber}, {a.quantity} left,{" "}
                  <span className={a.expired ? "font-semibold text-red-700" : "text-marigold-700"}>{a.expired ? "expired" : "expires"} {formatDate(a.expiryDate)}</span></span></li>))}</ul>
          )}
        </section>
      </aside>
    </div>
  );
}

// ------------------------------------------------------------------ issue

interface Line { itemId: string; quantity: string }

function IssueTab({ items, wards, storeStaff, onDone }: { items: StoreItem[]; wards: StoreWard[]; storeStaff: boolean; onDone: () => void }) {
  const kinds: StoreIssueKind[] = storeStaff ? ["PATIENT", "SURGERY", "TO_WARD", "TO_OT", "USE"] : ["PATIENT", "SURGERY", "USE"];
  const [kind, setKind] = useState<StoreIssueKind>("PATIENT");
  const [from, setFrom] = useState<Place>(storeStaff ? "MAIN" : "");
  const [toWardId, setToWardId] = useState("");
  const [admissionId, setAdmissionId] = useState("");
  const [surgeryId, setSurgeryId] = useState("");
  const [note, setNote] = useState("");
  const [lines, setLines] = useState<Line[]>([{ itemId: "", quantity: "1" }]);
  const [admissions, setAdmissions] = useState<StoreAdmission[]>([]);
  const [surgeries, setSurgeries] = useState<StoreSurgery[]>([]);
  const [key, setKey] = useState(newKey());
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  useEffect(() => {
    api<StoreAdmission[]>("/store/admissions").then(setAdmissions).catch(() => undefined);
    api<StoreSurgery[]>("/store/surgeries").then(setSurgeries).catch(() => undefined);
  }, []);

  // Where items may come from for this kind of issue.
  const places: [Place, string][] = useMemo(() => {
    const all: [Place, string][] = [["MAIN", "Main store"], ["OT", "Operation theatre store"], ...wards.map((w) => [`WARD:${w.id}`, w.name] as [Place, string])];
    return all.filter(([p]) => {
      if (kind === "TO_WARD" || kind === "TO_OT") return p === "MAIN";
      if (kind === "SURGERY") return p === "OT" || (storeStaff && p === "MAIN");
      if (kind === "USE") return p !== "MAIN";
      return storeStaff || p !== "MAIN";
    });
  }, [kind, wards, storeStaff]);
  useEffect(() => { if (!places.some(([p]) => p === from)) setFrom(places[0]?.[0] ?? ""); }, [places, from]);
  // A patient's issue defaults to the cupboard of the ward they are in.
  useEffect(() => {
    const a = admissions.find((x) => x.id === admissionId);
    if (kind === "PATIENT" && a && !storeStaff) setFrom(`WARD:${a.wardId}`);
  }, [admissionId, admissions, kind, storeStaff]);

  const available = (i: StoreItem) => i.places.filter((p) => placeOf(p.location, p.wardId) === from).reduce((s, p) => s + p.quantity, 0);
  const choosable = items.filter((i) => i.active && available(i) > 0);
  const byId = Object.fromEntries(items.map((i) => [i.id, i]));
  const chosen = lines.filter((l) => l.itemId);
  const billing = kind === "PATIENT" || kind === "SURGERY";
  const surgery = surgeries.find((s) => s.id === surgeryId);
  const bill = billing ? chosen.reduce((s, l) => s + (byId[l.itemId]?.billable ? Number(byId[l.itemId].patientPrice ?? 0) * Number(l.quantity || 0) : 0), 0) : 0;

  async function submit(e: FormEvent) {
    e.preventDefault();
    setError(null); setNotice(null); setBusy(true);
    try {
      const issue = await api<StoreIssue>("/store/issues", { method: "POST", body: JSON.stringify({
        kind, ...splitPlace(from), toWardId: kind === "TO_WARD" ? toWardId : null, admissionId: kind === "PATIENT" ? admissionId : null,
        surgeryId: kind === "SURGERY" ? surgeryId : null, note: note || null, idempotencyKey: key,
        lines: chosen.map((l) => ({ itemId: l.itemId, quantity: Number(l.quantity) })) }) });
      setNotice(`Issue ${issue.issueNumber}: ${issue.lines.map((l) => `${l.itemName} ×${l.quantity}`).join(", ")}.`
        + (Number(issue.billedTotal) > 0 ? ` ${formatINR(issue.billedTotal)} added to the patient's bill.` : ""));
      setLines([{ itemId: "", quantity: "1" }]); setNote(""); setKey(newKey());
      onDone();
    } catch (err) { setError(errorText(err, "Could not issue the items")); } finally { setBusy(false); }
  }

  return (
    <form onSubmit={submit} className="max-w-4xl space-y-4">
      <SuccessBanner message={notice} />
      <ErrorBanner message={error} />
      <section className="card space-y-4">
        <div className="inline-flex flex-wrap rounded-md border border-rule bg-white p-0.5 text-sm" role="radiogroup" aria-label="Issue to">
          {kinds.map((k) => (
            <button type="button" key={k} role="radio" aria-checked={kind === k} onClick={() => setKind(k)}
                    className={`rounded px-3 py-1.5 ${kind === k ? "bg-ink font-medium text-white" : "text-slate-600"}`}>{issueKindLabel[k]}</button>
          ))}
        </div>
        <div className="grid gap-3 sm:grid-cols-2">
          {kind === "PATIENT" && (
            <Field label="Patient (current admission)">
              <select className="input" required value={admissionId} onChange={(e) => setAdmissionId(e.target.value)}>
                <option value="">Choose…</option>
                {admissions.map((a) => <option key={a.id} value={a.id}>{a.bedCode} · {a.patientName} ({a.uhid}), {a.wardName}</option>)}
              </select>
            </Field>
          )}
          {kind === "SURGERY" && (
            <Field label="Surgery" hint={surgery ? (surgery.billable ? "Billable items go on this patient's bill." : "No open admission: items are recorded, not billed.") : undefined}>
              <select className="input" required value={surgeryId} onChange={(e) => setSurgeryId(e.target.value)}>
                <option value="">Choose…</option>
                {surgeries.map((s) => <option key={s.id} value={s.id}>{formatDate(s.scheduledDate)} · {s.surgeryNumber} · {s.procedure} · {s.patientName}</option>)}
              </select>
            </Field>
          )}
          {kind === "TO_WARD" && (
            <Field label="To ward">
              <select className="input" required value={toWardId} onChange={(e) => setToWardId(e.target.value)}>
                <option value="">Choose…</option>{wards.map((w) => <option key={w.id} value={w.id}>{w.name}</option>)}
              </select>
            </Field>
          )}
          <Field label="Take from">
            <select className="input" required value={from} onChange={(e) => setFrom(e.target.value)}>
              {places.map(([p, label]) => <option key={p} value={p}>{label}</option>)}
            </select>
          </Field>
        </div>
      </section>
      <section className="card space-y-3">
        <h2 className="font-semibold">Items</h2>
        {choosable.length === 0 && <p className="text-sm text-slate-600">Nothing in stock in this place. {storeStaff ? "" : "Ask the pharmacy to fill the cupboard."}</p>}
        {lines.map((l, idx) => {
          const item = byId[l.itemId];
          return (
            <div key={idx} className="flex flex-wrap items-end gap-3">
              <Field label={idx === 0 ? "Item" : ""} className="min-w-72 flex-1">
                <select className="input" aria-label={`Item ${idx + 1}`} value={l.itemId} onChange={(e) => setLines(lines.map((x, j) => (j === idx ? { ...x, itemId: e.target.value } : x)))}>
                  <option value="">Choose…</option>
                  {choosable.map((i) => <option key={i.id} value={i.id}>{i.name}: {available(i)} {i.unit} here{billing && i.billable ? `, ${formatINR(i.patientPrice)} to patient` : ""}</option>)}
                </select>
              </Field>
              <Field label={idx === 0 ? "Quantity" : ""}><input className="input w-24" inputMode="numeric" aria-label={`Quantity ${idx + 1}`} value={l.quantity}
                onChange={(e) => setLines(lines.map((x, j) => (j === idx ? { ...x, quantity: e.target.value.replace(/\D/g, "") } : x)))} /></Field>
              <span className="w-20 pb-2 text-xs text-slate-500">{item?.unit ?? ""}</span>
              {lines.length > 1 && <button type="button" className="mb-1 p-2 text-slate-500 hover:text-red-700" aria-label="Remove this item"
                                           onClick={() => setLines(lines.filter((_, j) => j !== idx))}><Trash2 className="h-4 w-4" aria-hidden /></button>}
            </div>
          );
        })}
        <button type="button" className="btn-secondary" disabled={lines.length >= 40} onClick={() => setLines([...lines, { itemId: "", quantity: "1" }])}><Plus className="h-4 w-4" aria-hidden />Add an item</button>
        <Field label="Note"><input className="input" maxLength={300} value={note} onChange={(e) => setNote(e.target.value)} /></Field>
      </section>
      <div className="flex items-center gap-4">
        <button className="btn-primary" disabled={busy || chosen.length === 0}>Issue items</button>
        {billing && bill > 0 && <span className="text-sm text-slate-600">{kind === "SURGERY" && surgery && !surgery.billable ? "Billable value (not billed: no open admission)" : "Goes on the patient's bill"}: <b>{formatINR(bill)}</b></span>}
      </div>
    </form>
  );
}

// ------------------------------------------------------------------ issues and returns

function IssuesTab({ storeStaff, onChanged }: { storeStaff: boolean; onChanged: () => void }) {
  const [date, setDate] = useState(todayIST());
  const [list, setList] = useState<StoreIssue[] | null>(null);
  const [returning, setReturning] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const load = useCallback(() => { api<StoreIssue[]>(`/store/issues?date=${date}`).then(setList).catch(() => setList([])); }, [date]);
  useEffect(() => { setList(null); load(); }, [load]);
  const canReturn = (i: StoreIssue) => storeStaff || (i.from !== "MAIN" && i.kind !== "TO_WARD" && i.kind !== "TO_OT");
  return (
    <div className="space-y-4">
      <div className="flex items-end gap-3"><Field label="Date"><input type="date" className="input w-44" value={date} max={todayIST()} onChange={(e) => e.target.value && setDate(e.target.value)} /></Field></div>
      <SuccessBanner message={notice} />
      <div className="card p-0">
        {list === null ? <Loading /> : list.length === 0 ? <Empty>No issues on {formatDate(date)}.</Empty> : (
          <ul className="divide-y divide-rule">
            {list.map((i) => (
              <li key={i.id} className="px-5 py-3 text-sm">
                <div className="flex flex-wrap items-baseline gap-x-3">
                  <span className="font-medium">{i.issueNumber}</span>
                  <span>{issueKindLabel[i.kind]}: {i.kind === "SURGERY" ? `${i.surgeryNumber}, ${i.patientName}` : i.toName}{i.admissionNumber && i.kind === "PATIENT" ? ` (${i.admissionNumber})` : ""}</span>
                  <span className="text-xs text-slate-500">from {i.fromName}, {formatShortDateTime(i.issuedAt)}, {i.issuedByName}</span>
                  {Number(i.billedTotal) > 0 && <span className="ml-auto text-xs font-medium text-emerald-800">{formatINR(i.billedTotal)} on the bill</span>}
                </div>
                <p className="mt-1 text-slate-700">{i.lines.map((l) => `${l.itemName} ×${l.quantity}${l.returnedQuantity ? ` (${l.returnedQuantity} back)` : ""}`).join(", ")}</p>
                {i.returns.length > 0 && <p className="mt-1 text-xs text-slate-500">Returned: {i.returns.map((r) => `${r.itemName} ×${r.quantity} by ${r.returnedByName}, “${r.reason}”${Number(r.creditedAmount) > 0 ? `, ${formatINR(r.creditedAmount)} off the bill` : ""}`).join("; ")}</p>}
                {i.note && <p className="mt-1 text-xs text-slate-500">Note: {i.note}</p>}
                {canReturn(i) && i.lines.some((l) => l.returnedQuantity < l.quantity) && (
                  returning === i.id
                    ? <ReturnForm issue={i} onDone={(msg) => { setReturning(null); setNotice(msg); load(); onChanged(); }} onCancel={() => setReturning(null)} />
                    : <button className="mt-2 text-xs text-brand-600 hover:underline" onClick={() => setReturning(i.id)}>Take back unused items</button>
                )}
              </li>
            ))}
          </ul>
        )}
      </div>
    </div>
  );
}

function ReturnForm({ issue, onDone, onCancel }: { issue: StoreIssue; onDone: (msg: string) => void; onCancel: () => void }) {
  const [qty, setQty] = useState<Record<string, string>>({});
  const [reason, setReason] = useState("");
  const [error, setError] = useState<string | null>(null);
  async function submit(e: FormEvent) {
    e.preventDefault();
    setError(null);
    const lines = Object.entries(qty).filter(([, q]) => Number(q) > 0).map(([lineId, q]) => ({ lineId, quantity: Number(q) }));
    try {
      const after = await api<StoreIssue>(`/store/issues/${issue.id}/returns`, { method: "POST", body: JSON.stringify({ reason, lines }) });
      onDone(`Taken back on ${after.issueNumber}.${Number(after.billedTotal) < Number(issue.billedTotal) ? ` The bill is ${formatINR(Number(issue.billedTotal) - Number(after.billedTotal))} less.` : ""}`);
    } catch (err) { setError(errorText(err, "Could not take the items back")); }
  }
  const back = issue.kind === "TO_WARD" || issue.kind === "TO_OT" ? "the main store" : issue.fromName;
  return (
    <form onSubmit={submit} className="mt-3 space-y-2 rounded-md border border-rule bg-paper/60 p-3">
      <ErrorBanner message={error} />
      <p className="text-xs text-slate-600">Unused items go back to {back}{issue.lines.some((l) => l.billed) ? "; billed items come off the patient's bill" : ""}.</p>
      {issue.lines.filter((l) => l.returnedQuantity < l.quantity).map((l) => (
        <label key={l.id} className="flex items-center gap-3 text-sm">
          <span className="min-w-64 flex-1">{l.itemName} <span className="text-xs text-slate-500">({l.quantity - l.returnedQuantity} can come back)</span></span>
          <input className="input w-24" inputMode="numeric" aria-label={`Return ${l.itemName}`} value={qty[l.id] ?? ""}
                 onChange={(e) => setQty({ ...qty, [l.id]: e.target.value.replace(/\D/g, "") })} />
        </label>
      ))}
      <Field label="Why"><input className="input" required maxLength={300} placeholder="Not used, patient discharged…" value={reason} onChange={(e) => setReason(e.target.value)} /></Field>
      <div className="flex gap-2"><button className="btn-primary">Take back</button><button type="button" className="btn-secondary" onClick={onCancel}>Cancel</button></div>
    </form>
  );
}

// ------------------------------------------------------------------ stock in

interface ReceiveLine { itemId: string; batchNumber: string; expiryDate: string; quantity: string; unitCost: string }

function ReceiveTab({ items, onDone }: { items: StoreItem[]; onDone: () => void }) {
  const blank: ReceiveLine = { itemId: "", batchNumber: "", expiryDate: "", quantity: "", unitCost: "" };
  const [head, setHead] = useState({ supplier: "", invoiceNumber: "", invoiceDate: todayIST() });
  const [lines, setLines] = useState<ReceiveLine[]>([blank]);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const setLine = (i: number, k: keyof ReceiveLine, v: string) => setLines(lines.map((x, j) => (j === i ? { ...x, [k]: v } : x)));
  const value = lines.reduce((s, l) => s + Number(l.quantity || 0) * Number(l.unitCost || 0), 0);
  async function submit(e: FormEvent) {
    e.preventDefault();
    setError(null); setNotice(null); setBusy(true);
    try {
      const r = await api<{ invoiceNumber: string; lines: number; units: number; value: number }>("/store/receipts", { method: "POST", body: JSON.stringify({
        ...head, invoiceDate: head.invoiceDate || null,
        lines: lines.filter((l) => l.itemId).map((l) => ({ itemId: l.itemId, batchNumber: l.batchNumber, expiryDate: l.expiryDate || null,
          quantity: Number(l.quantity), unitCost: Number(l.unitCost) })) }) });
      setNotice(`Invoice ${r.invoiceNumber}: ${r.lines} items, ${r.units.toLocaleString("en-IN")} units worth ${formatINR(r.value)} added to the main store.`);
      setLines([blank]); setHead({ supplier: "", invoiceNumber: "", invoiceDate: todayIST() });
      onDone();
    } catch (err) { setError(errorText(err, "Could not take the stock in")); } finally { setBusy(false); }
  }
  return (
    <form onSubmit={submit} className="max-w-5xl space-y-4">
      <SuccessBanner message={notice} />
      <ErrorBanner message={error} />
      <section className="card grid gap-3 sm:grid-cols-3">
        <Field label="Supplier"><input className="input" required maxLength={150} value={head.supplier} onChange={(e) => setHead({ ...head, supplier: e.target.value })} /></Field>
        <Field label="Invoice number"><input className="input" required maxLength={50} value={head.invoiceNumber} onChange={(e) => setHead({ ...head, invoiceNumber: e.target.value })} /></Field>
        <Field label="Invoice date"><input type="date" className="input" max={todayIST()} value={head.invoiceDate} onChange={(e) => setHead({ ...head, invoiceDate: e.target.value })} /></Field>
      </section>
      <section className="card space-y-3">
        <h2 className="font-semibold">Items on the invoice</h2>
        {lines.map((l, i) => (
          <div key={i} className="grid items-end gap-3 sm:grid-cols-[1fr_8rem_9rem_6rem_7rem_2rem]">
            <Field label={i === 0 ? "Item" : ""}><select className="input" aria-label={`Item ${i + 1}`} value={l.itemId} onChange={(e) => setLine(i, "itemId", e.target.value)}>
              <option value="">Choose…</option>{items.filter((x) => x.active).map((x) => <option key={x.id} value={x.id}>{x.name} (per {x.unit})</option>)}</select></Field>
            <Field label={i === 0 ? "Batch" : ""}><input className="input" aria-label={`Batch ${i + 1}`} required={Boolean(l.itemId)} maxLength={40} value={l.batchNumber} onChange={(e) => setLine(i, "batchNumber", e.target.value)} /></Field>
            <Field label={i === 0 ? "Expiry (if any)" : ""}><input type="date" className="input" aria-label={`Expiry ${i + 1}`} min={todayIST()} value={l.expiryDate} onChange={(e) => setLine(i, "expiryDate", e.target.value)} /></Field>
            <Field label={i === 0 ? "Quantity" : ""}><input className="input" inputMode="numeric" aria-label={`Quantity ${i + 1}`} required={Boolean(l.itemId)} value={l.quantity} onChange={(e) => setLine(i, "quantity", e.target.value.replace(/\D/g, ""))} /></Field>
            <Field label={i === 0 ? "Cost per unit (₹)" : ""}><input className="input" inputMode="decimal" aria-label={`Cost ${i + 1}`} required={Boolean(l.itemId)} value={l.unitCost} onChange={(e) => setLine(i, "unitCost", e.target.value)} /></Field>
            <button type="button" className="mb-1 p-2 text-slate-500 hover:text-red-700 disabled:opacity-30" aria-label="Remove this line" disabled={lines.length === 1}
                    onClick={() => setLines(lines.filter((_, j) => j !== i))}><Trash2 className="h-4 w-4" aria-hidden /></button>
          </div>
        ))}
        <div className="flex items-center justify-between border-t border-rule pt-3">
          <button type="button" className="btn-secondary" disabled={lines.length >= 60} onClick={() => setLines([...lines, blank])}><Plus className="h-4 w-4" aria-hidden />Add a line</button>
          <p className="text-sm">Invoice value <span className="figure ml-2 text-2xl">{formatINR(value)}</span></p>
        </div>
      </section>
      <button className="btn-primary" disabled={busy}><PackagePlus className="h-4 w-4" aria-hidden />Add to main store</button>
    </form>
  );
}

// ------------------------------------------------------------------ item ledger

function LedgerTab({ items, wards, itemId, setItemId }: { items: StoreItem[]; wards: StoreWard[]; itemId: string; setItemId: (id: string) => void }) {
  const [scope, setScope] = useState<Place | "ALL">("ALL");
  const [from, setFrom] = useState(todayIST().slice(0, 8) + "01");
  const [to, setTo] = useState(todayIST());
  const [ledger, setLedger] = useState<StoreLedger | null>(null);
  const [error, setError] = useState<string | null>(null);
  useEffect(() => { if (!itemId && items.length) setItemId(items[0].id); }, [items, itemId, setItemId]);
  useEffect(() => {
    if (!itemId) return;
    setLedger(null); setError(null);
    const s = scope.startsWith("WARD:") ? `scope=WARD&wardId=${scope.slice(5)}` : `scope=${scope}`;
    api<StoreLedger>(`/store/items/${itemId}/ledger?${s}&from=${from}&to=${to}`).then(setLedger).catch((e) => setError(errorText(e, "Could not load the ledger")));
  }, [itemId, scope, from, to]);
  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-end gap-3">
        <Field label="Item"><select className="input w-80" value={itemId} onChange={(e) => setItemId(e.target.value)}>{items.map((i) => <option key={i.id} value={i.id}>{i.name}</option>)}</select></Field>
        <Field label="Place"><select className="input w-56" value={scope} onChange={(e) => setScope(e.target.value)}>
          <option value="ALL">Whole hospital</option><option value="MAIN">Main store</option><option value="OT">Operation theatre store</option>
          {wards.map((w) => <option key={w.id} value={`WARD:${w.id}`}>{w.name}</option>)}</select></Field>
        <Field label="From"><input type="date" className="input w-40" value={from} max={to} onChange={(e) => e.target.value && setFrom(e.target.value)} /></Field>
        <Field label="To"><input type="date" className="input w-40" value={to} max={todayIST()} onChange={(e) => e.target.value && setTo(e.target.value)} /></Field>
      </div>
      <ErrorBanner message={error} />
      {ledger === null ? (error ? null : <Loading />) : (
        <div className="card overflow-x-auto p-0">
          <table className="w-full text-left text-sm">
            <thead className="register-head"><tr><th className="px-3">Date</th><th className="px-3">Movement</th><th className="px-3">Particulars</th><th className="px-3">Place</th>
              <th className="px-3">Batch</th><th className="px-3 text-right">In</th><th className="px-3 text-right">Out</th><th className="px-3 text-right">Balance</th><th className="px-3">By</th></tr></thead>
            <tbody className="divide-y divide-rule">
              <tr className="bg-paper/60 text-slate-600"><td className="px-3 py-1.5" colSpan={7}>Opening balance, {ledger.scope.toLowerCase()}, {formatDate(ledger.from)}</td><td className="px-3 py-1.5 text-right font-medium tabular-nums">{ledger.opening}</td><td /></tr>
              {ledger.rows.length === 0 && <tr><td colSpan={9}><Empty>No movement in these dates.</Empty></td></tr>}
              {ledger.rows.map((r, i) => (
                <tr key={i}>
                  <td className="px-3 py-1.5 whitespace-nowrap">{formatShortDateTime(r.at)}</td>
                  <td className="px-3 py-1.5">{storeMoveLabel[r.kind] ?? r.kind}<span className="block text-xs text-slate-500">{r.reference}</span></td>
                  <td className="px-3 py-1.5 text-slate-700">{r.particulars}</td>
                  <td className="px-3 py-1.5 text-xs">{r.placeName}</td>
                  <td className="px-3 py-1.5 text-xs">{r.batchNumber}</td>
                  <td className="px-3 py-1.5 text-right tabular-nums">{r.quantityIn || ""}</td>
                  <td className="px-3 py-1.5 text-right tabular-nums">{r.quantityOut || ""}</td>
                  <td className="px-3 py-1.5 text-right font-medium tabular-nums">{r.balance}</td>
                  <td className="px-3 py-1.5 text-xs text-slate-600">{r.byName}</td>
                </tr>
              ))}
              <tr className="font-medium"><td className="px-3 py-2" colSpan={5}>Closing balance, {formatDate(ledger.to)}</td><td className="px-3 py-2 text-right tabular-nums">{ledger.totalIn}</td>
                <td className="px-3 py-2 text-right tabular-nums">{ledger.totalOut}</td><td className="px-3 py-2 text-right tabular-nums">{ledger.closing}</td><td /></tr>
            </tbody>
          </table>
        </div>
      )}
    </div>
  );
}

// ------------------------------------------------------------------ item list

const CATEGORIES = Object.keys(storeCategoryLabel) as StoreCategory[];

function ItemsTab({ items, onSaved }: { items: StoreItem[]; onSaved: () => void }) {
  const [editing, setEditing] = useState<StoreItem | "new" | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  return (
    <div className="space-y-4">
      <SuccessBanner message={notice} />
      <button className="btn-primary" onClick={() => setEditing("new")}><Plus className="h-4 w-4" aria-hidden />New item</button>
      {editing && <ItemForm item={editing === "new" ? null : editing} onDone={(msg) => { setEditing(null); if (msg) { setNotice(msg); onSaved(); } }} />}
      <div className="card overflow-x-auto p-0">
        <table className="w-full text-left text-sm">
          <thead className="register-head"><tr><th className="px-4">Item</th><th className="px-4">Category</th><th className="px-4">Unit</th><th className="px-4 text-right">Reorder at</th><th className="px-4 text-right">Patient price</th><th className="px-4" /></tr></thead>
          <tbody className="divide-y divide-rule">
            {items.map((i) => (
              <tr key={i.id} className={i.active ? "" : "text-slate-400"}>
                <td className="px-4 py-2">{i.name}{!i.active && " (not in use)"}</td><td className="px-4 py-2">{storeCategoryLabel[i.category]}</td><td className="px-4 py-2">{i.unit}</td>
                <td className="px-4 py-2 text-right tabular-nums">{i.reorderLevel}</td>
                <td className="px-4 py-2 text-right tabular-nums">{i.billable ? formatINR(i.patientPrice) : <span className="text-xs text-slate-500">Not billed</span>}</td>
                <td className="px-4 py-2 text-right"><button className="text-brand-600 hover:underline" onClick={() => setEditing(i)}>Change</button></td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </div>
  );
}

function ItemForm({ item, onDone }: { item: StoreItem | null; onDone: (msg: string | null) => void }) {
  const [f, setF] = useState({ name: item?.name ?? "", category: item?.category ?? "OTHER", unit: item?.unit ?? "piece", reorderLevel: String(item?.reorderLevel ?? 0),
    billable: item?.billable ?? false, patientPrice: item?.patientPrice != null ? String(item.patientPrice) : "", active: item?.active ?? true });
  const [error, setError] = useState<string | null>(null);
  async function submit(e: FormEvent) {
    e.preventDefault();
    setError(null);
    try {
      const saved = await api<StoreItem>(item ? `/store/items/${item.id}` : "/store/items", { method: item ? "PUT" : "POST", body: JSON.stringify({
        ...f, reorderLevel: Number(f.reorderLevel || 0), patientPrice: f.patientPrice === "" ? null : Number(f.patientPrice) }) });
      onDone(`${saved.name} saved${saved.billable ? `, billed at ${formatINR(saved.patientPrice)}` : ", not billed to patients"}.`);
    } catch (err) { setError(errorText(err, "Could not save the item")); }
  }
  return (
    <form onSubmit={submit} className="card grid gap-3 sm:grid-cols-4">
      <div className="sm:col-span-4"><ErrorBanner message={error} /></div>
      <Field label="Name" className="sm:col-span-2"><input className="input" required maxLength={150} value={f.name} onChange={(e) => setF({ ...f, name: e.target.value })} /></Field>
      <Field label="Category"><select className="input" value={f.category} onChange={(e) => setF({ ...f, category: e.target.value as StoreCategory })}>{CATEGORIES.map((c) => <option key={c} value={c}>{storeCategoryLabel[c]}</option>)}</select></Field>
      <Field label="Unit" hint="piece, pair, packet, roll…"><input className="input" required maxLength={20} value={f.unit} onChange={(e) => setF({ ...f, unit: e.target.value })} /></Field>
      <Field label="Reorder at"><input className="input" inputMode="numeric" value={f.reorderLevel} onChange={(e) => setF({ ...f, reorderLevel: e.target.value.replace(/\D/g, "") })} /></Field>
      <label className="flex items-center gap-2 self-end pb-2 text-sm"><input type="checkbox" checked={f.billable} onChange={(e) => setF({ ...f, billable: e.target.checked })} />Charge to the patient</label>
      <Field label="Price to the patient (₹)"><input className="input" inputMode="decimal" required={f.billable} value={f.patientPrice} onChange={(e) => setF({ ...f, patientPrice: e.target.value })} /></Field>
      <label className="flex items-center gap-2 self-end pb-2 text-sm"><input type="checkbox" checked={f.active} onChange={(e) => setF({ ...f, active: e.target.checked })} />In use</label>
      <div className="flex gap-2 sm:col-span-4"><button className="btn-primary">{item ? "Save changes" : "Add item"}</button><button type="button" className="btn-secondary" onClick={() => onDone(null)}>Cancel</button></div>
    </form>
  );
}
