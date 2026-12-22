"use client";

import { FormEvent, useCallback, useEffect, useState } from "react";
import { Badge, Empty, ErrorBanner, Field, Loading, PageHeader, SuccessBanner } from "@/components/ui";
import { api, ApiError } from "@/lib/api";
import { formatINR } from "@/lib/format";
import type { Department, Doctor } from "@/lib/types";

interface DoctorForm {
  id: string | null;
  fullName: string;
  email: string;
  password: string;
  departmentId: string;
  qualification: string;
  registrationNumber: string;
  feeNew: string;
  feeFollowUp: string;
  opdDays: string;
  opdTimings: string;
  active: boolean;
}

const blank: DoctorForm = {
  id: null, fullName: "Dr. ", email: "", password: "", departmentId: "", qualification: "", registrationNumber: "",
  feeNew: "500", feeFollowUp: "300", opdDays: "Mon to Sat", opdTimings: "10:00-14:00, 17:00-20:00", active: true,
};

export default function DoctorsPage() {
  const [doctors, setDoctors] = useState<Doctor[] | null>(null);
  const [departments, setDepartments] = useState<Department[]>([]);
  const [form, setForm] = useState<DoctorForm | null>(null);
  const [errors, setErrors] = useState<Record<string, string>>({});
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  const load = useCallback(() => {
    api<Doctor[]>("/doctors").then(setDoctors).catch(() => setError("Could not load doctors"));
  }, []);

  useEffect(() => {
    load();
    api<Department[]>("/departments").then(setDepartments).catch(() => undefined);
  }, [load]);

  function edit(d: Doctor) {
    setNotice(null);
    setForm({
      id: d.id, fullName: d.fullName, email: "", password: "", departmentId: d.departmentId,
      qualification: d.qualification ?? "", registrationNumber: d.registrationNumber ?? "",
      feeNew: String(d.feeNew), feeFollowUp: String(d.feeFollowUp), opdDays: d.opdDays ?? "", opdTimings: d.opdTimings ?? "",
      active: d.active,
    });
  }

  async function save(e: FormEvent) {
    e.preventDefault();
    if (!form) return;
    setError(null);
    setErrors({});
    const common = {
      fullName: form.fullName, departmentId: form.departmentId, qualification: form.qualification,
      registrationNumber: form.registrationNumber, feeNew: Number(form.feeNew), feeFollowUp: Number(form.feeFollowUp),
      opdDays: form.opdDays, opdTimings: form.opdTimings,
    };
    try {
      if (form.id) {
        await api(`/doctors/${form.id}`, { method: "PUT", body: JSON.stringify({ ...common, active: form.active }) });
        setNotice("Doctor updated.");
      } else {
        await api("/doctors", { method: "POST", body: JSON.stringify({ ...common, email: form.email, password: form.password }) });
        setNotice(`Doctor added. They can sign in with ${form.email} and the password you set.`);
      }
      setForm(null);
      load();
    } catch (err) {
      if (err instanceof ApiError) {
        setError(err.message);
        setErrors(err.fields ?? {});
      }
    }
  }

  const set = (key: keyof DoctorForm) => (e: React.ChangeEvent<HTMLInputElement | HTMLSelectElement>) =>
    form && setForm({ ...form, [key]: e.target.value });

  return (
    <div className="max-w-6xl">
      <PageHeader title="Doctors" subtitle="OPD doctors, their departments, timings and consultation fees"
                  actions={!form && <button className="btn-primary" onClick={() => { setForm(blank); setNotice(null); }}>Add doctor</button>} />
      <SuccessBanner message={notice} />
      <ErrorBanner message={error} />

      {form && (
        <form onSubmit={save} className="card mb-6 space-y-4">
          <h2 className="text-sm font-semibold text-slate-700">{form.id ? "Edit doctor" : "Add doctor"}</h2>
          <div className="grid gap-4 sm:grid-cols-2">
            <Field label="Full name *" error={errors.fullName}><input className="input" required value={form.fullName} onChange={set("fullName")} /></Field>
            <Field label="Department *" error={errors.departmentId}>
              <select className="input" required value={form.departmentId} onChange={set("departmentId")}>
                <option value="">Select</option>
                {departments.map((d) => <option key={d.id} value={d.id}>{d.name}</option>)}
              </select>
            </Field>
            {!form.id && <>
              <Field label="Sign-in email *" error={errors.email}><input className="input" type="email" required value={form.email} onChange={set("email")} /></Field>
              <Field label="Initial password *" hint="At least 8 characters with a letter and a number" error={errors.password}>
                <input className="input" type="password" required autoComplete="new-password" value={form.password} onChange={set("password")} />
              </Field>
            </>}
            <Field label="Qualification" error={errors.qualification}><input className="input" placeholder="MBBS, MD" value={form.qualification} onChange={set("qualification")} /></Field>
            <Field label="Registration number" error={errors.registrationNumber}><input className="input" value={form.registrationNumber} onChange={set("registrationNumber")} /></Field>
            <Field label="Fee, new visit (₹) *" error={errors.feeNew}><input className="input" type="number" min={0} step={0.01} required value={form.feeNew} onChange={set("feeNew")} /></Field>
            <Field label="Fee, follow-up within 7 days (₹) *" error={errors.feeFollowUp}><input className="input" type="number" min={0} step={0.01} required value={form.feeFollowUp} onChange={set("feeFollowUp")} /></Field>
            <Field label="OPD days"><input className="input" value={form.opdDays} onChange={set("opdDays")} /></Field>
            <Field label="OPD timings"><input className="input" value={form.opdTimings} onChange={set("opdTimings")} /></Field>
            {form.id && (
              <label className="flex items-center gap-2 text-sm">
                <input type="checkbox" checked={form.active} onChange={(e) => setForm({ ...form, active: e.target.checked })} />
                Active (taking appointments and able to sign in)
              </label>
            )}
          </div>
          <div className="flex gap-2">
            <button className="btn-primary">Save</button>
            <button type="button" className="btn-secondary" onClick={() => setForm(null)}>Cancel</button>
          </div>
        </form>
      )}

      <div className="card overflow-x-auto p-0">
        {doctors === null ? <Loading /> : doctors.length === 0 ? <Empty>No doctors yet.</Empty> : (
          <table className="w-full text-left text-sm">
            <thead className="border-b border-slate-200 bg-slate-50 text-xs uppercase text-slate-500">
              <tr>
                <th className="px-4 py-2">Doctor</th>
                <th className="px-4 py-2">Department</th>
                <th className="px-4 py-2">OPD</th>
                <th className="px-4 py-2 text-right">New</th>
                <th className="px-4 py-2 text-right">Follow-up</th>
                <th className="px-4 py-2">Status</th>
                <th className="px-4 py-2" />
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {doctors.map((d) => (
                <tr key={d.id} className={d.active ? "" : "text-slate-400"}>
                  <td className="px-4 py-2"><span className="font-medium">{d.fullName}</span><p className="text-xs text-slate-500">{d.qualification ?? ""}</p></td>
                  <td className="px-4 py-2">{d.departmentName}</td>
                  <td className="px-4 py-2">{d.opdDays}<p className="text-xs text-slate-500">{d.opdTimings}</p></td>
                  <td className="px-4 py-2 text-right">{formatINR(d.feeNew)}</td>
                  <td className="px-4 py-2 text-right">{formatINR(d.feeFollowUp)}</td>
                  <td className="px-4 py-2">{d.active ? <Badge value="COMPLETED" label="Active" /> : <Badge value="CANCELLED" label="Inactive" />}</td>
                  <td className="px-4 py-2 text-right"><button className="btn-secondary" onClick={() => edit(d)}>Edit</button></td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
      </div>
    </div>
  );
}
