"use client";

import { BedDouble, CalendarClock, FlaskConical, MonitorPlay, PackagePlus, Pill, Receipt, UserPlus } from "lucide-react";
import Link from "next/link";
import { useEffect, useState } from "react";
import { OwnerDashboard } from "@/components/OwnerDashboard";
import { Badge, Empty, PageHeader, StatStrip, Token } from "@/components/ui";
import { api, roleLabel } from "@/lib/api";
import { ageGender, appointmentStatusLabel, invoiceStatusLabel } from "@/lib/format";
import { useSession } from "@/lib/session";
import type { Appointment, BedBoard, LabOrderSummary, PharmacyAlerts, PrescriptionQueueEntry } from "@/lib/types";

function greeting(): string {
  const hour = Number(new Intl.DateTimeFormat("en-IN", { hour: "numeric", hourCycle: "h23", timeZone: "Asia/Kolkata" }).format(new Date()));
  return hour < 12 ? "Good morning" : hour < 17 ? "Good afternoon" : "Good evening";
}

function shortName(full: string): string {
  const parts = full.split(/\s+/);
  return /^Dr\.?$/i.test(parts[0]) ? `Dr. ${parts[parts.length - 1]}` : parts[0];
}

export default function DashboardPage() {
  const me = useSession();
  return (
    <div>
      <PageHeader title={`${greeting()}, ${shortName(me.fullName)}`}
                  subtitle={`${roleLabel[me.role]}, ${me.hospitalName}`} />
      {me.role === "ADMIN" && <OwnerDashboard />}
      {me.role === "RECEPTIONIST" && <ReceptionHome />}
      {me.role === "DOCTOR" && <DoctorHome />}
      {me.role === "CASHIER" && <CashierHome />}
      {me.role === "NURSE" && <NurseHome />}
      {me.role === "LAB_TECH" && <LabHome />}
      {me.role === "PHARMACIST" && <PharmacistHome />}
    </div>
  );
}

function useToday(path: string) {
  const [list, setList] = useState<Appointment[] | null>(null);
  useEffect(() => {
    const load = () => api<Appointment[]>(path).then(setList).catch(() => setList((l) => l ?? []));
    load();
    const timer = setInterval(load, 20000);
    return () => clearInterval(timer);
  }, [path]);
  return list;
}

function Action({ href, icon: Icon, title, text, newTab = false }: {
  href: string; icon: typeof UserPlus; title: string; text: string; newTab?: boolean;
}) {
  const body = (
    <>
      <span className="flex h-10 w-10 items-center justify-center rounded-md bg-brand-50 text-brand-600"><Icon className="h-5 w-5" aria-hidden /></span>
      <span>
        <span className="block font-medium">{title}</span>
        <span className="block text-sm text-slate-500">{text}</span>
      </span>
    </>
  );
  const cls = "flex items-center gap-4 rounded-lg border border-rule bg-white p-4 hover:border-brand-500";
  return newTab
    ? <a href={href} target="_blank" rel="noopener" className={cls}>{body}</a>
    : <Link href={href} className={cls}>{body}</Link>;
}

