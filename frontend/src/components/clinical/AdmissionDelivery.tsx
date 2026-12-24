"use client";

import { Baby, FileText, Plus, Trash2, UserPlus } from "lucide-react";
import Link from "next/link";
import { FormEvent, useCallback, useEffect, useState } from "react";
import { Badge, Empty, ErrorBanner, Field, Loading, SuccessBanner } from "@/components/ui";
import { api } from "@/lib/api";
import {
  deliveryModeLabel, istToInstant, kg, labourOnsetLabel, messageOf, nowLocalInput, perineumLabel, resuscitationLabel, sexLabel,
} from "@/lib/clinical";
import { formatDate, formatDateTime } from "@/lib/format";
import { useSession } from "@/lib/session";
import type { Delivery, Doctor, PregnancySummary, SurgerySummary } from "@/lib/types";

const RELIGIONS = ["Hindu", "Muslim", "Buddhist", "Christian", "Sikh", "Jain", "Other"];
const EDUCATION = ["Illiterate", "Primary", "Secondary", "Higher secondary", "Graduate", "Postgraduate"];

type BabyForm = { sex: string; weightGrams: string; apgar1: string; apgar5: string; birthStatus: string; resuscitation: string; notes: string };
const newBaby = (): BabyForm => ({ sex: "", weightGrams: "", apgar1: "", apgar5: "", birthStatus: "LIVE", resuscitation: "NONE", notes: "" });

/** The admission page's Delivery tab: the labour and delivery record, the babies, and their registration. */
export function AdmissionDelivery({ admissionId, patientId, open }: { admissionId: string; patientId: string; open: boolean }) {
  const me = useSession();
  const [list, setList] = useState<Delivery[] | null>(null);
  const [editing, setEditing] = useState<Delivery | "new" | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const load = useCallback(() => {
    api<Delivery[]>(`/maternity/deliveries?admissionId=${admissionId}`).then(setList).catch(() => setList([]));
  }, [admissionId]);
  useEffect(load, [load]);

  async function register(newbornId: string) {
    setError(null);
    try {
      const d = await api<Delivery>(`/maternity/newborns/${newbornId}/register`, { method: "POST" });
      const b = d.babies.find((x) => x.id === newbornId);
      setNotice(`Baby registered as a patient with UHID ${b?.babyUhid}.`);
      load();
    } catch (err) { setError(messageOf(err, "Could not register the baby")); }
  }

  if (list === null) return <Loading />;
  return (
    <div className="space-y-5">
      <SuccessBanner message={notice} />
      <ErrorBanner message={error} />
      {editing && <DeliveryForm admissionId={admissionId} patientId={patientId} existing={editing === "new" ? null : editing}
                                onSaved={(msg) => { setEditing(null); setNotice(msg); load(); }} onCancel={() => setEditing(null)} />}
      {!editing && list.length === 0 && (
        <div className="card">
          <Empty>No delivery recorded during this stay.</Empty>
          {open && <div className="flex justify-center pb-2"><button className="btn-primary" onClick={() => setEditing("new")}><Baby className="h-4 w-4" aria-hidden />Record delivery</button></div>}
        </div>
      )}
      {!editing && list.map((d) => (
        <section key={d.id} className="card space-y-4">
          <div className="flex flex-wrap items-start justify-between gap-2">
            <div>
              <h3 className="font-semibold">{deliveryModeLabel[d.mode]} delivery · {formatDateTime(d.deliveredAt)}</h3>
              <p className="text-sm text-slate-500">
                {d.gaWeeks ? `${d.gaWeeks} weeks · ` : ""}Labour {labourOnsetLabel[d.labourOnset].toLowerCase()}{d.labourOnsetAt ? ` from ${formatDateTime(d.labourOnsetAt)}` : ""}
                {" · "}conducted by {d.attendantName}
              </p>
            </div>
            <div className="flex items-center gap-2">
              {d.pph && <Badge value="UNPAID" label="Postpartum haemorrhage" />}
              {d.amendmentCount > 0 && <span className="text-xs text-slate-500">Corrected {d.amendmentCount}×</span>}
              <button className="text-sm text-brand-600 hover:underline" onClick={() => setEditing(d)}>Correct</button>
            </div>
          </div>
          <dl className="grid gap-3 text-sm sm:grid-cols-3">
            {d.lscsIndication && <Item label="Indication for LSCS" value={d.lscsIndication} />}
            {d.surgeryNumber && <div><dt className="text-[13px] text-slate-500">Theatre record</dt><dd><Link className="text-brand-600 hover:underline" href={`/ot/${d.surgeryId}`}>{d.surgeryNumber}</Link></dd></div>}
            <Item label="Perineum" value={d.perineum ? perineumLabel[d.perineum] : null} />
            <Item label="Placenta" value={d.placenta} />
            <Item label="Blood loss" value={d.bloodLossMl === null ? null : `${d.bloodLossMl} ml`} />
            <Item label="Mother's condition" value={d.motherCondition} />
            <Item label="Complications" value={d.complications ?? "None"} />
            <Item label="Father's name" value={d.fatherName} />
          </dl>
          <div className="divide-y divide-rule rounded-md border border-rule">
            {d.babies.map((b) => (
              <div key={b.id} className="flex flex-wrap items-center gap-3 px-4 py-3 text-sm">
                <Baby className="h-4 w-4 text-slate-400" aria-hidden />
                <div className="min-w-0 flex-1">
                  <p className="font-medium">{d.babies.length > 1 ? `Baby ${String.fromCharCode(64 + b.birthOrder)}: ` : ""}{sexLabel[b.sex]}, {kg(b.weightGrams)}
                    {b.birthStatus === "STILLBIRTH" && <span className="ml-2 text-red-700">Stillbirth</span>}</p>
                  <p className="text-xs text-slate-500">
                    {b.registerNumber}{b.birthStatus === "LIVE" ? ` · APGAR ${b.apgar1} at 1 min, ${b.apgar5} at 5 min` : ""} · resuscitation: {resuscitationLabel[b.resuscitation].toLowerCase()}
                    {b.notes ? ` · ${b.notes}` : ""}
                  </p>
                </div>
                {b.babyUhid
                  ? me.role === "NURSE" ? <span className="text-sm">UHID {b.babyUhid}</span>
                    : <Link href={`/patients/${b.babyPatientId}`} className="text-sm text-brand-600 hover:underline">UHID {b.babyUhid}</Link>
                  : b.birthStatus === "LIVE" && <button className="btn-secondary" onClick={() => register(b.id)}><UserPlus className="h-4 w-4" aria-hidden />Give baby a UHID</button>}
                <Link href={`/print/birth-report/${b.id}`} className="btn-secondary"><FileText className="h-4 w-4" aria-hidden />Birth report</Link>
              </div>
            ))}
          </div>
          <p className="text-xs text-slate-500">Recorded by {d.recordedByName} on {formatDateTime(d.createdAt)}.{me.role === "NURSE" ? " Corrections need a reason; the earlier version is kept." : ""}</p>
        </section>
      ))}
    </div>
  );
}

