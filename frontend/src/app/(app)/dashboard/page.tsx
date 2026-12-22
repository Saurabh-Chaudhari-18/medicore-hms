"use client";

import Link from "next/link";
import { useEffect, useState } from "react";
import { LinkButton, PageHeader, Stat } from "@/components/ui";
import { api, roleLabel } from "@/lib/api";
import { formatDate, formatINR, paymentModeLabel, todayIST } from "@/lib/format";
import { useSession } from "@/lib/session";
import type { Appointment, PaymentMode, TodaySummary } from "@/lib/types";

export default function DashboardPage() {
  const me = useSession();
  return (
    <div className="max-w-6xl">
      <PageHeader title={`Welcome, ${me.fullName}`}
                  subtitle={`${roleLabel[me.role]} at ${me.hospitalName} · ${formatDate(todayIST())}`} />
      {me.role === "ADMIN" && <AdminSummary />}
      {me.role === "RECEPTIONIST" && <ReceptionHome />}
      {me.role === "DOCTOR" && <DoctorHome />}
      {me.role === "CASHIER" && <CashierHome />}
    </div>
  );
}

function AdminSummary() {
  const [s, setS] = useState<TodaySummary | null>(null);
  useEffect(() => {
    const load = () => api<TodaySummary>("/summary/today").then(setS).catch(() => undefined);
    load();
    const timer = setInterval(load, 30000);
    return () => clearInterval(timer);
  }, []);
  if (!s) return <p className="text-sm text-slate-500">Loading today&apos;s figures…</p>;
  return (
    <div className="space-y-6">
      {s.pendingDiscounts > 0 && (
        <Link href="/billing" className="block rounded-md border border-amber-300 bg-amber-50 px-4 py-3 text-sm text-amber-900 hover:bg-amber-100">
          {s.pendingDiscounts} discount{s.pendingDiscounts > 1 ? "s" : ""} waiting for your approval. Open billing.
        </Link>
      )}
      <section>
        <h2 className="mb-2 text-sm font-semibold text-slate-700">Today&apos;s OPD</h2>
        <div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
          <Stat label="New registrations" value={s.registrations} />
          <Stat label="Visits" value={s.appointments} hint={`${s.cancelled} cancelled`} />
          <Stat label="Waiting now" value={s.waiting} hint={`${s.inConsultation} with a doctor`} />
          <Stat label="Consultations completed" value={s.consultationsFinalized} />
        </div>
      </section>
      <section>
        <h2 className="mb-2 text-sm font-semibold text-slate-700">Today&apos;s billing</h2>
        <div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
          <Stat label="Collected" value={formatINR(s.collections)}
                hint={(Object.keys(s.collectionsByMode) as PaymentMode[]).map((m) => `${paymentModeLabel[m]} ${formatINR(s.collectionsByMode[m])}`).join(" · ")} />
          <Stat label="Bills raised" value={s.invoicesRaised} />
          <Stat label="Outstanding (all days)" value={formatINR(s.outstanding)} />
          <Stat label="Discounts to approve" value={s.pendingDiscounts} />
        </div>
      </section>
      <p className="text-xs text-slate-500">Figures update every 30 seconds from the day&apos;s records (India Standard Time).</p>
    </div>
  );
}

function useToday(path: string) {
  const [list, setList] = useState<Appointment[] | null>(null);
  useEffect(() => {
    api<Appointment[]>(path).then(setList).catch(() => setList([]));
  }, [path]);
  return list;
}

function ReceptionHome() {
  const list = useToday("/appointments");
  const waiting = list?.filter((a) => a.status === "WAITING").length ?? 0;
  const booked = list?.filter((a) => a.status === "BOOKED").length ?? 0;
  return (
    <div className="space-y-6">
      <div className="grid gap-4 sm:grid-cols-3">
        <Stat label="Waiting now" value={list ? waiting : "…"} />
        <Stat label="Booked, not arrived" value={list ? booked : "…"} />
        <Stat label="Visits today" value={list ? list.filter((a) => a.status !== "CANCELLED").length : "…"} />
      </div>
      <div className="flex flex-wrap gap-2">
        <LinkButton href="/patients/new" primary>Register new patient</LinkButton>
        <LinkButton href="/appointments/new">New appointment or walk-in</LinkButton>
        <LinkButton href="/appointments">Today&apos;s queue</LinkButton>
      </div>
    </div>
  );
}

function DoctorHome() {
  const list = useToday("/appointments?mine=true");
  const waiting = list?.filter((a) => a.status === "WAITING").length ?? 0;
  const done = list?.filter((a) => a.status === "COMPLETED").length ?? 0;
  return (
    <div className="space-y-6">
      <div className="grid gap-4 sm:grid-cols-3">
        <Stat label="Waiting for you" value={list ? waiting : "…"} />
        <Stat label="Seen today" value={list ? done : "…"} />
      </div>
      <LinkButton href="/worklist" primary>Open my worklist</LinkButton>
    </div>
  );
}

function CashierHome() {
  const list = useToday("/appointments");
  const toBill = list?.filter((a) => !a.invoiceId && ["WAITING", "IN_CONSULTATION", "COMPLETED"].includes(a.status)).length ?? 0;
  const unpaid = list?.filter((a) => a.invoiceStatus && a.invoiceStatus !== "PAID").length ?? 0;
  return (
    <div className="space-y-6">
      <div className="grid gap-4 sm:grid-cols-3">
        <Stat label="Visits to bill" value={list ? toBill : "…"} />
        <Stat label="Bills not fully paid" value={list ? unpaid : "…"} />
      </div>
      <LinkButton href="/billing" primary>Open billing</LinkButton>
    </div>
  );
}
