"use client";

import { useRouter } from "next/navigation";
import { FormEvent, useEffect, useMemo, useState } from "react";
import { ErrorBanner, Field, Loading, PageHeader } from "@/components/ui";
import { api, ApiError } from "@/lib/api";
import { messageOf } from "@/lib/clinical";
import { formatDate } from "@/lib/format";
import { CLINICAL_CONSENTS, SURGERY_CONSENTS } from "@/lib/legal";
import { useSession } from "@/lib/session";
import type { ConsentBlank, ConsentDetail, ConsentTemplate, PatientCommunication, SurgerySummary } from "@/lib/types";

const AUTO: Record<string, string> = { patientName: "patient's name", age: "age", gender: "sex", uhid: "UHID", hospitalName: "hospital" };

/** Prepare a consent form: choose the form and the language, fill the blanks, then print it for signing. */
export default function NewConsentPage() {
  const router = useRouter();
  const me = useSession();
  const clinical = me.role === "DOCTOR" || me.role === "NURSE";
  const [ids, setIds] = useState<{ patientId: string; admissionId: string | null; surgeryId: string | null } | null>(null);
  const [templates, setTemplates] = useState<ConsentTemplate[] | null>(null);
  const [labels, setLabels] = useState<Record<string, string>>({});
  const [surgeries, setSurgeries] = useState<SurgerySummary[]>([]);
  const [patientName, setPatientName] = useState<string | null>(null);
  const [who, setWho] = useState<{ name: string; uhid: string } | null>(null);
  const [kind, setKind] = useState("");
  const [language, setLanguage] = useState<"en" | "mr">("mr");
  const [surgeryId, setSurgeryId] = useState("");
  const [fields, setFields] = useState<Record<string, string>>({});
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    const q = new URLSearchParams(window.location.search);
    const patientId = q.get("patientId");
    if (!patientId) { setError("Open this from a patient, an admission or a surgery."); return; }
    const sid = q.get("surgeryId");
    setIds({ patientId, admissionId: q.get("admissionId"), surgeryId: sid });
    if (sid) setSurgeryId(sid);
    const k = q.get("kind");
    if (k) setKind(k);
    api<ConsentTemplate[]>("/consent-templates").then(setTemplates).catch((err) => setError(messageOf(err, "Could not load the forms")));
    api<ConsentBlank[]>("/consent-templates/blanks").then((b) => setLabels(Object.fromEntries(b.map((x) => [x.key, x.label])))).catch(() => undefined);
    api<PatientCommunication>(`/patients/${patientId}/communication`).then((c) => setLanguage(c.preferredLanguage === "en" ? "en" : "mr")).catch(() => undefined);
    api<{ fullName: string; uhid: string }>(`/patients/${patientId}`).then((p) => { setPatientName(`${p.fullName}, ${p.uhid}`); setWho({ name: p.fullName, uhid: p.uhid }); }).catch(() => {
      const adm = q.get("admissionId");
      if (adm) api<{ admission: { patientName: string; uhid: string } }>(`/ipd/admissions/${adm}`)
        .then((a) => { setPatientName(`${a.admission.patientName}, ${a.admission.uhid}`); setWho({ name: a.admission.patientName, uhid: a.admission.uhid }); }).catch(() => undefined);
    });
  }, []);

  useEffect(() => {
    if (!ids || !clinical) return;
    api<SurgerySummary[]>(`/ot/surgeries?patientId=${ids.patientId}`).then((list) => {
      const open = list.filter((s) => s.status === "SCHEDULED" || s.status === "IN_THEATRE");
      setSurgeries(open);
      if (!patientName && list[0]) { setPatientName(`${list[0].patientName}, ${list[0].uhid}`); setWho({ name: list[0].patientName, uhid: list[0].uhid }); }
    }).catch(() => setSurgeries([]));
  }, [ids, clinical, patientName]);

  const template = templates?.find((t) => t.kind === kind) ?? null;
  const useSurgery = SURGERY_CONSENTS.includes(kind) && surgeryId !== "";

  useEffect(() => {
    if (!ids || !kind) return;
    const q = new URLSearchParams({ patientId: ids.patientId, kind, language });
    if (ids.admissionId) q.set("admissionId", ids.admissionId);
    if (useSurgery) q.set("surgeryId", surgeryId);
    api<Record<string, string>>(`/consents/prefill?${q}`).then((p) => setFields((f) => {
      const merged = { ...p };
      for (const [k, v] of Object.entries(f)) if (v.trim()) merged[k] = v;
      return merged;
    })).catch(() => undefined);
  }, [ids, kind, language, surgeryId, useSurgery]);

  const preview = useMemo(() => {
    if (!template) return "";
    const body = language === "mr" ? template.bodyMr : template.bodyEn;
    const known: Record<string, string | undefined> = { patientName: who?.name, uhid: who?.uhid };
    return body.replace(/\{\{([a-zA-Z]+)\}\}/g, (_, k: string) => known[k] ?? (AUTO[k] ? `[${AUTO[k]}]` : (fields[k]?.trim() || "____________")));
  }, [template, language, fields, who]);

  async function submit(e: FormEvent) {
    e.preventDefault();
    if (!ids || !template) return;
    setBusy(true);
    setError(null);
    const blanks = Object.fromEntries(template.blanks.map((b) => [b, fields[b] ?? ""]).filter(([, v]) => v.trim() !== ""));
    try {
      const c = await api<ConsentDetail>("/consents", { method: "POST", body: JSON.stringify({
        patientId: ids.patientId, admissionId: ids.admissionId, surgeryId: useSurgery ? surgeryId : null, kind, language, fields: blanks,
      }) });
      router.push(`/consents/${c.consent.id}?prepared=1`);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Could not prepare the consent");
      setBusy(false);
      window.scrollTo({ top: 0, behavior: "smooth" });
    }
  }

  if (!templates) return error ? <ErrorBanner message={error} /> : <Loading />;
  return (
    <div className="max-w-6xl">
      <PageHeader title="Prepare a consent form" subtitle={patientName ?? "Choose the form, fill the blanks and print it for signing."} />
      <ErrorBanner message={error} />
      <form onSubmit={submit} className="grid items-start gap-6 lg:grid-cols-[1fr_1fr]">
        <div className="space-y-5">
          <section className="card space-y-3">
            <h2 className="font-semibold">Form</h2>
            <div className="grid gap-2">
              {templates.map((t) => {
                const blocked = CLINICAL_CONSENTS.includes(t.kind) && !clinical;
                return (
                  <label key={t.kind} className={`flex items-start gap-3 rounded-md border px-3 py-2 text-sm ${kind === t.kind ? "border-brand-600 bg-brand-50" : "border-rule"} ${blocked ? "opacity-60" : "cursor-pointer"}`}>
                    <input type="radio" name="kind" className="mt-1" disabled={blocked} checked={kind === t.kind} onChange={() => setKind(t.kind)} />
                    <span><span className="font-medium">{t.kindLabel}</span>
                      <span className="block text-xs text-slate-500" lang="mr">{t.titleMr}{blocked ? " · made by a doctor or nurse, who explains it" : ""}</span></span>
                  </label>
                );
              })}
            </div>
            <Field label="Language of the form" hint="The patient's language is chosen for you. Another language prints an interpreter block.">
              <select className="input" value={language} onChange={(e) => setLanguage(e.target.value as "en" | "mr")}>
                <option value="mr">मराठी (Marathi)</option><option value="en">English</option>
              </select>
            </Field>
            {SURGERY_CONSENTS.includes(kind) && clinical && (
              <Field label="For the surgery" hint="The theatre needs the signed operation and anaesthesia consents for the booked surgery.">
                <select className="input" value={surgeryId} onChange={(e) => setSurgeryId(e.target.value)}>
                  <option value="">Not for a booked surgery</option>
                  {surgeries.map((s) => <option key={s.id} value={s.id}>{s.surgeryNumber}: {s.plannedProcedure}, {formatDate(s.scheduledDate)}</option>)}
                </select>
              </Field>
            )}
          </section>
          {template && (
            <section className="card space-y-3">
              <h2 className="font-semibold">Blanks</h2>
              <p className="text-xs text-slate-500">Filled from the records where possible. Anything left empty prints as a line to fill by hand.</p>
              {template.blanks.map((b) => (
                <Field key={b} label={labels[b] ?? b}>
                  {b === "risks" || b === "alternatives" || b === "procedure" || b === "reason"
                    ? <textarea className="input min-h-16" maxLength={2000} value={fields[b] ?? ""} onChange={(e) => setFields({ ...fields, [b]: e.target.value })} />
                    : <input className="input" maxLength={2000} value={fields[b] ?? ""} onChange={(e) => setFields({ ...fields, [b]: e.target.value })} />}
                </Field>
              ))}
              <button className="btn-primary" disabled={busy}>Prepare the form</button>
            </section>
          )}
        </div>
        <section className="card lg:sticky lg:top-24">
          <h2 className="mb-2 font-semibold">{template ? (language === "mr" ? template.titleMr : template.titleEn) : "Preview"}</h2>
          {template ? <p lang={language} className="whitespace-pre-line text-[15px] leading-relaxed">{preview}</p>
            : <p className="text-sm text-slate-500">Choose a form to see its wording.</p>}
          {template && <p className="mt-3 text-xs text-slate-500">Version {template.version}. {language === "mr" ? "The Marathi wording is a draft for the hospital to check." : ""}</p>}
        </section>
      </form>
    </div>
  );
}