function ReceptionHome() {
  const list = useToday("/appointments");
  const active = list?.filter((a) => a.status !== "CANCELLED") ?? [];
  const byDoctor = new Map<string, Appointment[]>();
  for (const a of active) {
    byDoctor.set(a.doctorName, [...(byDoctor.get(a.doctorName) ?? []), a]);
  }
  return (
    <div className="space-y-6">
      <div className="grid gap-3 md:grid-cols-3">
        <Action href="/patients/new" icon={UserPlus} title="Register a patient" text="New UHID in under a minute" />
        <Action href="/appointments/new" icon={CalendarClock} title="Walk-in or appointment" text="Give a token or book a slot" />
        <Action href="/display" icon={MonitorPlay} title="Waiting-room screen" text="Open on the TV, full screen" newTab />
      </div>
      <StatStrip items={[
        { label: "Waiting now", value: list ? active.filter((a) => a.status === "WAITING").length : "…" },
        { label: "With a doctor", value: list ? active.filter((a) => a.status === "IN_CONSULTATION").length : "…" },
        { label: "Booked, not arrived", value: list ? active.filter((a) => a.status === "BOOKED").length : "…" },
        { label: "Seen today", value: list ? active.filter((a) => a.status === "COMPLETED").length : "…" },
      ]} />
      <section className="card p-0">
        <div className="flex items-baseline justify-between border-b border-rule px-5 py-3">
          <h2 className="font-semibold">Queue by doctor</h2>
          <Link href="/appointments" className="text-sm text-brand-600 hover:underline">Full queue</Link>
        </div>
        {list && byDoctor.size === 0 && <Empty>No visits yet today. Register a patient or add a walk-in to start the queue.</Empty>}
        <ul className="divide-y divide-rule">
          {[...byDoctor.entries()].map(([doctor, visits]) => {
            const serving = visits.find((v) => v.status === "IN_CONSULTATION");
            const waiting = visits.filter((v) => v.status === "WAITING");
            return (
              <li key={doctor} className="flex flex-wrap items-center gap-4 px-5 py-3">
                <div className="min-w-48 flex-1">
                  <p className="font-medium">{doctor}</p>
                  <p className="text-xs text-slate-500">{visits[0].departmentName}</p>
                </div>
                <div className="flex items-center gap-2 text-sm text-slate-500">
                  <span>Now</span>
                  {serving ? <span className="token-lg h-9 px-3 text-xl">{serving.tokenNumber}</span> : <span className="w-9 text-center">—</span>}
                </div>
                <div className="flex min-w-40 items-center gap-1.5 text-sm text-slate-500">
                  <span className="mr-1">Next</span>
                  {waiting.slice(0, 4).map((w) => <Token key={w.id} value={w.tokenNumber} />)}
                  {waiting.length === 0 && <span>—</span>}
                  {waiting.length > 4 && <span className="ml-1">+{waiting.length - 4}</span>}
                </div>
              </li>
            );
          })}
        </ul>
      </section>
    </div>
  );
}

function DoctorHome() {
  const list = useToday("/appointments?mine=true");
  const current = list?.find((a) => a.status === "IN_CONSULTATION");
  const waiting = list?.filter((a) => a.status === "WAITING") ?? [];
  const next = current ?? waiting[0];
  const seen = list?.filter((a) => a.status === "COMPLETED").length ?? 0;
  return (
    <div className="space-y-6">
      <div className="grid gap-5 lg:grid-cols-[1.3fr_1fr]">
        <section className="card flex flex-col">
          <p className="text-sm text-slate-500">{current ? "With you now" : "Next patient"}</p>
          {next ? (
            <div className="mt-4 flex items-center gap-5">
              <span className="token-lg h-20 min-w-20 text-5xl">{next.tokenNumber}</span>
              <div>
                <p className="text-xl font-semibold">{next.patientName}</p>
                <p className="text-sm text-slate-500">{ageGender(next.patientAge, next.patientGender)} · {next.uhid} · {next.visitType === "FOLLOW_UP" ? "Follow-up" : "New visit"}</p>
              </div>
            </div>
          ) : (
            <p className="mt-4 text-slate-500">{list ? "Nobody is waiting. New walk-ins appear here on their own." : "Loading…"}</p>
          )}
          <div className="mt-auto pt-6">
            <Link href="/worklist" className="btn-primary">{current ? "Continue consultation" : "Open my worklist"}</Link>
          </div>
        </section>
        <StatStripVertical items={[
          { label: "Waiting for you", value: list ? waiting.length : "…" },
          { label: "Seen today", value: list ? seen : "…" },
        ]} />
      </div>
      {waiting.length > (current ? 0 : 1) && (
        <section className="card p-0">
          <h2 className="border-b border-rule px-5 py-3 font-semibold">After that</h2>
          <ul className="divide-y divide-rule">
            {waiting.slice(current ? 0 : 1, 8).map((a) => (
              <li key={a.id} className="flex items-center gap-4 px-5 py-2.5">
                <Token value={a.tokenNumber} />
                <span className="flex-1 font-medium">{a.patientName}</span>
                <span className="text-sm text-slate-500">{ageGender(a.patientAge, a.patientGender)}</span>
              </li>
            ))}
          </ul>
        </section>
      )}
    </div>
  );
}

