"use client";

import { Baby, Pencil, Plus, TriangleAlert } from "lucide-react";
import Link from "next/link";
import { useParams } from "next/navigation";
import { FormEvent, useCallback, useEffect, useState } from "react";
import { CartesianGrid, Line, LineChart, ReferenceLine, ResponsiveContainer, Tooltip, XAxis, YAxis } from "recharts";
import { PregnancyForm } from "@/components/clinical/PregnancyForm";
import { Badge, Empty, ErrorBanner, Field, Loading, PageHeader, SuccessBanner } from "@/components/ui";
import { api } from "@/lib/api";
import { CHART, gaDays, gaText, messageOf } from "@/lib/clinical";
import { formatDate, formatShortDateTime, todayIST } from "@/lib/format";
import { useSession } from "@/lib/session";
import type { AntenatalVisit, ClinicalAmendment, PregnancyDetail } from "@/lib/types";

const URINE = ["NIL", "TRACE", "1+", "2+", "3+", "4+"];
const urine = (u: string | null) => (u === null ? "—" : u === "NIL" ? "Nil" : u === "TRACE" ? "Trace" : u);

export default function PregnancyPage() {
  const { id } = useParams<{ id: string }>();
  const me = useSession();
  const [d, setD] = useState<PregnancyDetail | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [editing, setEditing] = useState(false);
  const [visitFor, setVisitFor] = useState<AntenatalVisit | "new" | null>(null);
  const [ending, setEnding] = useState(false);
  const [endReason, setEndReason] = useState("");

  const load = useCallback(() => {
    api<PregnancyDetail>(`/maternity/pregnancies/${id}`).then(setD).catch((err) => setError(messageOf(err, "Could not load the antenatal record")));
  }, [id]);
  useEffect(() => {
    load();
    if (typeof window !== "undefined" && window.location.search.includes("new=1")) setNotice("Pregnancy registered. Record the first antenatal visit.");
  }, [load]);

  if (!d) return error ? <ErrorBanner message={error} /> : <Loading />;
  const p = d.pregnancy;
  const ongoing = p.status === "ONGOING";

  async function endPregnancy() {
    try {
      setD(await api<PregnancyDetail>(`/maternity/pregnancies/${id}/end`, { method: "POST", body: JSON.stringify({ reason: endReason }) }));
      setEnding(false); setNotice("The pregnancy record is closed.");
    } catch (err) { setError(messageOf(err, "Could not close the record")); }
  }

  const chart = d.visits.map((v) => ({ ga: +(v.gaDays / 7).toFixed(1), sys: v.bpSystolic, dia: v.bpDiastolic, fh: v.fundalHeightCm, hb: v.haemoglobin === null ? null : Number(v.haemoglobin) }));

  return (
    <div>
      <PageHeader
        title={p.patientName}
        subtitle={<>{p.uhid} · {p.age} y · {p.obstetricScore} · antenatal record</>}
        actions={<>
          {ongoing && <button className="btn-secondary" onClick={() => setEditing((x) => !x)}><Pencil className="h-4 w-4" aria-hidden />Change booking details</button>}
          {ongoing && <button className="btn-primary" onClick={() => setVisitFor("new")}><Plus className="h-4 w-4" aria-hidden />Record visit</button>}
          <Link href="/maternity" className="btn-secondary">Antenatal register</Link>
        </>}
      />
      <SuccessBanner message={notice} />
      <ErrorBanner message={error} />
      {d.allergies && (
        <div className="mb-4 flex items-center gap-2 rounded-md border border-red-200 bg-red-50 px-4 py-2.5 text-sm text-red-800">
          <TriangleAlert className="h-4 w-4 shrink-0" aria-hidden /><span><span className="font-semibold">Allergies:</span> {d.allergies}</span>
        </div>
      )}
      {p.highRisk && (
        <div className="mb-5 rounded-md border border-red-200 bg-red-50 px-4 py-2.5 text-sm text-red-800">
          <p className="font-semibold">High-risk pregnancy</p>
          <ul className="mt-1 list-disc pl-5">{p.riskReasons.map((r) => <li key={r}>{r}</li>)}</ul>
        </div>
      )}
      {editing && <div className="card mb-5"><PregnancyForm existing={d} onSaved={(x) => { setD(x); setEditing(false); setNotice("Booking details saved."); }} onCancel={() => setEditing(false)} /></div>}

      <div className="mb-5 grid overflow-hidden rounded-lg border border-rule bg-white sm:grid-cols-4">
        <Fig label={ongoing ? "Weeks today" : "Status"} value={ongoing ? p.gaLabel : p.status === "DELIVERED" ? "Delivered" : "Closed"} />
        <Fig label={p.eddByUsg ? "EDD (by scan)" : "EDD (by LMP)"} value={formatDate(p.edd)} border />
        <Fig label="LMP" value={formatDate(p.lmp)} hint={p.eddByUsg ? `EDD by LMP ${formatDate(p.eddByLmp)}` : undefined} border />
        <Fig label="Blood group" value={d.bloodGroup ?? "—"} hint={p.doctorName ?? undefined} border />
      </div>
      {p.status === "DELIVERED" && p.deliveryId && (
        <p className="mb-5 flex items-center gap-2 rounded-md border border-emerald-200 bg-emerald-50 px-4 py-2.5 text-sm text-emerald-800">
          <Baby className="h-4 w-4" aria-hidden />Delivered. The labour and delivery record is on the admission.
        </p>
      )}
      {p.status === "ENDED" && <p className="mb-5 rounded-md border border-rule bg-white px-4 py-2.5 text-sm">Closed: {d.endReason}</p>}

      {visitFor && <VisitForm d={d} visit={visitFor === "new" ? null : visitFor} onDone={(x, msg) => { setD(x); setVisitFor(null); setNotice(msg); }} onCancel={() => setVisitFor(null)} />}

      {chart.length > 1 && (
        <div className="mb-5 grid gap-4 md:grid-cols-2">
          <Chart title="Blood pressure (mmHg) by week" data={chart} lines={[["sys", "Upper"], ["dia", "Lower"]]} domain={[50, 180]} refs={[140, 90]} />
          <Chart title="Fundal height (cm) by week" data={chart} lines={[["fh", "Fundal height"]]} domain={[10, 42]} diagonal />
        </div>
      )}

      <div className="card overflow-x-auto p-0">
        <h2 className="border-b border-rule px-5 py-3 font-semibold">Antenatal visits</h2>
        {d.visits.length === 0 ? <Empty>No visits recorded yet.</Empty> : (
          <table className="w-full text-left text-sm">
            <thead className="register-head">
              <tr><th className="px-3">Date</th><th className="px-3">Weeks</th><th className="px-3 text-right">Weight</th><th className="px-3 text-right">BP</th>
                <th className="px-3 text-right">Fundal ht</th><th className="px-3 text-right">FHR</th><th className="px-3 text-right">Hb</th><th className="px-3">Urine alb / sugar</th>
                <th className="px-3">Notes</th><th className="px-3">Next</th><th className="px-3" /></tr>
            </thead>
            <tbody className="divide-y divide-rule">
              {[...d.visits].reverse().map((v) => {
                const has = (c: string) => v.flags.some((f) => f.code.startsWith(c));
                const bad = "font-semibold text-red-700";
                return (
                  <tr key={v.id} className="align-top">
                    <td className="px-3 py-2 tabular-nums">{formatDate(v.visitDate)}</td>
                    <td className="px-3 py-2 whitespace-nowrap">{v.gaLabel}</td>
                    <td className="px-3 py-2 text-right tabular-nums">{v.weightKg ?? "—"}</td>
                    <td className={`px-3 py-2 text-right tabular-nums ${has("BP") || has("PRE") ? bad : ""}`}>{v.bpSystolic ? `${v.bpSystolic}/${v.bpDiastolic}` : "—"}</td>
                    <td className={`px-3 py-2 text-right tabular-nums ${has("FUNDAL") ? bad : ""}`}>{v.fundalHeightCm ?? "—"}</td>
                    <td className={`px-3 py-2 text-right tabular-nums ${has("FHR") ? bad : ""}`}>{v.fetalHeartRate ?? "—"}</td>
                    <td className={`px-3 py-2 text-right tabular-nums ${has("ANAEMIA") ? bad : ""}`}>{v.haemoglobin ?? "—"}</td>
                    <td className={`px-3 py-2 ${has("PROTEIN") || has("GLYCO") || has("PRE") ? bad : ""}`}>{urine(v.urineAlbumin)} / {urine(v.urineSugar)}</td>
                    <td className="max-w-xs px-3 py-2">
                      {v.flags.length > 0 && <ul className="mb-1 space-y-0.5">{v.flags.map((f) => <li key={f.code} className={`text-xs ${f.severe ? "font-semibold text-red-700" : "text-red-700"}`}>{f.label}</li>)}</ul>}
                      <span className="text-slate-600">{v.notes}</span>
                      {v.amendmentCount > 0 && <span className="block text-xs text-slate-500">Corrected {v.amendmentCount}×</span>}
                    </td>
                    <td className="px-3 py-2 tabular-nums">{v.nextVisitDate ? formatDate(v.nextVisitDate) : "—"}</td>
                    <td className="px-3 py-2">{ongoing && <button className="text-xs text-brand-600 hover:underline" onClick={() => setVisitFor(v)}>Correct</button>}</td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        )}
      </div>
      <History id={id} />
      {ongoing && me.role === "DOCTOR" && (
        <div className="mt-6">
          {!ending ? <button className="text-sm text-slate-500 hover:underline" onClick={() => setEnding(true)}>Close this record without a delivery here (miscarriage, care moved elsewhere)</button> : (
            <div className="card flex flex-wrap items-end gap-3">
              <Field label="Why is the record being closed?" className="min-w-80 flex-1"><input className="input" maxLength={300} value={endReason} onChange={(e) => setEndReason(e.target.value)} /></Field>
              <button className="btn-primary" disabled={!endReason.trim()} onClick={endPregnancy}>Close record</button>
              <button className="btn-secondary" onClick={() => setEnding(false)}>Keep open</button>
            </div>
          )}
        </div>
      )}
    </div>
  );
}

function Fig({ label, value, hint, border = false }: { label: string; value: string; hint?: string; border?: boolean }) {
  return (
    <div className={`px-5 py-4 ${border ? "border-t border-rule sm:border-l sm:border-t-0" : ""}`}>
      <p className="text-[13px] text-slate-500">{label}</p>
      <p className="mt-1 font-condensed text-2xl font-semibold leading-none">{value}</p>
      {hint && <p className="mt-1.5 text-xs text-slate-500">{hint}</p>}
    </div>
  );
}

function Chart({ title, data, lines, domain, refs = [], diagonal = false }: {
  title: string; data: object[]; lines: [string, string][]; domain: [number, number]; refs?: number[]; diagonal?: boolean;
}) {
  const colours = [CHART.line, CHART.second];
  return (
    <div className="card p-4">
      <p className="mb-2 text-sm font-medium">{title}</p>
      <div className="h-44">
        <ResponsiveContainer width="100%" height="100%">
          <LineChart data={data} margin={{ top: 4, right: 8, bottom: 0, left: -20 }}>
            <CartesianGrid vertical={false} stroke={CHART.grid} />
            <XAxis dataKey="ga" type="number" domain={["dataMin", "dataMax"]} tick={{ fontSize: 11, fill: CHART.tick }} tickLine={false} axisLine={false} unit=" wk" />
            <YAxis domain={domain} tick={{ fontSize: 11, fill: CHART.tick }} tickLine={false} axisLine={false} />
            <Tooltip contentStyle={{ fontSize: 12, borderColor: CHART.grid }} labelFormatter={(v) => `${v} weeks`} />
            {refs.map((r) => <ReferenceLine key={r} y={r} stroke={CHART.alert} strokeDasharray="4 4" />)}
            {diagonal && <Line dataKey="ga" name="Expected (cm = weeks)" stroke={CHART.second} strokeDasharray="4 4" dot={false} isAnimationActive={false} />}
            {lines.map(([k, name], i) => <Line key={k} dataKey={k} name={name} stroke={colours[i]} strokeWidth={2} dot={{ r: 3 }} connectNulls isAnimationActive={false} />)}
          </LineChart>
        </ResponsiveContainer>
      </div>
    </div>
  );
}

function History({ id }: { id: string }) {
  const [list, setList] = useState<ClinicalAmendment[] | null>(null);
  if (list === null) return <button className="mt-3 text-sm text-brand-600 hover:underline" onClick={() => api<ClinicalAmendment[]>(`/maternity/pregnancies/${id}/amendments`).then(setList).catch(() => setList([]))}>Show changes to the booking details</button>;
  return (
    <div className="card mt-3 text-sm">
      <p className="mb-2 font-medium">Changes to the booking details</p>
      {list.length === 0 ? <p className="text-slate-500">None.</p> : list.map((h) => (
        <div key={h.id} className="mb-2 rounded-md bg-paper px-3 py-2">
          <p>{formatShortDateTime(h.createdAt)} · {h.amendedByName} · <span className="text-slate-500">{h.reason}</span></p>
          <p className="mt-1 text-xs text-slate-500">Before: {Object.entries(h.previous).filter(([, v]) => v !== null).map(([k, v]) => `${k.replace(/_/g, " ")} ${String(v)}`).join(" · ")}</p>
        </div>
      ))}
    </div>
  );
}

function VisitForm({ d, visit, onDone, onCancel }: { d: PregnancyDetail; visit: AntenatalVisit | null; onDone: (x: PregnancyDetail, msg: string) => void; onCancel: () => void }) {
  const today = todayIST();
  const s = (x: number | null | undefined) => (x === null || x === undefined ? "" : String(x));
  const [f, setF] = useState({
    visitDate: visit?.visitDate ?? today, weightKg: s(visit?.weightKg), bpSystolic: s(visit?.bpSystolic), bpDiastolic: s(visit?.bpDiastolic),
    fundalHeightCm: s(visit?.fundalHeightCm), fetalHeartRate: s(visit?.fetalHeartRate), haemoglobin: s(visit?.haemoglobin),
    urineAlbumin: visit?.urineAlbumin ?? "NIL", urineSugar: visit?.urineSugar ?? "NIL", oedema: visit?.oedema ?? false,
    presentation: visit?.presentation ?? "", notes: visit?.notes ?? "", nextVisitDate: visit?.nextVisitDate ?? "", correctionReason: "",
  });
  const [error, setError] = useState<string | null>(null);
  const set = (k: keyof typeof f, v: string | boolean) => setF((x) => ({ ...x, [k]: v }));
  const ga = gaDays(d.pregnancy.lmp, d.pregnancy.eddByUsg, f.visitDate || today);
  const num = (x: string) => (x.trim() === "" ? null : Number(x));
  const sys = num(f.bpSystolic), dia = num(f.bpDiastolic), hb = num(f.haemoglobin);
  const warn = [
    (sys ?? 0) >= 140 || (dia ?? 0) >= 90 ? "BP is 140/90 or more" : null,
    hb !== null && hb < 10 ? "Hb is below 10" : null,
    num(f.fetalHeartRate) !== null && (num(f.fetalHeartRate)! < 110 || num(f.fetalHeartRate)! > 160) ? "Foetal heart rate outside 110–160" : null,
  ].filter(Boolean) as string[];

  async function submit(e: FormEvent) {
    e.preventDefault();
    setError(null);
    const body = {
      visitDate: f.visitDate, weightKg: num(f.weightKg), bpSystolic: sys, bpDiastolic: dia, fundalHeightCm: num(f.fundalHeightCm),
      fetalHeartRate: num(f.fetalHeartRate), haemoglobin: hb, urineAlbumin: f.urineAlbumin || null, urineSugar: f.urineSugar || null,
      oedema: f.oedema, presentation: f.presentation || null, notes: f.notes || null, nextVisitDate: f.nextVisitDate || null,
      correctionReason: visit ? f.correctionReason : null,
    };
    try {
      const r = await api<PregnancyDetail>(visit ? `/maternity/visits/${visit.id}` : `/maternity/pregnancies/${d.pregnancy.id}/visits`,
        { method: visit ? "PUT" : "POST", body: JSON.stringify(body) });
      onDone(r, visit ? "Visit corrected. The earlier values are kept." : "Visit recorded.");
    } catch (err) { setError(messageOf(err, "Could not save the visit")); }
  }

  return (
    <form onSubmit={submit} className="card mb-5 space-y-4 border-brand-100">
      <div className="flex flex-wrap items-baseline justify-between gap-2">
        <h2 className="font-semibold">{visit ? `Correct the visit of ${formatDate(visit.visitDate)}` : "Antenatal visit"}</h2>
        <span className="text-sm text-slate-500">{gaText(ga)} on this date</span>
      </div>
      <ErrorBanner message={error} />
      <div className="grid grid-cols-2 gap-3 sm:grid-cols-6">
        <Field label="Visit date"><input type="date" className="input" required max={today} value={f.visitDate} onChange={(e) => set("visitDate", e.target.value)} /></Field>
        <Field label="Weight (kg)"><input className="input" inputMode="decimal" value={f.weightKg} onChange={(e) => set("weightKg", e.target.value)} /></Field>
        <Field label="BP upper"><input className="input" inputMode="numeric" value={f.bpSystolic} onChange={(e) => set("bpSystolic", e.target.value.replace(/\D/g, ""))} /></Field>
        <Field label="BP lower"><input className="input" inputMode="numeric" value={f.bpDiastolic} onChange={(e) => set("bpDiastolic", e.target.value.replace(/\D/g, ""))} /></Field>
        <Field label="Fundal height (cm)"><input className="input" inputMode="numeric" value={f.fundalHeightCm} onChange={(e) => set("fundalHeightCm", e.target.value.replace(/\D/g, ""))} /></Field>
        <Field label="Foetal heart rate"><input className="input" inputMode="numeric" value={f.fetalHeartRate} onChange={(e) => set("fetalHeartRate", e.target.value.replace(/\D/g, ""))} /></Field>
        <Field label="Hb (g/dL)"><input className="input" inputMode="decimal" value={f.haemoglobin} onChange={(e) => set("haemoglobin", e.target.value)} /></Field>
        <Field label="Urine albumin"><select className="input" value={f.urineAlbumin} onChange={(e) => set("urineAlbumin", e.target.value)}>{URINE.map((u) => <option key={u} value={u}>{u === "NIL" ? "Nil" : u === "TRACE" ? "Trace" : u}</option>)}</select></Field>
        <Field label="Urine sugar"><select className="input" value={f.urineSugar} onChange={(e) => set("urineSugar", e.target.value)}>{URINE.map((u) => <option key={u} value={u}>{u === "NIL" ? "Nil" : u === "TRACE" ? "Trace" : u}</option>)}</select></Field>
        <Field label="Presentation"><select className="input" value={f.presentation} onChange={(e) => set("presentation", e.target.value)}>
          {["", "Cephalic", "Breech", "Transverse", "Not palpable yet"].map((x) => <option key={x} value={x}>{x || "—"}</option>)}</select></Field>
        <label className="flex items-center gap-2 self-end pb-2 text-sm"><input type="checkbox" checked={f.oedema} onChange={(e) => set("oedema", e.target.checked)} />Oedema</label>
        <Field label="Next visit"><input type="date" className="input" min={f.visitDate} value={f.nextVisitDate} onChange={(e) => set("nextVisitDate", e.target.value)} /></Field>
      </div>
      <Field label="Notes and advice"><textarea className="input min-h-16" maxLength={2000} value={f.notes} onChange={(e) => set("notes", e.target.value)} placeholder="Complaints, iron and calcium given, TT dose, scan advised…" /></Field>
      {warn.length > 0 && <p className="rounded-md border border-red-200 bg-red-50 px-3 py-2 text-sm text-red-800">{warn.join(" · ")}: this visit will be flagged high risk.</p>}
      {visit && <Field label="Reason for the correction"><input className="input" required maxLength={500} value={f.correctionReason} onChange={(e) => set("correctionReason", e.target.value)} /></Field>}
      <div className="flex gap-2">
        <button className="btn-primary">{visit ? "Save correction" : "Save visit"}</button>
        <button type="button" className="btn-secondary" onClick={onCancel}>Cancel</button>
      </div>
      {!visit && <Badge value="WAITING" label="Visits cannot be edited later, only corrected with a reason" />}
    </form>
  );
}
