"use client";

import { Printer, TriangleAlert } from "lucide-react";
import Link from "next/link";
import { useParams } from "next/navigation";
import { useCallback, useEffect, useState } from "react";
import { SexNotice } from "@/components/radiology/SexNotice";
import { Badge, ErrorBanner, Field, Loading, PageHeader, SuccessBanner } from "@/components/ui";
import { api, ApiError } from "@/lib/api";
import { formatDate, formatDateTime } from "@/lib/format";
import { doctorDeclaration, gaText, indicationsHelp, istLocalToIso, nowLocalIST, procedures, womanDeclaration } from "@/lib/radiology";
import { useSession } from "@/lib/session";
import type { FormF, FormFChild, PcpndtIndication } from "@/lib/types";

interface SectionA {
  patientName: string; patientAge: string; relativeRelation: "" | "HUSBAND" | "FATHER"; relativeName: string; address: string;
  phone: string; children: FormFChild[]; selfReferred: boolean; referringDoctorName: string; referringDoctorAddress: string;
  lmp: string; weeksOfPregnancy: string; daysOfPregnancy: string;
}
interface SectionB { indications: number[]; procedureDone: string; result: string; mtpAdvised: "" | "yes" | "no" }

const str = (v: number | string | null | undefined) => (v === null || v === undefined ? "" : String(v));
const num = (v: string) => (v.trim() === "" ? null : Number(v));

function toA(f: FormF): SectionA {
  return {
    patientName: str(f.patientName), patientAge: str(f.patientAge), relativeRelation: f.relativeRelation ?? "", relativeName: str(f.relativeName),
    address: str(f.address), phone: str(f.phone), children: f.children, selfReferred: f.selfReferred,
    referringDoctorName: str(f.referringDoctorName), referringDoctorAddress: str(f.referringDoctorAddress), lmp: str(f.lmp),
    weeksOfPregnancy: str(f.weeksOfPregnancy), daysOfPregnancy: str(f.daysOfPregnancy),
  };
}
function toB(f: FormF): SectionB {
  return { indications: f.indications, procedureDone: f.procedureDone ?? procedures[0], result: str(f.result), mtpAdvised: f.mtpAdvised === null ? "" : f.mtpAdvised ? "yes" : "no" };
}
function aBody(a: SectionA) {
  return {
    patientName: a.patientName, patientAge: num(a.patientAge), relativeRelation: a.relativeRelation || null, relativeName: a.relativeName,
    address: a.address, phone: a.phone, children: a.children, selfReferred: a.selfReferred, referringDoctorName: a.referringDoctorName,
    referringDoctorAddress: a.referringDoctorAddress, lmp: a.lmp || null, weeksOfPregnancy: num(a.weeksOfPregnancy), daysOfPregnancy: num(a.daysOfPregnancy),
  };
}
function bBody(b: SectionB) {
  return { indications: b.indications, procedureDone: b.procedureDone, result: b.result, mtpAdvised: b.mtpAdvised === "" ? null : b.mtpAdvised === "yes" };
}

/**
 * PC&PNDT Form F for one obstetric ultrasound: Section A and her declaration before the scan, Section B and the doctor's
 * declaration after it. A finished form is corrected only by amendment, with a reason.
 */