function StatStripVertical({ items }: { items: { label: string; value: React.ReactNode }[] }) {
  return (
    <div className="divide-y divide-rule rounded-lg border border-rule bg-white">
      {items.map((s) => (
        <div key={s.label} className="px-5 py-4">
          <p className="text-[13px] text-slate-500">{s.label}</p>
          <p className="mt-1 font-condensed text-[40px] font-semibold leading-none">{s.value}</p>
        </div>
      ))}
    </div>
  );
}

function CashierHome() {
  const list = useToday("/appointments");
  const toBill = list?.filter((a) => !a.invoiceId && ["WAITING", "IN_CONSULTATION", "COMPLETED"].includes(a.status)) ?? [];
  const unpaid = list?.filter((a) => a.invoiceStatus && a.invoiceStatus !== "PAID") ?? [];
  return (
    <div className="space-y-6">
      <StatStrip items={[
        { label: "Visits to bill", value: list ? toBill.length : "…" },
        { label: "Bills not fully paid", value: list ? unpaid.length : "…" },
        { label: "Bills raised today", value: list ? list.filter((a) => a.invoiceId).length : "…" },
        { label: "Visits today", value: list ? list.filter((a) => a.status !== "CANCELLED").length : "…" },
      ]} />
      <section className="card p-0">
        <div className="flex items-baseline justify-between border-b border-rule px-5 py-3">
          <h2 className="font-semibold">Needs your attention</h2>
          <Link href="/billing" className="inline-flex items-center gap-1.5 text-sm text-brand-600 hover:underline"><Receipt className="h-4 w-4" aria-hidden />Open billing</Link>
        </div>
        {list && toBill.length + unpaid.length === 0 && <Empty>Every visit so far is billed and paid.</Empty>}
        <ul className="divide-y divide-rule">
          {[...toBill, ...unpaid].slice(0, 10).map((a) => (
            <li key={a.id} className="flex items-center gap-4 px-5 py-2.5">
              <Token value={a.tokenNumber} />
              <span className="flex-1"><span className="font-medium">{a.patientName}</span><span className="ml-2 text-sm text-slate-500">{a.doctorName}</span></span>
              {a.invoiceStatus
                ? <Badge value={a.invoiceStatus} label={invoiceStatusLabel[a.invoiceStatus]} />
                : <Badge value={a.status} label={`Not billed · ${appointmentStatusLabel[a.status]}`} />}
            </li>
          ))}
        </ul>
      </section>
    </div>
  );
}

function NurseHome() {
  const [board, setBoard] = useState<BedBoard | null>(null);
  useEffect(() => {
    const load = () => api<BedBoard>("/ipd/board").then(setBoard).catch(() => undefined);
    load();
    const t = setInterval(load, 30000);
    return () => clearInterval(t);
  }, []);
  const patients = board?.wards.flatMap((w) => w.beds.filter((b) => b.status === "OCCUPIED").map((b) => ({ ...b, ward: w.name }))) ?? [];
  return (
    <div className="space-y-6">
      <StatStrip items={[
        { label: "Patients on the wards", value: board ? board.occupied : "…" },
        { label: "Admitted today", value: board ? board.admittedToday : "…" },
        { label: "Beds to clean", value: board ? board.cleaning : "…" },
        { label: "Free beds", value: board ? board.free : "…" },
      ]} />
      <section className="card p-0">
        <div className="flex items-baseline justify-between border-b border-rule px-5 py-3">
          <h2 className="font-semibold">Ward round list</h2>
          <Link href="/ipd" className="inline-flex items-center gap-1.5 text-sm text-brand-600 hover:underline"><BedDouble className="h-4 w-4" aria-hidden />Bed board</Link>
        </div>
        {board && patients.length === 0 && <Empty>No patients admitted right now.</Empty>}
        <ul className="divide-y divide-rule">
          {patients.map((p) => (
            <li key={p.bedId}>
              <Link href={`/ipd/${p.admissionId}`} className="flex items-center gap-4 px-5 py-2.5 hover:bg-paper">
                <span className="w-16 font-condensed text-lg font-semibold">{p.code}</span>
                <span className="flex-1"><span className="font-medium">{p.patientName}</span><span className="ml-2 text-sm text-slate-500">{p.age !== null ? ageGender(p.age, p.gender) : ""}</span></span>
                <span className="hidden text-sm text-slate-500 md:block">{p.doctorName}</span>
                <span className="rounded bg-brand-50 px-1.5 py-0.5 text-xs text-brand-700">Day {p.daysAdmitted}</span>
              </Link>
            </li>
          ))}
        </ul>
      </section>
    </div>
  );
}

