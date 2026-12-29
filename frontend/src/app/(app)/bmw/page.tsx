"use client";

import { Download, History, Printer } from "lucide-react";
import Link from "next/link";
import { FormEvent, useCallback, useEffect, useState } from "react";
import { Empty, ErrorBanner, Field, Loading, PageHeader, StatStrip, SuccessBanner } from "@/components/ui";
import { api } from "@/lib/api";
import { formatDate, formatDateTime, formatShortDateTime, todayIST } from "@/lib/format";
import { useSession } from "@/lib/session";
import { bmwCategories, errorText, kg, monthLabel, thisMonth, type BmwColour } from "@/lib/stores";
import type { BmwEntry, BmwHandover, BmwKg, BmwLocation, BmwMonth, BmwSettings, BmwYear, ClinicalAmendment, StoreWard } from "@/lib/types";

type Tab = "daily" | "handovers" | "monthly" | "annual" | "settings";

export default function BiomedicalWastePage() {
  const me = useSession();
  const admin = me.role === "ADMIN";
  const [tab, setTab] = useState<Tab>("daily");
  const [settings, setSettings] = useState<BmwSettings | null>(null);
  const [wards, setWards] = useState<StoreWard[]>([]);
  useEffect(() => {
    api<BmwSettings>("/bmw/settings").then(setSettings).catch(() => undefined);
    api<StoreWard[]>("/store/wards").then(setWards).catch(() => undefined);
  }, []);
  const tabs: [Tab, string][] = [["daily", "Daily weights"], ["handovers", "Handovers to CBWTF"],
    ...(admin ? [["monthly", "Monthly summary"], ["annual", "Annual report (Form IV)"], ["settings", "Authorisation and CBWTF"]] as [Tab, string][] : [])];
  return (
    <div>
      <PageHeader title="Biomedical waste register"
                  subtitle={<>Waste weighed every day by colour category, and each handover to the common treatment facility, as the Bio-Medical Waste Management Rules, 2016 ask.
                    {settings?.cbwtfName ? <> Collected by <b>{settings.cbwtfName}</b>.</> : null} An entry is corrected with a reason, never overwritten.</>} />
      {settings?.authorisationExpired && <p role="alert" className="alert-strip mb-4">The pollution control board authorisation ({settings.authorisationNumber}) expired on {formatDate(settings.authorisationValidUntil)}. Renew it.</p>}
      <div role="tablist" className="mb-4 flex flex-wrap gap-1 border-b border-rule">
        {tabs.map(([key, label]) => (
          <button key={key} role="tab" aria-selected={tab === key} onClick={() => setTab(key)}
                  className={`-mb-px border-b-2 px-4 py-2 text-sm ${tab === key ? "border-ink font-medium text-ink" : "border-transparent text-slate-500 hover:text-ink"}`}>{label}</button>
        ))}
      </div>
      {tab === "daily" && <DailyTab wards={wards} />}
      {tab === "handovers" && <HandoversTab settings={settings} />}
      {tab === "monthly" && admin && <MonthlyTab />}
      {tab === "annual" && admin && <AnnualTab />}
      {tab === "settings" && admin && <SettingsTab settings={settings} onSaved={setSettings} />}
    </div>
  );
}

function Dot({ colour }: { colour: BmwColour }) {
  const c = bmwCategories.find((x) => x.key === colour)!;
  return <span className={`inline-block h-3 w-3 rounded-full ${c.dot}`} aria-hidden />;
}

