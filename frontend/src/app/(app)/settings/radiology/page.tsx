"use client";

import { FormEvent, useCallback, useEffect, useState } from "react";
import { Empty, ErrorBanner, Field, Loading, PageHeader, SuccessBanner } from "@/components/ui";
import { api, ApiError } from "@/lib/api";
import { formatINR } from "@/lib/format";
import { modalityLabel } from "@/lib/radiology";
import { useSession } from "@/lib/session";
import type { ImagingStudy, Modality, RadiologySettings } from "@/lib/types";

type StudyForm = { id?: string; name: string; modality: Modality; price: string; obstetric: boolean; active: boolean; sortOrder: string };
const empty: StudyForm = { name: "", modality: "XRAY", price: "", obstetric: false, active: true, sortOrder: "0" };

/**
 * The imaging list with prices and the obstetric (Form F) flag, the normal-report templates, and the hospital's PC&PNDT
 * registration. The admin keeps the list and the registration; doctors keep the templates.
 */
export default function RadiologySettingsPage() {
  const me = useSession();
  const admin = me.role === "ADMIN";
  const [studies, setStudies] = useState<ImagingStudy[] | null>(null);
  const [settings, setSettings] = useState<RadiologySettings | null>(null);
  const [form, setForm] = useState<StudyForm>(empty);
  const [template, setTemplate] = useState<{ id: string; name: string; findings: string; impression: string } | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  const load = useCallback(() => {
    api<ImagingStudy[]>(`/radiology/studies${admin ? "?all=true" : ""}`).then(setStudies).catch(() => setError("Could not load the list"));
    api<RadiologySettings>("/radiology/settings").then(setSettings).catch(() => undefined);
  }, [admin]);
  useEffect(load, [load]);

  async function send(path: string, method: string, body: unknown, done: string) {
    setError(null); setNotice(null);
    try {
      await api(path, { method, body: JSON.stringify(body) });
      setNotice(done);
      load();
      return true;
    } catch (err) {
      setError(err instanceof ApiError ? (Object.values(err.fields ?? {})[0] ?? err.message) : "Something went wrong");
      return false;
    }
  }

  async function saveStudy(e: FormEvent) {
    e.preventDefault();
    const current = studies?.find((s) => s.id === form.id);
    const body = { name: form.name, modality: form.modality, price: Number(form.price), obstetric: form.modality === "USG" && form.obstetric,
      active: form.active, sortOrder: Number(form.sortOrder || 0), templateFindings: current?.templateFindings ?? null, templateImpression: current?.templateImpression ?? null };
    if (await send(form.id ? `/radiology/studies/${form.id}` : "/radiology/studies", form.id ? "PUT" : "POST", body,
      form.id ? `${form.name} updated. New orders use the new price.` : `${form.name} added to the list.`)) setForm(empty);
  }

  async function saveSettings(e: FormEvent) {
    e.preventDefault();
    if (!settings) return;
    await send("/radiology/settings", "PUT", { pcpndtRegistrationNumber: settings.pcpndtRegistrationNumber, appropriateAuthority: settings.appropriateAuthority },
      "PC&PNDT details saved. New Form Fs print them.");
  }

  return (
    <div className="max-w-5xl">
      <PageHeader title="Imaging list and PC&PNDT" subtitle="Prices are copied to a study when it is ordered. An obstetric ultrasound needs a Form F before the scan." />
      <SuccessBanner message={notice} />
      <ErrorBanner message={error} />

      {admin && settings && (
        <form onSubmit={saveSettings} className="card mb-8 space-y-4">
          <h2 className="font-semibold">PC&amp;PNDT registration</h2>
          <p className="text-sm text-slate-600">Printed on every Form F and on the monthly report. {settings.hospitalName}{settings.hospitalAddress ? `, ${settings.hospitalAddress}` : ""}.</p>
          <div className="grid gap-4 sm:grid-cols-[1fr_2fr]">
            <Field label="PC&PNDT registration no." hint="As on the registration certificate displayed at the centre.">
              <input className="input" maxLength={60} value={settings.pcpndtRegistrationNumber ?? ""} onChange={(e) => setSettings({ ...settings, pcpndtRegistrationNumber: e.target.value })} />
            </Field>
            <Field label="Appropriate Authority the monthly report goes to" hint="Name and office, e.g. the District Appropriate Authority, Jalgaon.">
              <input className="input" maxLength={300} value={settings.appropriateAuthority ?? ""} onChange={(e) => setSettings({ ...settings, appropriateAuthority: e.target.value })} />
            </Field>
          </div>
          <button className="btn-primary">Save PC&amp;PNDT details</button>
        </form>
      )}

      {admin && (
        <form onSubmit={saveStudy} className="card mb-3 grid items-end gap-3 sm:grid-cols-[2fr_0.9fr_0.8fr_auto]">
          <Field label={form.id ? "Edit study" : "Add a study"}><input className="input" required maxLength={150} placeholder="Name, e.g. X-ray pelvis AP" value={form.name} onChange={(e) => setForm({ ...form, name: e.target.value })} /></Field>
          <Field label="Type">
            <select className="input" value={form.modality} onChange={(e) => setForm({ ...form, modality: e.target.value as Modality, obstetric: e.target.value === "USG" && form.obstetric })}>
              <option value="XRAY">X-ray</option><option value="USG">Ultrasound</option><option value="OTHER">Other</option>
            </select>
          </Field>
          <Field label="Price ₹"><input className="input" required type="number" min={0} step={1} value={form.price} onChange={(e) => setForm({ ...form, price: e.target.value })} /></Field>
          <div className="flex flex-wrap items-center gap-3 pb-1">
            {form.modality === "USG" && <label className="flex items-center gap-1 text-sm"><input type="checkbox" checked={form.obstetric} onChange={(e) => setForm({ ...form, obstetric: e.target.checked })} /> Obstetric (Form F)</label>}
            {form.id && <label className="flex items-center gap-1 text-sm"><input type="checkbox" checked={form.active} onChange={(e) => setForm({ ...form, active: e.target.checked })} /> Offered</label>}
            <button className="btn-primary">{form.id ? "Save" : "Add"}</button>
            {form.id && <button type="button" className="btn-secondary" onClick={() => setForm(empty)}>Cancel</button>}
          </div>
        </form>
      )}

      {template && (
        <div className="card mb-3 space-y-3 border-brand-600">
          <h2 className="font-semibold">Normal-report template: {template.name}</h2>
          <p className="text-xs text-slate-500">The doctor fills an empty report from this with one click and changes what differs. Leave ___ where a measurement goes.</p>
          <Field label="Findings"><textarea className="input" rows={8} maxLength={4000} value={template.findings} onChange={(e) => setTemplate({ ...template, findings: e.target.value })} /></Field>
          <Field label="Impression"><textarea className="input" rows={2} maxLength={1000} value={template.impression} onChange={(e) => setTemplate({ ...template, impression: e.target.value })} /></Field>
          <div className="flex gap-2">
            <button className="btn-primary" onClick={async () => { if (await send(`/radiology/studies/${template.id}/template`, "PUT", { templateFindings: template.findings, templateImpression: template.impression }, "Template saved.")) setTemplate(null); }}>Save template</button>
            <button className="btn-secondary" onClick={() => setTemplate(null)}>Cancel</button>
          </div>
        </div>
      )}

      <div className="card overflow-x-auto p-0">
        {studies === null ? <Loading /> : studies.length === 0 ? <Empty>No studies yet.</Empty> : (
          <table className="w-full text-left text-sm">
            <thead className="register-head"><tr><th className="px-4">Study</th><th className="px-4">Type</th><th className="px-4 text-right">Price</th><th className="px-4">Template</th><th className="px-4" /></tr></thead>
            <tbody className="divide-y divide-rule">
              {studies.map((s) => (
                <tr key={s.id} className={s.active ? "" : "text-slate-400"}>
                  <td className="px-4 py-2">{s.name}{s.obstetric && <span className="ml-2 rounded bg-amber-50 px-1.5 py-0.5 text-xs font-medium text-amber-900">Form F</span>}{!s.active && " (not offered)"}</td>
                  <td className="px-4 py-2">{modalityLabel[s.modality]}</td>
                  <td className="px-4 py-2 text-right tabular-nums">{formatINR(s.price)}</td>
                  <td className="px-4 py-2 text-slate-500">{s.templateFindings ? "Yes" : "None"}</td>
                  <td className="whitespace-nowrap px-4 py-2 text-right">
                    <button className="text-brand-600 hover:underline" onClick={() => { setTemplate({ id: s.id, name: s.name, findings: s.templateFindings ?? "", impression: s.templateImpression ?? "" }); window.scrollTo({ top: 0, behavior: "smooth" }); }}>Template</button>
                    {admin && <button className="ml-4 text-brand-600 hover:underline" onClick={() => { setForm({ id: s.id, name: s.name, modality: s.modality, price: String(s.price), obstetric: s.obstetric, active: s.active, sortOrder: String(s.sortOrder) }); window.scrollTo({ top: 0, behavior: "smooth" }); }}>Edit</button>}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
      </div>
    </div>
  );
}