function LabHome() {
  const [orders, setOrders] = useState<LabOrderSummary[] | null>(null);
  useEffect(() => { api<LabOrderSummary[]>("/lab/orders").then(setOrders).catch(() => setOrders([])); }, []);
  const n = (s: string) => orders?.filter((o) => o.status === s).length ?? 0;
  const urgent = orders?.filter((o) => o.priority === "URGENT" && o.status !== "COMPLETED") ?? [];
  return (
    <div className="space-y-6">
      <StatStrip items={[
        { label: "Samples to collect", value: orders ? n("ORDERED") : "…" },
        { label: "Being tested", value: orders ? n("COLLECTED") : "…" },
        { label: "Reports released today", value: orders ? n("COMPLETED") : "…" },
        { label: "Urgent", value: orders ? urgent.length : "…" },
      ]} />
      <div className="grid gap-3 md:grid-cols-2">
        <Action href="/lab" icon={FlaskConical} title="Open the worklist" text="Collect samples and enter results" />
      </div>
      {urgent.length > 0 && (
        <section className="card p-0">
          <h2 className="border-b border-rule px-5 py-3 font-semibold text-red-700">Urgent first</h2>
          <ul className="divide-y divide-rule">
            {urgent.map((o) => (
              <li key={o.id} className="flex items-center gap-4 px-5 py-2.5 text-sm">
                <span className="flex-1"><span className="font-medium">{o.patientName}</span><span className="ml-2 text-slate-500">{o.tests.join(", ")}</span></span>
                <span className="text-slate-500">{o.source === "IPD" ? `Bed ${o.bedCode}` : "OPD"}</span>
              </li>
            ))}
          </ul>
        </section>
      )}
    </div>
  );
}

function PharmacistHome() {
  const [alerts, setAlerts] = useState<PharmacyAlerts | null>(null);
  const [queue, setQueue] = useState<PrescriptionQueueEntry[] | null>(null);
  useEffect(() => {
    api<PharmacyAlerts>("/pharmacy/alerts").then(setAlerts).catch(() => undefined);
    api<PrescriptionQueueEntry[]>("/pharmacy/prescriptions").then(setQueue).catch(() => setQueue([]));
  }, []);
  const waiting = queue?.filter((q) => !q.saleId) ?? [];
  return (
    <div className="space-y-6">
      <StatStrip items={[
        { label: "Prescriptions to dispense", value: queue ? waiting.length : "…" },
        { label: "Low stock", value: alerts ? alerts.lowStock : "…" },
        { label: "Out of stock", value: alerts ? alerts.outOfStock : "…" },
        { label: "Batches expiring soon", value: alerts ? alerts.expiringSoon : "…" },
      ]} />
      <div className="grid gap-3 md:grid-cols-2">
        <Action href="/pharmacy" icon={Pill} title="Dispense prescriptions" text="Today's prescriptions from the doctors" />
        <Action href="/pharmacy" icon={PackagePlus} title="Receive stock" text="Add a new batch with its expiry date" />
      </div>
      {alerts && alerts.lowItems.length > 0 && (
        <section className="card p-0">
          <h2 className="border-b border-rule px-5 py-3 font-semibold">Reorder soon</h2>
          <ul className="divide-y divide-rule text-sm">
            {alerts.lowItems.map((s) => (
              <li key={s.medicineId} className="flex items-center gap-4 px-5 py-2">
                <span className="flex-1">{s.name}</span>
                <span className={s.out ? "text-red-700" : "text-marigold-700"}>{s.out ? "Out of stock" : `${s.onHand} left`}</span>
              </li>
            ))}
          </ul>
        </section>
      )}
    </div>
  );
}