function KgInputs({ value, onChange, bags }: { value: Record<string, string>; onChange: (k: string, v: string) => void; bags?: boolean }) {
  return (
    <div className="grid gap-3 sm:grid-cols-4">
      {bmwCategories.map((c) => (
        <div key={c.key} className="space-y-2">
          <Field label={`${c.label} / ${c.mr} (kg)`} hint={c.hint}>
            <div className="flex items-center gap-2"><Dot colour={c.key} />
              <input className="input" inputMode="decimal" aria-label={`${c.label} kg`} value={value[`${c.key}Kg`] ?? ""}
                     onChange={(e) => onChange(`${c.key}Kg`, e.target.value.replace(/[^0-9.]/g, ""))} /></div>
          </Field>
          {bags && <Field label={c.key === "white" ? "Containers" : c.key === "blue" ? "Boxes" : "Bags"}>
            <input className="input" inputMode="numeric" aria-label={`${c.label} bags`} value={value[`${c.key}Bags`] ?? ""}
                   onChange={(e) => onChange(`${c.key}Bags`, e.target.value.replace(/\D/g, ""))} /></Field>}
        </div>
      ))}
    </div>
  );
}

const num = (v: string | undefined) => (v === undefined || v === "" ? 0 : Number(v));
const kgBody = (v: Record<string, string>) => ({ yellowKg: num(v.yellowKg), redKg: num(v.redKg), whiteKg: num(v.whiteKg), blueKg: num(v.blueKg) });

// ------------------------------------------------------------------ daily weights