export default function FormFPage() {
  const { id } = useParams<{ id: string }>();
  const me = useSession();
  const [f, setF] = useState<FormF | null>(null);
  const [a, setA] = useState<SectionA | null>(null);
  const [b, setB] = useState<SectionB | null>(null);
  const [indications, setIndications] = useState<PcpndtIndication[]>([]);
  const [declaredAt, setDeclaredAt] = useState(nowLocalIST());
  const [witness, setWitness] = useState("");
  const [language, setLanguage] = useState<"mr" | "en">("mr");
  const [signedOnPaper, setSignedOnPaper] = useState(false);
  const [doctorTick, setDoctorTick] = useState(false);
  const [amending, setAmending] = useState(false);
  const [reason, setReason] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [fields, setFields] = useState<Record<string, string>>({});
  const [notice, setNotice] = useState<string | null>(null);

  const show = useCallback((data: FormF) => { setF(data); setA(toA(data)); setB(toB(data)); }, []);
  useEffect(() => {
    api<FormF>(`/radiology/form-f/${id}`).then(show).catch((err) => setError(err instanceof ApiError ? err.message : "Could not load Form F"));
    api<PcpndtIndication[]>("/radiology/form-f/indications").then(setIndications).catch(() => undefined);
  }, [id, show]);
  useEffect(() => { if (!witness && me.role !== "DOCTOR") setWitness(me.fullName); }, [me, witness]);

  async function send(path: string, method: string, body: unknown, done: string) {
    setBusy(true); setError(null); setNotice(null); setFields({});
    try {
      const data = await api<FormF>(path, { method, body: JSON.stringify(body) });
      show(data);
      setNotice(done);
      window.scrollTo({ top: 0, behavior: "smooth" });
      return true;
    } catch (err) {
      if (err instanceof ApiError) { setError(err.message); setFields(err.fields ?? {}); } else setError("Something went wrong");
      window.scrollTo({ top: 0, behavior: "smooth" });
      return false;
    } finally {
      setBusy(false);
    }
  }

  if (!f || !a || !b) return error ? <ErrorBanner message={error} /> : <Loading />;
  const finished = f.status === "FINISHED";
  const editA = f.canEditSectionA || amending;
  const editB = f.canEditSectionB || amending;
  const setAv = (k: keyof SectionA) => (e: React.ChangeEvent<HTMLInputElement | HTMLSelectElement | HTMLTextAreaElement>) => setA({ ...a, [k]: e.target.value });
  const sons = a.children.filter((c) => c.sex === "SON").length;

  return (
    <div className="max-w-5xl">
      <PageHeader title={`Form F ${f.serialNumber ?? ""}`.trim()}
        subtitle={<span className="inline-flex flex-wrap gap-x-4 gap-y-1">
          <span className="font-semibold text-ink">{f.patientName}</span><span>UHID {f.uhid}</span><span>{f.studyName}</span>
          {!f.serialNumber && <span>The serial number is given when her declaration is recorded.</span>}
        </span>}
        actions={<>
          <Badge value={finished ? "FINALIZED" : "DRAFT"} label={finished ? "Finished" : "Draft"} />
          <Link href={`/print/form-f/${f.id}`} className="btn-secondary"><Printer className="h-4 w-4" aria-hidden />{f.declarationSigned ? "Print Form F" : "Print for her signature"}</Link>
          {me.role !== "ADMIN" && <Link href={`/radiology/${f.orderId}`} className="btn-secondary">Back to the study</Link>}
        </>} />
      <SexNotice className="mb-4" />
      <SuccessBanner message={notice} />
      <ErrorBanner message={error} />
      {f.warnings.map((w) => (
        <p key={w} className="alert-strip mb-3"><TriangleAlert className="mt-0.5 h-4 w-4 shrink-0 text-red-700" aria-hidden /><span>{w}</span></p>
      ))}
      {!finished && (f.missingBeforeScan.length > 0 || (f.orderStatus !== "ORDERED" && f.missingBeforeFinish.length > 0)) && (
        <div className="notice-strip mb-4 block">
          <p className="font-semibold">{f.orderStatus === "ORDERED" ? "Needed before the scan" : "Needed to finish Form F"}</p>
          <ul className="mt-1 list-disc pl-5">
            {(f.orderStatus === "ORDERED" ? f.missingBeforeScan : [...f.missingBeforeScan, ...f.missingBeforeFinish]).map((m) => <li key={m}>{m}</li>)}
          </ul>
        </div>
      )}

      {/* ------------------------------------------------ Section A */}
      <section className="card mb-4 space-y-4">
        <div className="flex flex-wrap items-baseline justify-between gap-2">
          <h2 className="text-base font-semibold">Section A: her details</h2>
          {f.linkedToPregnancy && <span className="text-xs text-slate-500">LMP and weeks filled in from her antenatal record.</span>}
        </div>
        <p className="text-sm text-slate-600">{f.hospitalName}{f.hospitalAddress ? `, ${f.hospitalAddress}` : ""}. PC&amp;PNDT registration no.: <b>{f.pcpndtRegistrationNumber ?? "not entered"}</b></p>
        <fieldset disabled={!editA} className="space-y-4">
          <div className="grid gap-4 sm:grid-cols-[2fr_0.7fr_1fr]">
            <Field label="Name of the pregnant woman *" error={fields.patientName}><input className="input" maxLength={200} value={a.patientName} onChange={setAv("patientName")} /></Field>
            <Field label="Age (years) *" error={fields.patientAge}><input className="input" inputMode="numeric" value={a.patientAge} onChange={(e) => setA({ ...a, patientAge: e.target.value.replace(/\D/g, "") })} /></Field>
            <Field label="Phone *" error={fields.phone}><input className="input" inputMode="tel" maxLength={15} value={a.phone} onChange={setAv("phone")} /></Field>
          </div>
          <div className="grid gap-4 sm:grid-cols-[0.8fr_2fr]">
            <Field label="Husband's or father's name *">
              <select className="input" value={a.relativeRelation} onChange={setAv("relativeRelation")}>
                <option value="">Choose</option><option value="HUSBAND">Husband</option><option value="FATHER">Father</option>
              </select>
            </Field>
            <Field label="Name" hint={f.emergencyContactName ? `Emergency contact on her record: ${f.emergencyContactName}` : undefined} error={fields.relativeName}>
              <div className="flex gap-2">
                <input className="input" maxLength={200} value={a.relativeName} onChange={setAv("relativeName")} />
                {editA && !a.relativeName && f.emergencyContactName && /husband|पती/i.test(f.emergencyContactName) && (
                  <button type="button" className="btn-secondary shrink-0 py-1.5"
                          onClick={() => setA({ ...a, relativeRelation: "HUSBAND", relativeName: f.emergencyContactName!.replace(/\s*\(.*\)\s*$/, "") })}>Use this name</button>
                )}
              </div>
            </Field>
          </div>
          <Field label="Full postal address *" error={fields.address}><textarea className="input" rows={2} maxLength={400} value={a.address} onChange={setAv("address")} /></Field>

          <div>
            <p className="mb-1 text-sm font-medium text-ink">Living children, with the sex and age of each *</p>
            <p className="mb-2 text-xs text-slate-500">
              {f.livingSons === null ? "Not recorded yet: add each child, or save with none if she has no living children." : `Recorded: ${f.livingSons} son${f.livingSons === 1 ? "" : "s"}, ${f.livingDaughters} daughter${f.livingDaughters === 1 ? "" : "s"}.`}
              {f.pregnancyLiving !== null && ` Her antenatal record says ${f.pregnancyLiving} living.`}
            </p>
            {a.children.length > 0 && (
              <ul className="mb-2 space-y-1.5">
                {a.children.map((c, i) => (
                  <li key={i} className="flex flex-wrap items-center gap-2">
                    <select className="input w-36" value={c.sex} aria-label="Son or daughter"
                            onChange={(e) => setA({ ...a, children: a.children.map((x, j) => j === i ? { ...x, sex: e.target.value as FormFChild["sex"] } : x) })}>
                      <option value="SON">Son</option><option value="DAUGHTER">Daughter</option>
                    </select>
                    <input className="input w-20" inputMode="numeric" aria-label="Age in years" value={String(c.ageYears)}
                           onChange={(e) => setA({ ...a, children: a.children.map((x, j) => j === i ? { ...x, ageYears: Number(e.target.value.replace(/\D/g, "") || 0) } : x) })} />
                    <span className="text-sm text-slate-600">years</span>
                    <input className="input w-20" inputMode="numeric" aria-label="Months" value={c.ageMonths === null ? "" : String(c.ageMonths)}
                           onChange={(e) => { const v = e.target.value.replace(/\D/g, ""); setA({ ...a, children: a.children.map((x, j) => j === i ? { ...x, ageMonths: v === "" ? null : Math.min(11, Number(v)) } : x) }); }} />
                    <span className="text-sm text-slate-600">months</span>
                    {editA && <button type="button" className="px-2 text-slate-400 hover:text-red-600" aria-label="Remove child" onClick={() => setA({ ...a, children: a.children.filter((_, j) => j !== i) })}>✕</button>}
                  </li>
                ))}
              </ul>
            )}
            {editA && (
              <div className="flex gap-2">
                <button type="button" className="btn-secondary py-1.5" onClick={() => setA({ ...a, children: [...a.children, { sex: "SON", ageYears: 1, ageMonths: null }] })}>Add a son</button>
                <button type="button" className="btn-secondary py-1.5" onClick={() => setA({ ...a, children: [...a.children, { sex: "DAUGHTER", ageYears: 1, ageMonths: null }] })}>Add a daughter</button>
                <span className="self-center text-sm text-slate-600">{a.children.length === 0 ? "None" : `${sons} son${sons === 1 ? "" : "s"}, ${a.children.length - sons} daughter${a.children.length - sons === 1 ? "" : "s"}`}</span>
              </div>
            )}
          </div>

          <div>
            <p className="mb-1 text-sm font-medium text-ink">Referred by *</p>
            <div className="mb-2 flex flex-wrap gap-4 text-sm">
              <label className="flex items-center gap-2"><input type="radio" checked={!a.selfReferred} onChange={() => setA({ ...a, selfReferred: false })} />A doctor (keep the referral slip with this form)</label>
              <label className="flex items-center gap-2"><input type="radio" checked={a.selfReferred} onChange={() => setA({ ...a, selfReferred: true })} />Self-referral</label>
            </div>
            {!a.selfReferred && (
              <div className="grid gap-4 sm:grid-cols-2">
                <Field label="Referring doctor's full name"><input className="input" maxLength={200} value={a.referringDoctorName} onChange={setAv("referringDoctorName")} /></Field>
                <Field label="Referring doctor's full address"><input className="input" maxLength={300} value={a.referringDoctorAddress} onChange={setAv("referringDoctorAddress")} /></Field>
              </div>
            )}
          </div>

          <div className="grid gap-4 sm:grid-cols-3">
            <Field label="Last menstrual period *" error={fields.lmp}><input type="date" className="input" value={a.lmp} onChange={(e) => setA({ ...a, lmp: e.target.value, weeksOfPregnancy: "", daysOfPregnancy: "" })} /></Field>
            <Field label="Weeks of pregnancy *" hint="Worked out from the LMP when left empty." error={fields.weeksOfPregnancy}>
              <input className="input" inputMode="numeric" value={a.weeksOfPregnancy} onChange={(e) => setA({ ...a, weeksOfPregnancy: e.target.value.replace(/\D/g, "") })} />
            </Field>
            <Field label="and days" error={fields.daysOfPregnancy}><input className="input" inputMode="numeric" value={a.daysOfPregnancy} onChange={(e) => setA({ ...a, daysOfPregnancy: e.target.value.replace(/\D/g, "") })} /></Field>
          </div>
        </fieldset>
        {f.canEditSectionA && !amending && (
          <button className="btn-primary" disabled={busy} onClick={() => send(`/radiology/form-f/${f.id}/section-a`, "PUT", aBody(a), "Section A saved.")}>Save Section A</button>
        )}
      </section>

      {/* ------------------------------------------------ Her declaration */}
      <section className="card mb-4 space-y-3">
        <h2 className="text-base font-semibold">Declaration of the pregnant woman (before the scan)</h2>
        <blockquote className="border-l-4 border-rule pl-3 text-[15px]">
          <p>{womanDeclaration(a.patientName).en}</p>
          <p className="mt-1" lang="mr">{womanDeclaration(a.patientName).mr}</p>
          <p className="mt-1 text-xs text-slate-500">Marathi wording for the hospital to check against its printed Marathi Form F.</p>
        </blockquote>
        {f.declarationSigned ? (
          <p className="text-sm text-emerald-800">Signed on the printed form on {formatDateTime(f.declarationAt)}, read to her in {f.declarationLanguage === "mr" ? "Marathi" : "English"}, witnessed by {f.declarationWitness}. Recorded by {f.declarationRecordedByName}.</p>
        ) : f.canRecordConsent ? (
          <div className="space-y-3">
            <ol className="list-decimal space-y-0.5 pl-5 text-sm text-slate-700">
              <li>Complete and save Section A.</li>
              <li>Print Form F and read the declaration to her in the language she understands.</li>
              <li>She signs it, or puts her thumb impression with a witness who attests it.</li>
              <li>Record it here. The scan can start after that.</li>
            </ol>
            <div className="grid gap-4 sm:grid-cols-3">
              <Field label="Date and time she signed *"><input type="datetime-local" className="input" value={declaredAt} onChange={(e) => setDeclaredAt(e.target.value)} /></Field>
              <Field label="Witness *" hint="The staff member or relative who saw her sign."><input className="input" maxLength={200} value={witness} onChange={(e) => setWitness(e.target.value)} /></Field>
              <Field label="Read to her in">
                <select className="input" value={language} onChange={(e) => setLanguage(e.target.value as "mr" | "en")}><option value="mr">Marathi</option><option value="en">English</option></select>
              </Field>
            </div>
            <label className="flex items-start gap-2 text-sm"><input type="checkbox" className="mt-1" checked={signedOnPaper} onChange={(e) => setSignedOnPaper(e.target.checked)} />
              She has signed (or put her thumb impression on) the declaration on the printed Form F, which is kept with the hospital&apos;s records.</label>
            <button className="btn-primary" disabled={busy || !signedOnPaper || !witness.trim()}
                    onClick={() => send(`/radiology/form-f/${f.id}/declaration`, "POST", { signedOnPaper, declaredAt: istLocalToIso(declaredAt), witnessName: witness, language },
                      "Her declaration is recorded and Form F has its serial number. The scan can start.")}>Record her declaration</button>
          </div>
        ) : (
          <p className="text-sm text-slate-500">Not recorded.</p>
        )}
      </section>

      {/* ------------------------------------------------ Section B */}
      <section className="card mb-4 space-y-4">
        <h2 className="text-base font-semibold">Section B: the non-invasive procedure (after the scan)</h2>
        {f.orderStatus === "ORDERED" ? <p className="text-sm text-slate-500">Filled in by the doctor after the scan.</p> : (
          <>
            <dl className="grid gap-3 text-sm sm:grid-cols-3">
              <div><dt className="text-[13px] text-slate-500">Doctor performing</dt><dd>{f.performingDoctorName ?? "—"}</dd></div>
              <div><dt className="text-[13px] text-slate-500">Registration no.</dt><dd>{f.performingDoctorRegistration ?? <span className="text-red-700">not entered</span>}</dd></div>
              <div><dt className="text-[13px] text-slate-500">Declaration taken / scan done</dt><dd>{formatDate(f.declarationAt?.slice(0, 10) ?? null)} / {formatDate(f.performedOn)}</dd></div>
            </dl>
            <fieldset disabled={!editB} className="space-y-4">
              <div>
                <p className="mb-1 text-sm font-medium text-ink">Indications *</p>
                <p className="mb-2 text-xs text-slate-500">{indicationsHelp}</p>
                <ul className="grid gap-1 sm:grid-cols-2">
                  {indications.map((ind) => (
                    <li key={ind.code}>
                      <label className="flex items-start gap-2 text-sm">
                        <input type="checkbox" className="mt-1" checked={b.indications.includes(ind.code)}
                               onChange={(e) => setB({ ...b, indications: e.target.checked ? [...b.indications, ind.code].sort((x, y) => x - y) : b.indications.filter((c) => c !== ind.code) })} />
                        <span><span className="font-semibold tabular-nums">{ind.code}.</span> {ind.text}</span>
                      </label>
                    </li>
                  ))}
                </ul>
              </div>
              <Field label="Procedure carried out *">
                <input className="input" list="pcpndt-procedures" maxLength={200} value={b.procedureDone} onChange={(e) => setB({ ...b, procedureDone: e.target.value })} />
                <datalist id="pcpndt-procedures">{procedures.map((p) => <option key={p} value={p} />)}</datalist>
              </Field>
              <Field label="Result of the procedure, in brief *" hint="Never the sex of the foetus.">
                <textarea className="input" rows={3} maxLength={2000} value={b.result} onChange={(e) => setB({ ...b, result: e.target.value })} />
              </Field>
              <div>
                <p className="mb-1 text-sm font-medium text-ink">Any indication for MTP from an abnormality found? *</p>
                <div className="flex gap-4 text-sm">
                  <label className="flex items-center gap-2"><input type="radio" checked={b.mtpAdvised === "no"} onChange={() => setB({ ...b, mtpAdvised: "no" })} />No</label>
                  <label className="flex items-center gap-2"><input type="radio" checked={b.mtpAdvised === "yes"} onChange={() => setB({ ...b, mtpAdvised: "yes" })} />Yes, MTP advised</label>
                </div>
              </div>
            </fieldset>
            {f.canEditSectionB && !amending && (
              <button className="btn-secondary" disabled={busy} onClick={() => send(`/radiology/form-f/${f.id}/section-b`, "PUT", bBody(b), "Section B saved.")}>Save Section B</button>
            )}
            {!f.canEditSectionB && !finished && me.role === "DOCTOR" && <p className="text-sm text-slate-500">Section B is filled in by {f.performingDoctorName}, who did the scan.</p>}
          </>
        )}
      </section>

      <section className="card mb-4 text-sm">
        <h2 className="mb-1 text-base font-semibold">Section C: invasive procedures</h2>
        <p className="text-slate-600">Not applicable. Invasive prenatal procedures are not done at this hospital.</p>
      </section>

      {/* ------------------------------------------------ Doctor's declaration */}
      <section className="card mb-4 space-y-3">
        <h2 className="text-base font-semibold">Declaration of the doctor conducting the scan</h2>
        <blockquote className="border-l-4 border-rule pl-3 text-[15px]">{doctorDeclaration(f.performingDoctorName, a.patientName)}</blockquote>
        {finished ? (
          <p className="text-sm text-emerald-800">Declared and finished by {f.finishedByName} on {formatDateTime(f.finishedAt)}. This Form F can no longer be edited; corrections are amendments with a reason.</p>
        ) : f.canFinish ? (
          <div className="space-y-3">
            <label className="flex items-start gap-2 text-sm"><input type="checkbox" className="mt-1" checked={doctorTick} onChange={(e) => setDoctorTick(e.target.checked)} />
              <span className="font-medium">I have neither detected nor disclosed the sex of her foetus to anybody in any manner.</span></label>
            <button className="btn-primary" disabled={busy || !doctorTick}
                    onClick={async () => {
                      const savedB = await send(`/radiology/form-f/${f.id}/section-b`, "PUT", bBody(b), "Section B saved.");
                      if (savedB) await send(`/radiology/form-f/${f.id}/finish`, "POST", { doctorDeclaration: doctorTick }, "Form F finished. You can sign the report now.");
                    }}>Save Section B and finish Form F</button>
            <p className="text-xs text-slate-500">After this the form is never edited. The report can be signed once Form F is finished.</p>
          </div>
        ) : (
          <p className="text-sm text-slate-500">Made by the doctor who did the scan, after it.</p>
        )}
      </section>

      {f.canAmend && !amending && <button className="btn-secondary mb-4" onClick={() => setAmending(true)}>Correct this Form F</button>}
      {amending && (
        <div className="card mb-4 space-y-3 border-amber-300 bg-amber-50">
          <Field label="Reason for the correction *" hint="Saved with your name and the time. The finished version is kept and the correction is in the audit log.">
            <input className="input" maxLength={500} value={reason} onChange={(e) => setReason(e.target.value)} />
          </Field>
          <div className="flex gap-2">
            <button className="btn-primary" disabled={busy}
                    onClick={async () => { if (await send(`/radiology/form-f/${f.id}/amend`, "POST", { reason, sectionA: aBody(a), sectionB: bBody(b) }, "Correction saved. The previous version is kept below.")) { setAmending(false); setReason(""); } }}>Save correction</button>
            <button className="btn-secondary" onClick={() => { setAmending(false); show(f); }}>Discard</button>
          </div>
        </div>
      )}

      {f.amendments.length > 0 && (
        <section className="card text-sm">
          <h2 className="mb-2 text-base font-semibold">Corrections</h2>
          <ul className="space-y-3">
            {f.amendments.map((am) => (
              <li key={am.id} className="border-l-2 border-amber-500 pl-3">
                <p className="font-medium">{am.amendedByName}, {formatDateTime(am.createdAt)}</p>
                <p>Reason: {am.reason}</p>
              </li>
            ))}
          </ul>
        </section>
      )}
      <p className="mt-4 text-xs text-slate-500">Weeks of pregnancy on this form: {gaText(f.weeksOfPregnancy, f.daysOfPregnancy)}. Form F is kept for at least two years and cannot be deleted.</p>
    </div>
  );
}