function Item({ label, value }: { label: string; value: string | null | undefined }) {
  return <div><dt className="text-[13px] text-slate-500">{label}</dt><dd>{value || "—"}</dd></div>;
}

function toLocal(instant: string | null): string {
  if (!instant) return "";
  const parts = new Intl.DateTimeFormat("en-CA", { timeZone: "Asia/Kolkata", year: "numeric", month: "2-digit", day: "2-digit", hour: "2-digit", minute: "2-digit", hour12: false })
    .formatToParts(new Date(instant));
  const g = (t: string) => parts.find((p) => p.type === t)?.value ?? "00";
  return `${g("year")}-${g("month")}-${g("day")}T${g("hour") === "24" ? "00" : g("hour")}:${g("minute")}`;
}

function DeliveryForm({ admissionId, patientId, existing, onSaved, onCancel }: {
  admissionId: string; patientId: string; existing: Delivery | null; onSaved: (msg: string) => void; onCancel: () => void;
}) {
  const e = existing;
  const [doctors, setDoctors] = useState<Doctor[]>([]);
  const [surgeries, setSurgeries] = useState<SurgerySummary[]>([]);
  const [pregnancy, setPregnancy] = useState<PregnancySummary | null>(null);
  const [f, setF] = useState({
    labourOnset: e?.labourOnset ?? "SPONTANEOUS", labourOnsetAt: toLocal(e?.labourOnsetAt ?? null), deliveredAt: e ? toLocal(e.deliveredAt) : nowLocalInput(),
    mode: e?.mode ?? "NORMAL", lscsIndication: e?.lscsIndication ?? "", surgeryId: e?.surgeryId ?? "", perineum: e?.perineum ?? "INTACT",
    placenta: e?.placenta ?? "Complete, delivered by controlled cord traction", bloodLossMl: e?.bloodLossMl === null || e?.bloodLossMl === undefined ? "" : String(e.bloodLossMl),
    complications: e?.complications ?? "", motherCondition: e?.motherCondition ?? "Stable", attendantDoctorId: e?.attendantDoctorId ?? "",
    attendantName: e && !e.attendantDoctorId ? e.attendantName : "", fatherName: e?.fatherName ?? "", permanentAddress: e?.permanentAddress ?? "",
    religion: e?.religion ?? "", fatherEducation: e?.fatherEducation ?? "", motherEducation: e?.motherEducation ?? "",
    fatherOccupation: e?.fatherOccupation ?? "", motherOccupation: e?.motherOccupation ?? "",
    motherAgeAtMarriage: e?.motherAgeAtMarriage ? String(e.motherAgeAtMarriage) : "", informantName: e?.informantName ?? "", correctionReason: "",
  });
  const [babies, setBabies] = useState<BabyForm[]>(e ? e.babies.map((b) => ({
    sex: b.sex, weightGrams: String(b.weightGrams), apgar1: b.apgar1 === null ? "" : String(b.apgar1), apgar5: b.apgar5 === null ? "" : String(b.apgar5),
    birthStatus: b.birthStatus, resuscitation: b.resuscitation, notes: b.notes ?? "",
  })) : [newBaby()]);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const set = (k: keyof typeof f, v: string) => setF((x) => ({ ...x, [k]: v }));
  const setBaby = (i: number, k: keyof BabyForm, v: string) => setBabies((list) => list.map((b, j) => (j === i ? { ...b, [k]: v } : b)));

  useEffect(() => {
    api<Doctor[]>("/doctors").then((d) => setDoctors(d.filter((x) => x.active))).catch(() => undefined);
    api<SurgerySummary[]>(`/ot/surgeries?admissionId=${admissionId}`).then((s) => setSurgeries(s.filter((x) => x.status !== "CANCELLED"))).catch(() => undefined);
    api<PregnancySummary[]>(`/maternity/pregnancies?patientId=${patientId}`).then((p) => setPregnancy(p.find((x) => x.status === "ONGOING") ?? null)).catch(() => undefined);
  }, [admissionId, patientId]);

  async function submit(ev: FormEvent) {
    ev.preventDefault();
    setBusy(true); setError(null);
    const num = (x: string) => (x.trim() === "" ? null : Number(x));
    const body = {
      admissionId, labourOnset: f.labourOnset, labourOnsetAt: f.labourOnset !== "NO_LABOUR" && f.labourOnsetAt ? istToInstant(f.labourOnsetAt) : null,
      deliveredAt: istToInstant(f.deliveredAt), mode: f.mode, lscsIndication: f.mode === "LSCS" ? f.lscsIndication || null : null,
      surgeryId: f.mode === "LSCS" && f.surgeryId ? f.surgeryId : null, perineum: f.mode === "LSCS" ? "NOT_APPLICABLE" : f.perineum,
      placenta: f.placenta || null, bloodLossMl: num(f.bloodLossMl), complications: f.complications || null, motherCondition: f.motherCondition || null,
      attendantDoctorId: f.attendantDoctorId || null, attendantName: f.attendantDoctorId ? null : f.attendantName || null,
      attendantType: f.attendantDoctorId ? "DOCTOR" : "NURSE_MIDWIFE", fatherName: f.fatherName || null, permanentAddress: f.permanentAddress || null,
      religion: f.religion || null, fatherEducation: f.fatherEducation || null, motherEducation: f.motherEducation || null,
      fatherOccupation: f.fatherOccupation || null, motherOccupation: f.motherOccupation || null, motherAgeAtMarriage: num(f.motherAgeAtMarriage),
      informantName: f.informantName || null, correctionReason: e ? f.correctionReason : null,
      babies: babies.map((b) => ({
        sex: b.sex, weightGrams: num(b.weightGrams), apgar1: b.birthStatus === "STILLBIRTH" ? 0 : num(b.apgar1),
        apgar5: b.birthStatus === "STILLBIRTH" ? 0 : num(b.apgar5), birthStatus: b.birthStatus, resuscitation: b.resuscitation, notes: b.notes || null,
      })),
    };
    try {
      await api<Delivery>(e ? `/maternity/deliveries/${e.id}` : "/maternity/deliveries", { method: e ? "PUT" : "POST", body: JSON.stringify(body) });
      onSaved(e ? "Delivery record corrected. The earlier version is kept." : "Delivery recorded. The baby is in the birth register.");
    } catch (err) {
      setError(messageOf(err, "Could not save the delivery"));
      window.scrollTo({ top: 0, behavior: "smooth" });
    }
    setBusy(false);
  }

  return (
    <form onSubmit={submit} className="card space-y-5">
      <div className="flex flex-wrap items-baseline justify-between gap-2">
        <h3 className="font-semibold">{e ? "Correct the delivery record" : "Labour and delivery"}</h3>
        {pregnancy && <span className="text-sm text-slate-500">Antenatal record: {pregnancy.gaLabel} today, EDD {formatDate(pregnancy.edd)}</span>}
      </div>
      <ErrorBanner message={error} />
      <div className="grid gap-3 sm:grid-cols-3">
        <Field label="Labour"><select className="input" value={f.labourOnset} onChange={(x) => set("labourOnset", x.target.value)}>
          {Object.entries(labourOnsetLabel).map(([k, v]) => <option key={k} value={k}>{v}</option>)}</select></Field>
        <Field label="Labour started"><input type="datetime-local" className="input" disabled={f.labourOnset === "NO_LABOUR"} value={f.labourOnsetAt} onChange={(x) => set("labourOnsetAt", x.target.value)} /></Field>
        <Field label="Date and time of birth"><input type="datetime-local" className="input" required value={f.deliveredAt} onChange={(x) => set("deliveredAt", x.target.value)} /></Field>
        <Field label="Mode of delivery"><select className="input" value={f.mode} onChange={(x) => set("mode", x.target.value)}>
          {Object.entries(deliveryModeLabel).map(([k, v]) => <option key={k} value={k}>{v}</option>)}</select></Field>
        {f.mode === "LSCS" ? (
          <>
            <Field label="Indication for LSCS"><input className="input" required maxLength={300} value={f.lscsIndication} onChange={(x) => set("lscsIndication", x.target.value)} placeholder="For example: previous LSCS, foetal distress" /></Field>
            <Field label="Theatre record"><select className="input" value={f.surgeryId} onChange={(x) => set("surgeryId", x.target.value)}>
              <option value="">Not linked</option>{surgeries.map((s) => <option key={s.id} value={s.id}>{s.surgeryNumber} · {s.plannedProcedure}</option>)}</select></Field>
          </>
        ) : (
          <Field label="Perineum"><select className="input" value={f.perineum} onChange={(x) => set("perineum", x.target.value)}>
            {Object.entries(perineumLabel).filter(([k]) => k !== "NOT_APPLICABLE").map(([k, v]) => <option key={k} value={k}>{v}</option>)}</select></Field>
        )}
        <Field label="Placenta"><input className="input" maxLength={100} value={f.placenta} onChange={(x) => set("placenta", x.target.value)} /></Field>
        <Field label="Blood loss (ml)" hint={f.mode === "LSCS" ? "1000 ml or more is a PPH" : "500 ml or more is a PPH"}><input className="input" inputMode="numeric" value={f.bloodLossMl} onChange={(x) => set("bloodLossMl", x.target.value.replace(/\D/g, ""))} /></Field>
        <Field label="Mother's condition"><input className="input" maxLength={200} value={f.motherCondition} onChange={(x) => set("motherCondition", x.target.value)} /></Field>
        <Field label="Complications" className="sm:col-span-3"><input className="input" maxLength={1000} value={f.complications} onChange={(x) => set("complications", x.target.value)} placeholder="None" /></Field>
        <Field label="Delivery conducted by (doctor)"><select className="input" value={f.attendantDoctorId} onChange={(x) => set("attendantDoctorId", x.target.value)}>
          <option value="">A nurse or midwife</option>{doctors.map((d) => <option key={d.id} value={d.id}>{d.fullName}</option>)}</select></Field>
        {!f.attendantDoctorId && <Field label="Nurse or midwife's name"><input className="input" required maxLength={150} value={f.attendantName} onChange={(x) => set("attendantName", x.target.value)} /></Field>}
      </div>

      <div className="space-y-3">
        <p className="font-medium">Baby{babies.length > 1 ? "ies" : ""}</p>
        {babies.map((b, i) => (
          <div key={i} className="grid gap-3 rounded-md border border-rule p-3 sm:grid-cols-7">
            <Field label={babies.length > 1 ? `Baby ${String.fromCharCode(65 + i)}` : "Sex"}><select className="input" required value={b.sex} onChange={(x) => setBaby(i, "sex", x.target.value)}>
              <option value="">Choose…</option><option value="MALE">Boy</option><option value="FEMALE">Girl</option><option value="AMBIGUOUS">Ambiguous</option></select></Field>
            <Field label="Weight (g)"><input className="input" required inputMode="numeric" value={b.weightGrams} onChange={(x) => setBaby(i, "weightGrams", x.target.value.replace(/\D/g, ""))} placeholder="2900" /></Field>
            <Field label="Born"><select className="input" value={b.birthStatus} onChange={(x) => setBaby(i, "birthStatus", x.target.value)}><option value="LIVE">Alive</option><option value="STILLBIRTH">Stillbirth</option></select></Field>
            <Field label="APGAR 1 min"><input className="input" inputMode="numeric" disabled={b.birthStatus === "STILLBIRTH"} value={b.birthStatus === "STILLBIRTH" ? "0" : b.apgar1} onChange={(x) => setBaby(i, "apgar1", x.target.value.replace(/\D/g, ""))} /></Field>
            <Field label="APGAR 5 min"><input className="input" inputMode="numeric" disabled={b.birthStatus === "STILLBIRTH"} value={b.birthStatus === "STILLBIRTH" ? "0" : b.apgar5} onChange={(x) => setBaby(i, "apgar5", x.target.value.replace(/\D/g, ""))} /></Field>
            <Field label="Resuscitation"><select className="input" value={b.resuscitation} onChange={(x) => setBaby(i, "resuscitation", x.target.value)}>
              {Object.entries(resuscitationLabel).map(([k, v]) => <option key={k} value={k}>{v}</option>)}</select></Field>
            <div className="flex items-end gap-2">
              <Field label="Notes" className="flex-1"><input className="input" maxLength={500} value={b.notes} onChange={(x) => setBaby(i, "notes", x.target.value)} /></Field>
              {!e && babies.length > 1 && <button type="button" className="btn-secondary px-2.5" aria-label="Remove this baby" onClick={() => setBabies(babies.filter((_, j) => j !== i))}><Trash2 className="h-4 w-4" aria-hidden /></button>}
            </div>
          </div>
        ))}
        {!e && babies.length < 4 && <button type="button" className="btn-secondary" onClick={() => setBabies([...babies, newBaby()])}><Plus className="h-4 w-4" aria-hidden />Add another baby (twins)</button>}
      </div>

      <div className="space-y-3">
        <div>
          <p className="font-medium">For the birth report</p>
          <p className="text-xs text-slate-500">The civil registrar&apos;s birth report asks for these. Fill in what the family gives.</p>
        </div>
        <div className="grid gap-3 sm:grid-cols-3">
          <Field label="Father's full name"><input className="input" maxLength={150} value={f.fatherName} onChange={(x) => set("fatherName", x.target.value)} /></Field>
          <Field label="Permanent address" className="sm:col-span-2" hint="Leave empty if it is the mother's address on her record"><input className="input" maxLength={300} value={f.permanentAddress} onChange={(x) => set("permanentAddress", x.target.value)} /></Field>
          <Field label="Religion"><select className="input" value={f.religion} onChange={(x) => set("religion", x.target.value)}><option value="">—</option>{RELIGIONS.map((r) => <option key={r}>{r}</option>)}</select></Field>
          <Field label="Father's education"><select className="input" value={f.fatherEducation} onChange={(x) => set("fatherEducation", x.target.value)}><option value="">—</option>{EDUCATION.map((r) => <option key={r}>{r}</option>)}</select></Field>
          <Field label="Mother's education"><select className="input" value={f.motherEducation} onChange={(x) => set("motherEducation", x.target.value)}><option value="">—</option>{EDUCATION.map((r) => <option key={r}>{r}</option>)}</select></Field>
          <Field label="Father's occupation"><input className="input" maxLength={80} value={f.fatherOccupation} onChange={(x) => set("fatherOccupation", x.target.value)} /></Field>
          <Field label="Mother's occupation"><input className="input" maxLength={80} value={f.motherOccupation} onChange={(x) => set("motherOccupation", x.target.value)} /></Field>
          <Field label="Mother's age at marriage"><input className="input" inputMode="numeric" value={f.motherAgeAtMarriage} onChange={(x) => set("motherAgeAtMarriage", x.target.value.replace(/\D/g, ""))} /></Field>
          <Field label="Informant" className="sm:col-span-3"><input className="input" maxLength={150} value={f.informantName} onChange={(x) => set("informantName", x.target.value)} placeholder="Name and relation of the person giving the details" /></Field>
        </div>
      </div>
      {e && <Field label="Reason for the correction"><input className="input" required maxLength={500} value={f.correctionReason} onChange={(x) => set("correctionReason", x.target.value)} /></Field>}
      <div className="flex gap-2">
        <button className="btn-primary" disabled={busy}>{busy ? "Saving…" : e ? "Save correction" : "Save delivery record"}</button>
        <button type="button" className="btn-secondary" onClick={onCancel}>Cancel</button>
      </div>
    </form>
  );
}