function DailyTab({ wards }: { wards: StoreWard[] }) {
  const [month, setMonth] = useState(thisMonth());
  const [list, setList] = useState<BmwEntry[] | null>(null);
  const [f, setF] = useState<Record<string, string>>({ entryDate: todayIST(), place: "HOSPITAL", note: "" });
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [correcting, setCorrecting] = useState<string | null>(null);
  const [history, setHistory] = useState<{ id: string; list: ClinicalAmendment[] } | null>(null);
  const load = useCallback(() => { api<BmwEntry[]>(`/bmw/entries?month=${month}`).then(setList).catch(() => setList([])); }, [month]);
  useEffect(() => { setList(null); load(); }, [load]);
  const place = f.place.startsWith("WARD:") ? { location: "WARD" as BmwLocation, wardId: f.place.slice(5) } : { location: f.place as BmwLocation, wardId: null };
  async function submit(e: FormEvent) {
    e.preventDefault();
    setError(null); setNotice(null);
    try {
      const saved = await api<BmwEntry>("/bmw/entries", { method: "POST", body: JSON.stringify({ entryDate: f.entryDate, ...place, ...kgBody(f), note: f.note || null }) });
      setNotice(`${formatDate(saved.entryDate)}, ${saved.placeName}: ${kg(saved.totalKg)} kg recorded.`);
      setF({ entryDate: f.entryDate, place: f.place, note: "" });
      if (saved.entryDate.slice(0, 7) === month) load(); else setMonth(saved.entryDate.slice(0, 7));
    } catch (err) { setError(errorText(err, "Could not save the weights")); }
  }
  const total = (["yellow", "red", "white", "blue"] as const).reduce((s, k) => s + num(f[`${k}Kg`]), 0);
  const byDate = new Map<string, BmwEntry[]>();
  for (const e of list ?? []) byDate.set(e.entryDate, [...(byDate.get(e.entryDate) ?? []), e]);
  return (
    <div className="space-y-5">
      <form onSubmit={submit} className="card space-y-4">
        <h2 className="font-semibold">Record the day&apos;s waste</h2>
        <ErrorBanner message={error} />
        <SuccessBanner message={notice} />
        <div className="grid gap-3 sm:grid-cols-3">
          <Field label="Date"><input type="date" className="input" required max={todayIST()} value={f.entryDate} onChange={(e) => setF({ ...f, entryDate: e.target.value })} /></Field>
          <Field label="Weighed for" hint="Either the whole hospital, or ward by ward and the theatre: not both on one day">
            <select className="input" value={f.place} onChange={(e) => setF({ ...f, place: e.target.value })}>
              <option value="HOSPITAL">Whole hospital</option><option value="OT">Operation theatre</option>
              {wards.map((w) => <option key={w.id} value={`WARD:${w.id}`}>{w.name}</option>)}
            </select>
          </Field>
          <Field label="Note"><input className="input" maxLength={300} value={f.note} onChange={(e) => setF({ ...f, note: e.target.value })} /></Field>
        </div>
        <KgInputs value={f} onChange={(k, v) => setF({ ...f, [k]: v })} />
        <div className="flex items-center gap-4"><button className="btn-primary" disabled={total <= 0}>Save weights</button><span className="text-sm text-slate-600">Total {kg(total)} kg</span></div>
      </form>

      <div className="flex items-end gap-3"><Field label="Month"><input type="month" className="input w-44" value={month} max={thisMonth()} onChange={(e) => e.target.value && setMonth(e.target.value)} /></Field></div>
      <div className="card overflow-x-auto p-0">
        {list === null ? <Loading /> : list.length === 0 ? <Empty>No waste recorded in {monthLabel(month)}.</Empty> : (
          <table className="w-full text-left text-sm">
            <thead className="register-head"><tr><th className="px-3">Date</th><th className="px-3">Place</th>
              {bmwCategories.map((c) => <th key={c.key} className="px-3 text-right"><span className="inline-flex items-center gap-1.5"><Dot colour={c.key} />{c.label}</span></th>)}
              <th className="px-3 text-right">Total kg</th><th className="px-3">Recorded by</th><th className="px-3" /></tr></thead>
            <tbody className="divide-y divide-rule">
              {[...byDate.entries()].map(([date, rows]) => rows.map((e, i) => (
                <tr key={e.id} className="align-top">
                  <td className="px-3 py-1.5 whitespace-nowrap">{i === 0 ? formatDate(date) : ""}</td>
                  <td className="px-3 py-1.5">{e.placeName}{e.note && <span className="block text-xs text-slate-500">{e.note}</span>}</td>
                  <td className="px-3 py-1.5 text-right tabular-nums">{kg(e.yellowKg)}</td><td className="px-3 py-1.5 text-right tabular-nums">{kg(e.redKg)}</td>
                  <td className="px-3 py-1.5 text-right tabular-nums">{kg(e.whiteKg)}</td><td className="px-3 py-1.5 text-right tabular-nums">{kg(e.blueKg)}</td>
                  <td className="px-3 py-1.5 text-right font-medium tabular-nums">{kg(e.totalKg)}</td>
                  <td className="px-3 py-1.5 text-xs text-slate-600">{e.recordedByName}, {formatShortDateTime(e.recordedAt)}
                    {e.amendmentCount > 0 && <button className="ml-1 inline-flex items-center gap-1 text-brand-600 hover:underline" onClick={async () =>
                      setHistory({ id: e.id, list: await api<ClinicalAmendment[]>(`/bmw/entries/${e.id}/amendments`) })}><History className="h-3 w-3" aria-hidden />corrected {e.amendmentCount}×</button>}
                    {history?.id === e.id && <ul className="mt-1 space-y-1">{history.list.map((a) => <li key={a.id}>{formatDateTime(a.createdAt)}, {a.amendedByName}: “{a.reason}”. Before: yellow {String(a.previous.yellow_kg)}, red {String(a.previous.red_kg)}, white {String(a.previous.white_kg)}, blue {String(a.previous.blue_kg)} kg</li>)}</ul>}
                    {correcting === e.id && <CorrectEntry entry={e} onDone={(msg) => { setCorrecting(null); if (msg) { setNotice(msg); load(); } }} />}
                  </td>
                  <td className="px-3 py-1.5 text-right">{correcting !== e.id && <button className="text-xs text-brand-600 hover:underline" onClick={() => setCorrecting(e.id)}>Correct</button>}</td>
                </tr>
              )))}
            </tbody>
          </table>
        )}
      </div>
    </div>
  );
}

