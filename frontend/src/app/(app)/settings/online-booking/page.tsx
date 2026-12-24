"use client";

import { Check, Copy, ExternalLink, Printer } from "lucide-react";
import Link from "next/link";
import { useEffect, useState } from "react";
import { BookingQr, bookingUrl, isLocalAddress } from "@/components/BookingQr";
import { PageHeader } from "@/components/ui";
import { api } from "@/lib/api";
import { formatRupees } from "@/lib/format";
import { useSession } from "@/lib/session";

interface PublicDoctor {
  id: string;
  name: string;
  department: string;
  fee: number;
  opdDays: string | null;
  opdTimings: string | null;
  bookable: boolean;
  walkInAllDay: boolean;
}

export default function OnlineBookingSettings() {
  const me = useSession();
  const [url, setUrl] = useState("");
  const [local, setLocal] = useState(false);
  const [doctors, setDoctors] = useState<PublicDoctor[] | null>(null);
  const [copied, setCopied] = useState<string | null>(null);
  const [enabled, setEnabled] = useState<boolean | null>(null);
  const [saving, setSaving] = useState(false);

  useEffect(() => {
    setUrl(bookingUrl(me.hospitalCode));
    setLocal(isLocalAddress());
    api<{ enabled: boolean }>("/online-bookings/settings").then((r) => setEnabled(r.enabled)).catch(() => setEnabled(null));
    api<{ departments: { doctors: PublicDoctor[] }[] }>(`/public/hospitals/${me.hospitalCode}`)
      .then((h) => setDoctors(h.departments.flatMap((d) => d.doctors)))
      .catch(() => setDoctors([]));
  }, [me.hospitalCode]);

  const messageEn = `Book your OPD appointment at ${me.hospitalName} from your phone: ${url}`;
  const messageMr = `${me.hospitalName} येथे ओपीडी अपॉइंटमेंट आता मोबाईलवरून बुक करा: ${url}`;

  async function copy(text: string, key: string) {
    try {
      await navigator.clipboard.writeText(text);
      setCopied(key);
      setTimeout(() => setCopied(null), 2000);
    } catch {
      window.prompt("Copy this:", text);
    }
  }

  async function switchBooking(next: boolean) {
    setSaving(true);
    try {
      const r = await api<{ enabled: boolean }>("/online-bookings/settings", { method: "PUT", body: JSON.stringify({ enabled: next }) });
      setEnabled(r.enabled);
      if (r.enabled) {
        api<{ departments: { doctors: PublicDoctor[] }[] }>(`/public/hospitals/${me.hospitalCode}`)
          .then((h) => setDoctors(h.departments.flatMap((d) => d.doctors))).catch(() => setDoctors([]));
      }
    } finally {
      setSaving(false);
    }
  }

  const bookable = doctors?.filter((d) => d.bookable) ?? [];
  const notBookable = doctors?.filter((d) => !d.bookable) ?? [];

  return (
    <div className="max-w-5xl">
      <PageHeader title="Online booking"
                  subtitle="Patients book an OPD slot on their phone. Their requests appear on Appointments & queue, and reception checks them in on arrival." />

      {enabled !== null && (
        <div className={`card mb-5 flex flex-wrap items-center justify-between gap-3 ${enabled ? "" : "border-red-300"}`}>
          <p className="text-sm text-slate-700">
            {enabled
              ? "The booking page is on. Anyone with the link can ask for an OPD slot."
              : "The booking page is off. The link shows \"Hospital not found\" and nobody can book online. Bookings already made are kept."}
          </p>
          {me.role === "ADMIN" && (
            <button className={enabled ? "btn-secondary" : "btn-primary"} disabled={saving} onClick={() => switchBooking(!enabled)}>
              {enabled ? "Switch off online booking" : "Switch on online booking"}
            </button>
          )}
        </div>
      )}

      <div className="grid gap-5 lg:grid-cols-[1fr_280px]">
        <div className="space-y-5">
          <section className="card">
            <h2 className="mb-2 font-semibold">The booking link</h2>
            <div className="flex flex-wrap items-center gap-2">
              <code className="min-w-0 flex-1 truncate rounded-md bg-paper px-3 py-2 text-sm">{url}</code>
              <button className="btn-secondary" onClick={() => copy(url, "url")}>
                {copied === "url" ? <Check className="mr-1 inline h-4 w-4" /> : <Copy className="mr-1 inline h-4 w-4" />}Copy
              </button>
              <a className="btn-secondary" href={url} target="_blank" rel="noopener noreferrer">
                <ExternalLink className="mr-1 inline h-4 w-4" />Open
              </a>
            </div>
            {local && (
              <p className="mt-3 rounded-md border border-marigold-100 bg-marigold-50 px-3 py-2 text-sm text-marigold-700">
                This link starts with localhost, so it works only on this computer. Once MediCore is hosted online, the link and the
                QR code use the hospital&apos;s web address, and patients can open them from anywhere.
              </p>
            )}
            <p className="mt-3 text-sm text-slate-600">
              Put it on the hospital website as a &ldquo;Book appointment&rdquo; button, pin it in the hospital&apos;s WhatsApp,
              and print the poster for reception.
            </p>
          </section>

          <section className="card">
            <h2 className="mb-3 font-semibold">Message to share</h2>
            {[{ key: "en", label: "English", text: messageEn }, { key: "mr", label: "मराठी", text: messageMr }].map((m) => (
              <div key={m.key} className="mb-3 flex items-start gap-2 last:mb-0">
                <p className="flex-1 rounded-md bg-paper px-3 py-2 text-sm">{m.text}</p>
                <button className="btn-secondary shrink-0" onClick={() => copy(m.text, m.key)}>
                  {copied === m.key ? "Copied" : `Copy ${m.label}`}
                </button>
              </div>
            ))}
          </section>

          <section className="card">
            <h2 className="mb-1 font-semibold">Who patients can book</h2>
            <p className="mb-3 text-sm text-slate-600">
              Slots are 15 minutes, two patients per slot, up to 7 days ahead, from each doctor&apos;s OPD days and timings. To change
              them, edit the doctor under <Link href="/settings/doctors" className="text-brand-600 hover:underline">Doctors</Link>.
            </p>
            {doctors === null ? <p className="text-sm text-slate-500">Loading…</p> : (
              <table className="w-full text-left text-sm">
                <thead className="register-head">
                  <tr><th className="px-3 py-2">Doctor</th><th className="px-3 py-2">OPD</th><th className="px-3 py-2">Fee</th><th className="px-3 py-2">Online</th></tr>
                </thead>
                <tbody className="divide-y divide-rule">
                  {[...bookable, ...notBookable].map((d) => (
                    <tr key={d.id}>
                      <td className="px-3 py-2">{d.name}<p className="text-xs text-slate-500">{d.department}</p></td>
                      <td className="px-3 py-2">{d.opdDays}{d.opdTimings ? `, ${d.opdTimings}` : ""}</td>
                      <td className="px-3 py-2 tabular-nums">{formatRupees(d.fee)}</td>
                      <td className="px-3 py-2">
                        {d.bookable ? <span className="text-emerald-700">Bookable</span>
                          : d.walkInAllDay ? <span className="text-slate-500">Walk-in, 24 hours</span>
                            : <span className="text-slate-500">&ldquo;Call to book&rdquo; shown</span>}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            )}
            {notBookable.some((d) => !d.walkInAllDay) && (
              <p className="mt-3 text-xs text-slate-500">
                A doctor is offered online only when their OPD days and timings are written as days and clock times, such as
                &ldquo;Mon to Sat&rdquo; and &ldquo;10:00-14:00, 18:00-21:00&rdquo;. Visiting doctors with no fixed timings show the hospital&apos;s phone number instead.
              </p>
            )}
          </section>
        </div>

        <aside className="card h-fit text-center">
          <BookingQr url={url} className="mx-auto w-56" />
          <p className="mt-2 text-sm text-slate-600">Scan to book</p>
          <Link href="/print/booking-poster" className="btn-primary mt-4 inline-flex items-center justify-center">
            <Printer className="mr-1.5 h-4 w-4" />Print the reception poster
          </Link>
        </aside>
      </div>
    </div>
  );
}
