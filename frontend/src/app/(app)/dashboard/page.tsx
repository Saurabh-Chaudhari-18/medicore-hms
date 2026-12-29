"use client";

import { OverdueDosesCard } from "@/components/OverdueDosesCard";
import { WardWatchCard } from "@/components/ward/WardWatchCard";
import { StoreAlertsCard } from "@/components/StoreAlertsCard";
import { BedDouble, CalendarClock, FlaskConical, MonitorPlay, PackagePlus, Pill, Receipt, TriangleAlert, UserPlus } from "lucide-react";
import Link from "next/link";
import { useEffect, useState } from "react";
import { OwnerDashboard } from "@/components/OwnerDashboard";
import { Badge, Empty, PageHeader, Sheet, StatStrip, Token } from "@/components/ui";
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
                  subtitle={<><span lang="mr" className="font-medium text-ink-700">नमस्कार.</span> {roleLabel[me.role]}, {me.hospitalName}</>} />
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

type ActionItem = { href: string; icon: typeof UserPlus; title: string; text: string; newTab?: boolean; primary?: boolean };

/** The desk's main jobs as one ruled bar; the first one is the job done most often. */
function DeskBar({ actions }: { actions: ActionItem[] }) {
  const cols = actions.length >= 3 ? "md:grid-cols-3" : actions.length === 2 ? "md:grid-cols-2" : "";
  return (
    <nav aria-label="Main jobs at this desk" className={`grid divide-y divide-rule overflow-hidden rounded-sheet border border-rule bg-white md:divide-x md:divide-y-0 ${cols}`}>
      {actions.map(({ href, icon: Icon, title, text, newTab, primary }) => {
        const cls = `group flex items-center gap-4 px-5 py-4 ${primary ? "bg-brand-600 text-white hover:bg-brand-700" : "hover:bg-brand-50"}`;
        const body = (
          <>
            <span className={`flex h-11 w-11 shrink-0 items-center justify-center rounded-md ${primary ? "bg-white/15 text-white" : "bg-brand-50 text-brand-700 group-hover:bg-white"}`}>
              <Icon className="h-[22px] w-[22px]" aria-hidden />
            </span>
            <span className="min-w-0">
              <span className="block text-base font-semibold leading-tight">{title}</span>
              <span className={`block text-sm ${primary ? "text-brand-100" : "text-slate-600"}`}>{text}</span>
            </span>
          </>
        );
        return newTab
          ? <a key={href + title} href={href} target="_blank" rel="noopener" className={cls}>{body}</a>
          : <Link key={href + title} href={href} className={cls}>{body}</Link>;
      })}
    </nav>
  );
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
      <DeskBar actions={[
        { href: "/patients/new", icon: UserPlus, title: "Register a patient", text: "New UHID in under a minute", primary: true },
        { href: "/appointments/new", icon: CalendarClock, title: "Walk-in or appointment", text: "Give a token or book a slot" },
        { href: "/display", icon: MonitorPlay, title: "Waiting-room screen", text: "Open on the TV, full screen", newTab: true },
      ]} />
      <StatStrip items={[
        { label: "Waiting now", value: list ? active.filter((a) => a.status === "WAITING").length : "…" },
        { label: "With a doctor", value: list ? active.filter((a) => a.status === "IN_CONSULTATION").length : "…" },
        { label: "Booked, not arrived", value: list ? active.filter((a) => a.status === "BOOKED").length : "…" },
        { label: "Seen today", value: list ? active.filter((a) => a.status === "COMPLETED").length : "…" },
      ]} />
      <section>
        <div className="mb-3 flex items-baseline justify-between">
          <h2 className="font-display text-xl font-semibold">Queue by doctor <span lang="mr" className="ml-1.5 text-base font-normal text-slate-600">डॉक्टरनिहाय रांग</span></h2>
          <Link href="/appointments" className="link text-sm">Open the full queue</Link>
        </div>
        {list && byDoctor.size === 0 && (
          <div className="card"><Empty>No visits yet today. Register a patient or add a walk-in to start the queue.</Empty></div>
        )}
        <ul className="grid gap-4 sm:grid-cols-2 xl:grid-cols-4">
          {[...byDoctor.entries()].map(([doctor, visits]) => {
            const serving = visits.find((v) => v.status === "IN_CONSULTATION");
            const waiting = visits.filter((v) => v.status === "WAITING");
            const seen = visits.filter((v) => v.status === "COMPLETED").length;
            return (
              <li key={doctor} className="flex flex-col overflow-hidden rounded-sheet border border-rule bg-white">
                <div className="border-b border-rule px-4 py-3">
                  <p className="truncate font-semibold leading-tight">{doctor}</p>
                  <p className="truncate text-xs text-slate-600">{visits[0].departmentName}</p>
                </div>
                <div className="flex flex-1 items-center gap-4 px-4 py-4">
                  {serving
                    ? <span className="token-lg h-16 min-w-[4.5rem] text-[40px]" aria-label={`Now serving token ${serving.tokenNumber}`}>{serving.tokenNumber}</span>
                    : <span className="flex h-16 min-w-[4.5rem] items-center justify-center rounded-md border border-dashed border-[#B9C9CA] text-xs text-slate-500">—</span>}
                  <div className="min-w-0 text-sm leading-snug">
                    <p className="font-semibold">{serving ? "With the doctor" : "No one with the doctor"}</p>
                    <p className="text-slate-600"><span className="font-semibold text-ink">{waiting.length}</span> waiting, <span className="font-semibold text-ink">{seen}</span> seen</p>
                  </div>
                </div>
                <div className="flex min-h-[3.25rem] flex-wrap items-center gap-1.5 border-t border-rule bg-[#F5F8F8] px-4 py-2">
                  <span className="mr-1 text-xs text-slate-600">Next</span>
                  {waiting.slice(0, 3).map((w) => <Token key={w.id} value={w.tokenNumber} />)}
                  {waiting.length === 0 && <span className="text-sm text-slate-500">Nobody waiting</span>}
                  {waiting.length > 3 && <span className="text-sm font-semibold text-slate-600">+{waiting.length - 3}</span>}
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
      <div className="grid gap-5 lg:grid-cols-[minmax(0,1fr)_280px]">
        <section className="flex flex-col overflow-hidden rounded-sheet border border-rule bg-white">
          <div className={`px-6 py-2.5 text-sm font-semibold ${current ? "bg-brand-600 text-white" : "bg-marigold-50 text-marigold-700"}`}>
            {current ? "With you now" : "Next patient"}
            <span lang="mr" className={`ml-2 font-normal ${current ? "text-brand-100" : "text-marigold-700"}`}>{current ? "आता तपासणीत" : "पुढील रुग्ण"}</span>
          </div>
          {next ? (
            <div className="flex flex-wrap items-center gap-6 px-6 py-6">
              <span className="token-lg h-24 min-w-24 text-[60px]" aria-label={`Token ${next.tokenNumber}`}>{next.tokenNumber}</span>
              <div className="min-w-0">
                <p className="font-display text-[30px] font-semibold leading-tight">{next.patientName}</p>
                <p className="mt-1 text-base text-slate-600">{ageGender(next.patientAge, next.patientGender)}, {next.visitType === "FOLLOW_UP" ? "follow-up visit" : "new visit"}</p>
                <p className="text-sm text-slate-500">UHID {next.uhid}</p>
              </div>
            </div>
          ) : (
            <p className="px-6 py-8 text-slate-600">{list ? "Nobody is waiting. New walk-ins appear here on their own." : "Loading…"}</p>
          )}
          <div className="mt-auto border-t border-rule px-6 py-4">
            <Link href="/worklist" className="btn-primary px-5 py-2.5 text-base">{current ? "Continue consultation" : "Open my worklist"}</Link>
          </div>
        </section>
        <div className="grid grid-cols-2 divide-x divide-rule overflow-hidden rounded-sheet border border-rule bg-white lg:grid-cols-1 lg:divide-x-0 lg:divide-y">
          {[{ label: "Waiting for you", value: list ? waiting.length : "…" }, { label: "Seen today", value: list ? seen : "…" }].map((s) => (
            <div key={s.label} className="px-5 py-5">
              <p className="text-sm text-slate-600">{s.label}</p>
              <p className="figure mt-1.5 text-[52px]">{s.value}</p>
            </div>
          ))}
        </div>
      </div>
      {waiting.length > (current ? 0 : 1) && (
        <Sheet title="After that" aside={<span className="text-slate-500">In token order</span>}>
          <ul className="divide-y divide-rule">
            {waiting.slice(current ? 0 : 1, 8).map((a) => (
              <li key={a.id} className="flex items-center gap-4 px-5 py-2.5">
                <Token value={a.tokenNumber} />
                <span className="flex-1 font-medium">{a.patientName}</span>
                <span className="text-sm text-slate-600">{ageGender(a.patientAge, a.patientGender)}</span>
                <span className="hidden w-24 text-right text-sm text-slate-500 sm:block">{a.visitType === "FOLLOW_UP" ? "Follow-up" : "New"}</span>
              </li>
            ))}
          </ul>
        </Sheet>
      )}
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
      <Sheet title="Needs your attention"
             aside={<Link href="/billing" className="link inline-flex items-center gap-1.5"><Receipt className="h-4 w-4" aria-hidden />Open billing</Link>}>
        {list && toBill.length + unpaid.length === 0 && <Empty>Every visit so far is billed and paid.</Empty>}
        <ul className="divide-y divide-rule">
          {[...unpaid, ...toBill].slice(0, 12).map((a) => (
            <li key={a.id}>
              <Link href={a.invoiceId ? `/billing/${a.invoiceId}` : "/billing"} className="flex items-center gap-4 px-5 py-2.5 hover:bg-brand-50/60">
                <Token value={a.tokenNumber} />
                <span className="min-w-0 flex-1"><span className="font-medium">{a.patientName}</span><span className="ml-2 text-sm text-slate-600">{a.doctorName}</span></span>
                {a.invoiceStatus
                  ? <Badge value={a.invoiceStatus} label={invoiceStatusLabel[a.invoiceStatus]} />
                  : <Badge value="BOOKED" label={`Not billed yet, ${appointmentStatusLabel[a.status].toLowerCase()}`} />}
              </Link>
            </li>
          ))}
        </ul>
      </Sheet>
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
  const wards = board?.wards.map((w) => ({ ...w, patients: w.beds.filter((b) => b.status === "OCCUPIED") })).filter((w) => w.patients.length > 0) ?? [];
  return (
    <div className="space-y-6">
      <StatStrip items={[
        { label: "Patients on the wards", value: board ? board.occupied : "…" },
        { label: "Admitted today", value: board ? board.admittedToday : "…" },
        { label: "Beds to clean", value: board ? board.cleaning : "…" },
        { label: "Free beds", value: board ? board.free : "…" },
      ]} />
      <WardWatchCard />
      <OverdueDosesCard />
      <Sheet title={<>Ward round list <span lang="mr" className="ml-1.5 font-normal text-slate-600">राउंड यादी</span></>}
             aside={<Link href="/ipd" className="link inline-flex items-center gap-1.5"><BedDouble className="h-4 w-4" aria-hidden />Bed board</Link>}>
        {board && wards.length === 0 && <Empty>No patients admitted right now.</Empty>}
        {wards.map((w) => (
          <div key={w.wardId}>
            <p className="border-b border-rule bg-[#F5F8F8] px-5 py-1.5 text-xs font-semibold text-slate-600">{w.name}<span className="ml-2 font-normal">{w.patients.length} patients</span></p>
            <ul className="divide-y divide-rule">
              {w.patients.map((p) => (
                <li key={p.bedId}>
                  <Link href={`/ipd/${p.admissionId}`} className="flex items-center gap-4 px-5 py-2.5 hover:bg-brand-50/60">
                    <span className="figure w-16 text-xl">{p.code}</span>
                    <span className="min-w-0 flex-1"><span className="font-medium">{p.patientName}</span><span className="ml-2 text-sm text-slate-600">{p.age !== null ? ageGender(p.age, p.gender) : ""}</span></span>
                    <span className="hidden text-sm text-slate-600 md:block">{p.doctorName}</span>
                    <span className="w-14 rounded-full bg-brand-50 px-2 py-0.5 text-center text-xs font-semibold text-brand-700">Day {p.daysAdmitted}</span>
                  </Link>
                </li>
              ))}
            </ul>
          </div>
        ))}
      </Sheet>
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
      <DeskBar actions={[
        { href: "/lab", icon: FlaskConical, title: "Open the lab worklist", text: "Collect samples and enter results", primary: true },
      ]} />
      <StatStrip items={[
        { label: "Samples to collect", value: orders ? n("ORDERED") : "…" },
        { label: "Being tested", value: orders ? n("COLLECTED") : "…" },
        { label: "Reports released today", value: orders ? n("COMPLETED") : "…" },
        { label: "Urgent", value: orders ? <span className={urgent.length > 0 ? "text-red-700" : ""}>{urgent.length}</span> : "…" },
      ]} />
      {urgent.length > 0 && (
        <Sheet tone="alert" title={<span className="inline-flex items-center gap-2"><TriangleAlert className="h-4 w-4" aria-hidden />Urgent first</span>}
               aside={<span className="text-red-800">{urgent.length} waiting</span>}>
          <ul className="divide-y divide-rule">
            {urgent.map((o) => (
              <li key={o.id}>
                <Link href={`/lab/${o.id}`} className="flex items-center gap-4 px-5 py-2.5 text-sm hover:bg-red-50/50">
                  <span className="min-w-0 flex-1"><span className="font-semibold">{o.patientName}</span><span className="ml-2 text-slate-600">{o.tests.join(", ")}</span></span>
                  <span className="text-slate-600">{o.source === "IPD" ? <>Bed <span className="figure text-base">{o.bedCode}</span></> : "OPD"}</span>
                </Link>
              </li>
            ))}
          </ul>
        </Sheet>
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
  const items = alerts ? [...alerts.lowItems].sort((a, b) => Number(b.out) - Number(a.out) || a.onHand - b.onHand) : [];
  return (
    <div className="space-y-6">
      <DeskBar actions={[
        { href: "/pharmacy", icon: Pill, title: "Dispense prescriptions", text: "Today's prescriptions from the doctors", primary: true },
        { href: "/pharmacy", icon: PackagePlus, title: "Receive stock", text: "Add a new batch with its expiry date" },
      ]} />
      <StatStrip items={[
        { label: "Prescriptions to dispense", value: queue ? waiting.length : "…" },
        { label: "Low stock", value: alerts ? <span className={alerts.lowStock > 0 ? "text-amber-800" : ""}>{alerts.lowStock}</span> : "…" },
        { label: "Out of stock", value: alerts ? <span className={alerts.outOfStock > 0 ? "text-red-700" : ""}>{alerts.outOfStock}</span> : "…" },
        { label: "Batches expiring soon", value: alerts ? alerts.expiringSoon : "…" },
      ]} />
      <StoreAlertsCard />
      {items.length > 0 && (
        <Sheet title="Reorder soon" aside={<span className="text-slate-500">Out of stock first</span>}>
          <ul className="divide-y divide-rule text-sm">
            {items.map((s) => (
              <li key={s.medicineId} className="flex items-center gap-4 px-5 py-2">
                <span className="flex-1">{s.name}<span className="ml-2 text-xs text-slate-500">reorder at {s.reorderLevel}</span></span>
                {s.out
                  ? <span className="inline-flex items-center gap-1 rounded-full bg-red-50 px-2.5 py-0.5 text-xs font-semibold text-red-800 ring-1 ring-inset ring-red-200"><TriangleAlert className="h-3.5 w-3.5" aria-hidden />Out of stock</span>
                  : <span className="rounded-full bg-amber-50 px-2.5 py-0.5 text-xs font-semibold text-amber-900 ring-1 ring-inset ring-amber-200">{s.onHand} left</span>}
              </li>
            ))}
          </ul>
        </Sheet>
      )}
    </div>
  );
}