function CorrectEntry({ entry, onDone }: { entry: BmwEntry; onDone: (msg: string | null) => void }) {
  const [v, setV] = useState<Record<string, string>>({ yellowKg: String(entry.yellowKg), redKg: String(entry.redKg), whiteKg: String(entry.whiteKg), blueKg: String(entry.blueKg), note: entry.note ?? "", reason: "" });
  const [error, setError] = useState<string | null>(null);
  async function submit(e: FormEvent) {
    e.preventDefault();
    setError(null);
    try {
      await api<BmwEntry>(`/bmw/entries/${entry.id}`, { method: "PUT", body: JSON.stringify({ entryDate: entry.entryDate, location: entry.location, wardId: entry.wardId,
        ...kgBody(v), note: v.note || null, correctionReason: v.reason }) });
      onDone(`Entry for ${formatDate(entry.entryDate)}, ${entry.placeName} corrected. The earlier weights are kept.`);
    } catch (err) { setError(errorText(err, "Could not correct the entry")); }
  }
  return (
    <form onSubmit={submit} className="mt-2 space-y-2 rounded-md border border-rule bg-paper/60 p-3 text-sm text-ink">
      <ErrorBanner message={error} />
      <KgInputs value={v} onChange={(k, x) => setV({ ...v, [k]: x })} />
      <Field label="Reason for the correction"><input className="input" required maxLength={500} value={v.reason} onChange={(e) => setV({ ...v, reason: e.target.value })} /></Field>
      <div className="flex gap-2"><button className="btn-primary">Save correction</button><button type="button" className="btn-secondary" onClick={() => onDone(null)}>Cancel</button></div>
    </form>
  );
}

// ------------------------------------------------------------------ handovers

function handoverForm(h?: BmwHandover): Record<string, string> {
  const now = new Date();
  const local = h ? new Date(h.handedOverAt) : now;
  const time = new Intl.DateTimeFormat("en-GB", { hour: "2-digit", minute: "2-digit", hour12: false, timeZone: "Asia/Kolkata" }).format(local);
  const date = new Intl.DateTimeFormat("en-CA", { timeZone: "Asia/Kolkata" }).format(local);
  return {
    date, time, operatorName: h?.operatorName ?? "", vehicleNumber: h?.vehicleNumber ?? "", manifestNumber: h?.manifestNumber ?? "", receivedBy: h?.receivedBy ?? "", note: h?.note ?? "",
    yellowKg: h ? String(h.yellowKg) : "", redKg: h ? String(h.redKg) : "", whiteKg: h ? String(h.whiteKg) : "", blueKg: h ? String(h.blueKg) : "",
    yellowBags: h ? String(h.yellowBags) : "", redBags: h ? String(h.redBags) : "", whiteBags: h ? String(h.whiteBags) : "", blueBags: h ? String(h.blueBags) : "", reason: "",
  };
}

function handoverBody(f: Record<string, string>) {
  return { date: f.date, time: f.time, operatorName: f.operatorName, vehicleNumber: f.vehicleNumber, manifestNumber: f.manifestNumber, receivedBy: f.receivedBy,
    note: f.note || null, ...kgBody(f), yellowBags: num(f.yellowBags), redBags: num(f.redBags), whiteBags: num(f.whiteBags), blueBags: num(f.blueBags) };
}

function HandoverFields({ f, set }: { f: Record<string, string>; set: (k: string, v: string) => void }) {
  return (
    <>
      <div className="grid gap-3 sm:grid-cols-3">
        <Field label="Date"><input type="date" className="input" required max={todayIST()} value={f.date} onChange={(e) => set("date", e.target.value)} /></Field>
        <Field label="Time"><input type="time" className="input" required value={f.time} onChange={(e) => set("time", e.target.value)} /></Field>
        <Field label="Manifest / challan number"><input className="input" required maxLength={50} value={f.manifestNumber} onChange={(e) => set("manifestNumber", e.target.value)} /></Field>
        <Field label="CBWTF staff (driver) name"><input className="input" required maxLength={150} value={f.operatorName} onChange={(e) => set("operatorName", e.target.value)} /></Field>
        <Field label="Vehicle number"><input className="input uppercase" required maxLength={20} placeholder="MH 19 BM 4471" value={f.vehicleNumber} onChange={(e) => set("vehicleNumber", e.target.value)} /></Field>
        <Field label="Handed over by / received by"><input className="input" required maxLength={150} value={f.receivedBy} onChange={(e) => set("receivedBy", e.target.value)} /></Field>
      </div>
      <KgInputs value={f} onChange={set} bags />
      <Field label="Note"><input className="input" maxLength={300} value={f.note} onChange={(e) => set("note", e.target.value)} /></Field>
    </>
  );
}

function HandoversTab({ settings }: { settings: BmwSettings | null }) {
  const [month, setMonth] = useState(thisMonth());
  const [list, setList] = useState<BmwHandover[] | null>(null);
  const [f, setF] = useState<Record<string, string>>(handoverForm());
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [correcting, setCorrecting] = useState<string | null>(null);
  const load = useCallback(() => { api<BmwHandover[]>(`/bmw/handovers?month=${month}`).then(setList).catch(() => setList([])); }, [month]);
  useEffect(() => { setList(null); load(); }, [load]);
  async function submit(e: FormEvent) {
    e.preventDefault();
    setError(null); setNotice(null);
    try {
      const h = await api<BmwHandover>("/bmw/handovers", { method: "POST", body: JSON.stringify(handoverBody(f)) });
      setNotice(`Manifest ${h.manifestNumber}: ${h.totalBags} bags, ${kg(h.totalKg)} kg handed over to ${settings?.cbwtfName ?? "the CBWTF"}.`);
      setF(handoverForm()); load();
    } catch (err) { setError(errorText(err, "Could not save the handover")); }
  }
  return (
    <div className="space-y-5">
      <form onSubmit={submit} className="card space-y-4">
        <h2 className="font-semibold">Record a collection{settings?.cbwtfName ? ` by ${settings.cbwtfName}` : ""}</h2>
        <p className="text-sm text-slate-600">Copy the figures from the manifest the CBWTF staff sign. Waste must leave within 48 hours.</p>
        <ErrorBanner message={error} />
        <SuccessBanner message={notice} />
        <HandoverFields f={f} set={(k, v) => setF({ ...f, [k]: v })} />
        <button className="btn-primary">Save handover</button>
      </form>
      <div className="flex items-end gap-3"><Field label="Month"><input type="month" className="input w-44" value={month} max={thisMonth()} onChange={(e) => e.target.value && setMonth(e.target.value)} /></Field></div>
      <div className="card overflow-x-auto p-0">
        {list === null ? <Loading /> : list.length === 0 ? <Empty>No collection recorded in {monthLabel(month)}.</Empty> : (
          <table className="w-full text-left text-sm">
            <thead className="register-head"><tr><th className="px-3">Date and time</th><th className="px-3">Manifest</th><th className="px-3">Vehicle, staff</th>
              {bmwCategories.map((c) => <th key={c.key} className="px-3 text-right"><span className="inline-flex items-center gap-1.5"><Dot colour={c.key} />{c.label}</span></th>)}
              <th className="px-3 text-right">Total</th><th className="px-3" /></tr></thead>
            <tbody className="divide-y divide-rule">
              {list.map((h) => (
                <tr key={h.id} className="align-top">
                  <td className="px-3 py-1.5 whitespace-nowrap">{formatShortDateTime(h.handedOverAt)}</td>
                  <td className="px-3 py-1.5">{h.manifestNumber}{h.amendmentCount > 0 && <span className="block text-xs text-slate-500">corrected {h.amendmentCount}×</span>}</td>
                  <td className="px-3 py-1.5">{h.vehicleNumber}<span className="block text-xs text-slate-500">{h.operatorName}; received by {h.receivedBy}</span>
                    {correcting === h.id && <CorrectHandover h={h} onDone={(msg) => { setCorrecting(null); if (msg) { setNotice(msg); load(); } }} />}</td>
                  <td className="px-3 py-1.5 text-right tabular-nums">{kg(h.yellowKg)}<span className="block text-xs text-slate-500">{h.yellowBags} bags</span></td>
                  <td className="px-3 py-1.5 text-right tabular-nums">{kg(h.redKg)}<span className="block text-xs text-slate-500">{h.redBags} bags</span></td>
                  <td className="px-3 py-1.5 text-right tabular-nums">{kg(h.whiteKg)}<span className="block text-xs text-slate-500">{h.whiteBags} cont.</span></td>
                  <td className="px-3 py-1.5 text-right tabular-nums">{kg(h.blueKg)}<span className="block text-xs text-slate-500">{h.blueBags} boxes</span></td>
                  <td className="px-3 py-1.5 text-right font-medium tabular-nums">{kg(h.totalKg)} kg</td>
                  <td className="px-3 py-1.5 text-right">{correcting !== h.id && <button className="text-xs text-brand-600 hover:underline" onClick={() => setCorrecting(h.id)}>Correct</button>}</td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
      </div>
    </div>
  );
}

function CorrectHandover({ h, onDone }: { h: BmwHandover; onDone: (msg: string | null) => void }) {
  const [f, setF] = useState<Record<string, string>>(handoverForm(h));
  const [error, setError] = useState<string | null>(null);
  async function submit(e: FormEvent) {
    e.preventDefault();
    setError(null);
    try {
      await api<BmwHandover>(`/bmw/handovers/${h.id}`, { method: "PUT", body: JSON.stringify({ ...handoverBody(f), correctionReason: f.reason }) });
      onDone(`Handover ${h.manifestNumber} corrected. The earlier version is kept.`);
    } catch (err) { setError(errorText(err, "Could not correct the handover")); }
  }
  return (
    <form onSubmit={submit} className="mt-2 space-y-3 rounded-md border border-rule bg-paper/60 p-3 text-ink">
      <ErrorBanner message={error} />
      <HandoverFields f={f} set={(k, v) => setF({ ...f, [k]: v })} />
      <Field label="Reason for the correction"><input className="input" required maxLength={500} value={f.reason} onChange={(e) => setF({ ...f, reason: e.target.value })} /></Field>
      <div className="flex gap-2"><button className="btn-primary">Save correction</button><button type="button" className="btn-secondary" onClick={() => onDone(null)}>Cancel</button></div>
    </form>
  );
}

// ------------------------------------------------------------------ reports

function KgRow({ label, v, strong }: { label: string; v: BmwKg; strong?: boolean }) {
  return (
    <tr className={strong ? "font-semibold" : ""}>
      <td className="px-3 py-1.5">{label}</td>
      <td className="px-3 py-1.5 text-right tabular-nums">{kg(v.yellow)}</td><td className="px-3 py-1.5 text-right tabular-nums">{kg(v.red)}</td>
      <td className="px-3 py-1.5 text-right tabular-nums">{kg(v.white)}</td><td className="px-3 py-1.5 text-right tabular-nums">{kg(v.blue)}</td>
      <td className="px-3 py-1.5 text-right tabular-nums">{kg(v.total)}</td>
    </tr>
  );
}

function KgHead({ first }: { first: string }) {
  return (
    <thead className="register-head"><tr><th className="px-3">{first}</th>
      {bmwCategories.map((c) => <th key={c.key} className="px-3 text-right"><span className="inline-flex items-center gap-1.5"><Dot colour={c.key} />{c.label}</span></th>)}
      <th className="px-3 text-right">Total kg</th></tr></thead>
  );
}

function MonthlyTab() {
  const [month, setMonth] = useState(thisMonth());
  const [s, setS] = useState<BmwMonth | null>(null);
  useEffect(() => { setS(null); api<BmwMonth>(`/bmw/monthly?month=${month}`).then(setS).catch(() => undefined); }, [month]);
  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-end gap-3">
        <Field label="Month"><input type="month" className="input w-44" value={month} max={thisMonth()} onChange={(e) => e.target.value && setMonth(e.target.value)} /></Field>
        <Link href={`/print/bmw-monthly?month=${month}`} className="btn-secondary"><Printer className="h-4 w-4" aria-hidden />Print summary</Link>
        <a className="btn-secondary" href={`/api/bmw/monthly.csv?month=${month}`} download><Download className="h-4 w-4" aria-hidden />Download CSV</a>
      </div>
      {!s ? <Loading /> : (
        <>
          <StatStrip items={[
            { label: "Generated", value: `${kg(s.generated.total)} kg`, hint: `${s.daysRecorded} days recorded, ${kg(s.averagePerDay.total)} kg a day` },
            { label: "Handed over to CBWTF", value: `${kg(s.handedOver.total)} kg`, hint: `${s.handovers} collections, ${s.bagsHandedOver.total} bags and containers` },
            { label: "Days not recorded", value: s.daysMissing, hint: s.daysMissing ? "Weigh and enter every day" : "Every day recorded" },
            { label: "Waiting for collection", value: `${kg(s.waitingKg)} kg`, hint: "Weighed so far, less all collections" },
          ]} />
          <div className="card overflow-x-auto p-0">
            <table className="w-full text-left text-sm">
              <KgHead first={monthLabel(s.month)} />
              <tbody className="divide-y divide-rule"><KgRow label="Generated" v={s.generated} strong /><KgRow label="Handed over to CBWTF" v={s.handedOver} /></tbody>
            </table>
          </div>
          <div className="card overflow-x-auto p-0">
            <table className="w-full text-left text-sm">
              <KgHead first="Day" />
              <tbody className="divide-y divide-rule">
                {s.days.map((d) => (
                  <tr key={d.date} className={d.recorded ? "" : "bg-red-50"}>
                    <td className="px-3 py-1.5 whitespace-nowrap">{formatDate(d.date)}{d.manifests.length > 0 && <span className="ml-2 text-xs text-slate-500">collected: {d.manifests.join(", ")} ({kg(d.handedOver.total)} kg)</span>}</td>
                    {d.recorded ? <>
                      <td className="px-3 py-1.5 text-right tabular-nums">{kg(d.generated.yellow)}</td><td className="px-3 py-1.5 text-right tabular-nums">{kg(d.generated.red)}</td>
                      <td className="px-3 py-1.5 text-right tabular-nums">{kg(d.generated.white)}</td><td className="px-3 py-1.5 text-right tabular-nums">{kg(d.generated.blue)}</td>
                      <td className="px-3 py-1.5 text-right font-medium tabular-nums">{kg(d.generated.total)}</td>
                    </> : <td colSpan={5} className="px-3 py-1.5 text-right text-xs font-medium text-red-700">Not recorded</td>}
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </>
      )}
    </div>
  );
}

function AnnualTab() {
  const thisYear = Number(todayIST().slice(0, 4));
  const [year, setYear] = useState(thisYear);
  const [y, setY] = useState<BmwYear | null>(null);
  useEffect(() => { setY(null); api<BmwYear>(`/bmw/annual?year=${year}`).then(setY).catch(() => undefined); }, [year]);
  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-end gap-3">
        <Field label="Calendar year"><select className="input w-32" value={year} onChange={(e) => setYear(Number(e.target.value))}>
          {[thisYear, thisYear - 1, thisYear - 2].map((v) => <option key={v} value={v}>{v}</option>)}</select></Field>
        <Link href={`/print/bmw-annual?year=${year}`} className="btn-secondary"><Printer className="h-4 w-4" aria-hidden />Print annual figures</Link>
        <a className="btn-secondary" href={`/api/bmw/annual.csv?year=${year}`} download><Download className="h-4 w-4" aria-hidden />Download CSV</a>
        <p className="ml-auto max-w-md text-xs text-slate-500">The annual report (Form IV) covers January to December and goes to the State Pollution Control Board by 30 June of the next year.</p>
      </div>
      {!y ? <Loading /> : (
        <>
          <div className="card overflow-x-auto p-0">
            <table className="w-full text-left text-sm">
              <KgHead first={`Quantity of waste, ${y.year}`} />
              <tbody className="divide-y divide-rule">
                <KgRow label="Generated in the year (kg per annum)" v={y.generated} strong />
                <KgRow label={`Monthly average (over ${y.monthsCounted} months with records)`} v={y.monthlyAverage} />
                <KgRow label={`Daily average (${y.daysRecorded} days recorded)`} v={y.dailyAverage} />
                <KgRow label="Handed over to the CBWTF" v={y.handedOver} />
              </tbody>
            </table>
          </div>
          <div className="card overflow-x-auto p-0">
            <table className="w-full text-left text-sm">
              <KgHead first="Month" />
              <tbody className="divide-y divide-rule">
                {y.months.map((m) => <KgRow key={m.month} label={`${monthLabel(m.month)}${m.daysRecorded ? `, ${m.daysRecorded} days, ${m.handovers} collections` : ", no records"}`} v={m.generated} />)}
              </tbody>
            </table>
          </div>
        </>
      )}
    </div>
  );
}

function SettingsTab({ settings, onSaved }: { settings: BmwSettings | null; onSaved: (s: BmwSettings) => void }) {
  const [f, setF] = useState({ authorisationNumber: settings?.authorisationNumber ?? "", authorisationValidUntil: settings?.authorisationValidUntil ?? "",
    cbwtfName: settings?.cbwtfName ?? "", cbwtfAddress: settings?.cbwtfAddress ?? "" });
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  async function submit(e: FormEvent) {
    e.preventDefault();
    setError(null); setNotice(null);
    try {
      const s = await api<BmwSettings>("/bmw/settings", { method: "PUT", body: JSON.stringify({ ...f, authorisationValidUntil: f.authorisationValidUntil || null }) });
      onSaved(s); setNotice("Saved. Printed summaries and the annual report use these details.");
    } catch (err) { setError(errorText(err, "Could not save")); }
  }
  return (
    <form onSubmit={submit} className="card grid max-w-3xl gap-3 sm:grid-cols-2">
      <div className="sm:col-span-2"><ErrorBanner message={error} /><SuccessBanner message={notice} /></div>
      <Field label="BMW authorisation number" hint="From the Maharashtra Pollution Control Board"><input className="input" maxLength={60} value={f.authorisationNumber} onChange={(e) => setF({ ...f, authorisationNumber: e.target.value })} /></Field>
      <Field label="Valid until"><input type="date" className="input" value={f.authorisationValidUntil} onChange={(e) => setF({ ...f, authorisationValidUntil: e.target.value })} /></Field>
      <Field label="Common treatment facility (CBWTF)"><input className="input" maxLength={150} value={f.cbwtfName} onChange={(e) => setF({ ...f, cbwtfName: e.target.value })} /></Field>
      <Field label="CBWTF address"><input className="input" maxLength={300} value={f.cbwtfAddress} onChange={(e) => setF({ ...f, cbwtfAddress: e.target.value })} /></Field>
      {settings?.updatedByName && <p className="text-xs text-slate-500 sm:col-span-2">Last changed by {settings.updatedByName}{settings.updatedAt ? `, ${formatDateTime(settings.updatedAt)}` : ""}.</p>}
      <div className="sm:col-span-2"><button className="btn-primary">Save details</button></div>
    </form>
  );
}
