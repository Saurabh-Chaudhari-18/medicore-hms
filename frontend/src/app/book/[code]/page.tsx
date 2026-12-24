"use client";

import { ArrowLeft, Check, ChevronRight, Phone, Search, Siren } from "lucide-react";
import { useParams } from "next/navigation";
import { FormEvent, useCallback, useEffect, useMemo, useState } from "react";
import { api, ApiError } from "@/lib/api";
import {
  bookingText, dayLabel, departmentName, type Lang, longDate, opdDaysText, slotLabel, slotPart, slotWithPart,
} from "@/lib/bookingText";
import { formatRupees, todayIST } from "@/lib/format";

// The hospital's public booking page. Patients open it on their phone from the hospital's website,
// a WhatsApp message or the QR poster at reception. No sign-in, no app to install.

interface PublicDoctor {
  id: string;
  name: string;
  qualification: string | null;
  department: string;
  fee: number;
  opdDays: string | null;
  opdTimings: string | null;
  bookable: boolean;
  walkInAllDay: boolean;
}
interface PublicHospital {
  code: string;
  name: string;
  city: string | null;
  address: string | null;
  phone: string | null;
  bookingDays: number;
  departments: { name: string; doctors: PublicDoctor[] }[];
}
interface DayView { date: string; open: boolean; free: number; slots: { time: string; free: number }[] }
interface Confirmation {
  reference: string;
  status: "BOOKED" | "ARRIVED" | "CANCELLED";
  patientName: string;
  doctorName: string;
  departmentName: string;
  date: string;
  time: string;
  fee: number;
  hospitalName: string;
  hospitalAddress: string | null;
  hospitalPhone: string | null;
  tokenNumber: number | null;
}
type Gender = "MALE" | "FEMALE" | "OTHER";

const LANG_KEY = "medicore.booking.lang";

function telHref(phone: string | null | undefined) {
  return phone ? `tel:${phone.replace(/[^0-9+]/g, "")}` : undefined;
}

function errorText(err: unknown, lang: Lang): string {
  const e = bookingText[lang].errors;
  if (err instanceof ApiError) {
    if (err.status === 429) return e.TOO_MANY;
    const code = typeof err.body?.code === "string" ? err.body.code : "";
    if (code in e) return e[code as keyof typeof e];
  }
  return e.generic;
}

export default function BookingPage() {
  const params = useParams<{ code: string }>();
  const code = String(params.code ?? "").toUpperCase();
  const [lang, setLang] = useState<Lang>("en");
  const t = bookingText[lang];

  const [hospital, setHospital] = useState<PublicHospital | null>(null);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [doctor, setDoctor] = useState<PublicDoctor | null>(null);
  const [days, setDays] = useState<DayView[] | null>(null);
  const [day, setDay] = useState<string | null>(null);
  const [time, setTime] = useState<string | null>(null);
  const [step, setStep] = useState<0 | 1 | 2 | 3>(0);
  const [done, setDone] = useState<Confirmation | null>(null);
  const [manageOpen, setManageOpen] = useState(false);
  const today = todayIST();

  useEffect(() => {
    try {
      const saved = window.localStorage.getItem(LANG_KEY);
      if (saved === "en" || saved === "mr") setLang(saved);
      else if (navigator.language?.toLowerCase().startsWith("mr")) setLang("mr");
    } catch {
      /* private browsing: keep English */
    }
  }, []);

  useEffect(() => {
    document.documentElement.lang = lang === "mr" ? "mr-IN" : "en-IN";
    try {
      window.localStorage.setItem(LANG_KEY, lang);
    } catch {
      /* ignore */
    }
  }, [lang]);

  useEffect(() => {
    api<PublicHospital>(`/public/hospitals/${encodeURIComponent(code)}`)
      .then((h) => {
        setHospital(h);
        document.title = `Book an appointment · ${h.name}`;
      })
      .catch((err) => setLoadError(err instanceof ApiError && err.status === 404 ? "HOSPITAL_NOT_FOUND" : "generic"));
  }, [code]);

  const loadDays = useCallback((d: PublicDoctor) => {
    setDays(null);
    api<{ days: DayView[] }>(`/public/hospitals/${encodeURIComponent(code)}/doctors/${d.id}/availability`)
      .then((a) => {
        setDays(a.days);
        setDay((current) => current && a.days.some((x) => x.date === current && x.free > 0)
          ? current
          : a.days.find((x) => x.free > 0)?.date ?? a.days[0]?.date ?? null);
      })
      .catch(() => setDays([]));
  }, [code]);

  function pickDoctor(d: PublicDoctor) {
    setDoctor(d);
    setTime(null);
    setDay(null);
    loadDays(d);
    setStep(1);
    window.scrollTo({ top: 0, behavior: "smooth" });
  }

  function restart() {
    setDone(null);
    setDoctor(null);
    setDays(null);
    setDay(null);
    setTime(null);
    setStep(0);
    window.scrollTo({ top: 0 });
  }

  if (loadError) {
    return (
      <Shell lang={lang} setLang={setLang}>
        <p className="rounded-lg border border-red-200 bg-red-50 p-4 text-base text-red-800">
          {t.errors[loadError as keyof typeof t.errors] as string}
        </p>
      </Shell>
    );
  }
  if (!hospital) {
    return <Shell lang={lang} setLang={setLang}><p className="py-10 text-center text-slate-500">{t.loading}</p></Shell>;
  }

  return (
    <Shell lang={lang} setLang={setLang} hospital={hospital}>
      {done ? (
        <Confirmed booking={done} lang={lang} code={code} onAnother={restart} />
      ) : (
        <>
          <div className="mb-5">
            <h1 className="font-display text-[30px] font-semibold leading-tight text-ink">{t.pageTitle}</h1>
            <p className="mt-1 text-base text-slate-600">{t.pageLead}</p>
          </div>
          <Steps current={step} labels={t.steps} />

          {step === 0 && <DoctorList hospital={hospital} lang={lang} onPick={pickDoctor} />}

          {step === 1 && doctor && (
            <section aria-labelledby="time-heading">
              <SelectedDoctor doctor={doctor} lang={lang} onChange={() => setStep(0)} />
              <h2 id="time-heading" className="mb-3 mt-6 text-lg font-semibold text-ink">{t.chooseTime}</h2>
              {days === null ? (
                <p className="py-6 text-slate-500">{t.loading}</p>
              ) : (
                <TimePicker days={days} day={day} time={time} lang={lang} today={today}
                            onDay={(d) => { setDay(d); setTime(null); }} onTime={setTime} />
              )}
              <div className="mt-6 flex gap-3">
                <button type="button" className="h-12 rounded-lg border border-rule bg-white px-4 text-base font-medium text-ink"
                        onClick={() => setStep(0)}>
                  <ArrowLeft className="mr-1 inline h-4 w-4" aria-hidden />{t.back}
                </button>
                <button type="button" disabled={!time}
                        className="h-12 flex-1 rounded-lg bg-brand-600 px-4 text-base font-semibold text-white disabled:bg-slate-300"
                        onClick={() => { setStep(2); window.scrollTo({ top: 0, behavior: "smooth" }); }}>
                  {time && day ? `${dayLabel(day, lang, today).top}, ${slotWithPart(time, lang)}` : t.chooseTime}
                  <ChevronRight className="ml-1 inline h-5 w-5" aria-hidden />
                </button>
              </div>
            </section>
          )}

          {step === 2 && doctor && day && time && (
            <DetailsForm code={code} doctor={doctor} day={day} time={time} lang={lang}
                         onBack={() => setStep(1)}
                         onSlotGone={() => { setTime(null); loadDays(doctor); setStep(1); }}
                         onDone={(c) => { setDone(c); window.scrollTo({ top: 0 }); }} />
          )}
        </>
      )}

      <div className="mt-10 border-t border-rule pt-5">
        {manageOpen ? (
          <ManageBooking code={code} lang={lang} onClose={() => setManageOpen(false)} />
        ) : (
          <button type="button" className="inline-flex items-center gap-2 text-base font-medium text-brand-600"
                  onClick={() => setManageOpen(true)}>
            <Search className="h-4 w-4" aria-hidden />{t.manage}
          </button>
        )}
      </div>

      <p className="mt-8 flex gap-2 rounded-lg bg-red-50 p-3 text-sm text-red-900">
        <Siren className="mt-0.5 h-4 w-4 shrink-0" aria-hidden />
        <span>
          {t.emergency}{" "}
          {hospital.phone && <a href={telHref(hospital.phone)} className="font-semibold underline">{hospital.phone}</a>}.
        </span>
      </p>
    </Shell>
  );
}

function Shell({ children, lang, setLang, hospital }: {
  children: React.ReactNode;
  lang: Lang;
  setLang: (l: Lang) => void;
  hospital?: PublicHospital;
}) {
  const t = bookingText[lang];
  return (
    <div className="min-h-screen bg-paper">
      <header className="border-b-4 border-marigold-400 bg-brand-800 text-white">
        <div className="mx-auto flex max-w-xl items-start justify-between gap-3 px-4 pb-5 pt-4">
          <div className="min-w-0">
            <p className="font-display text-xl font-semibold leading-tight">{hospital?.name ?? ""}</p>
            {hospital?.address && <p className="mt-1 text-sm leading-snug text-brand-100">{hospital.address}</p>}
          </div>
          <div className="flex shrink-0 flex-col items-end gap-2">
            <div role="group" aria-label="Language" className="flex overflow-hidden rounded-md ring-1 ring-white/30">
              {(["en", "mr"] as const).map((l) => (
                <button key={l} type="button" onClick={() => setLang(l)} aria-pressed={lang === l}
                        className={`px-2.5 py-1 text-sm ${lang === l ? "bg-white font-semibold text-ink" : "text-brand-100 hover:text-white"}`}>
                  {l === "en" ? "English" : "मराठी"}
                </button>
              ))}
            </div>
            {hospital?.phone && (
              <a href={telHref(hospital.phone)}
                 className="inline-flex items-center gap-1.5 rounded-md bg-marigold-400 px-2.5 py-1 text-sm font-semibold text-ink">
                <Phone className="h-3.5 w-3.5" aria-hidden />{t.call}
              </a>
            )}
          </div>
        </div>
      </header>
      <main className="mx-auto max-w-xl px-4 pb-12 pt-6">{children}</main>
      <footer className="pb-8 text-center text-xs text-slate-500">MediCore HMS</footer>
    </div>
  );
}

function Steps({ current, labels }: { current: number; labels: readonly string[] }) {
  return (
    <ol className="mb-6 grid grid-cols-3 gap-2" aria-label="Steps">
      {labels.map((label, i) => {
        const state = i < current ? "done" : i === current ? "now" : "next";
        return (
          <li key={label} aria-current={state === "now" ? "step" : undefined}>
            <div className={`h-1.5 rounded-full ${state === "next" ? "bg-rule" : "bg-brand-600"}`} />
            <p className={`mt-1.5 text-sm ${state === "now" ? "font-semibold text-ink" : "text-slate-500"}`}>
              {i + 1}. {label}
            </p>
          </li>
        );
      })}
    </ol>
  );
}

function DoctorList({ hospital, lang, onPick }: { hospital: PublicHospital; lang: Lang; onPick: (d: PublicDoctor) => void }) {
  const t = bookingText[lang];
  return (
    <section aria-labelledby="doctor-heading">
      <h2 id="doctor-heading" className="sr-only">{t.chooseDoctor}</h2>
      <div className="space-y-6">
        {hospital.departments.map((dept) => (
          <div key={dept.name}>
            <h3 className="mb-2 text-base font-semibold text-ink">
              {departmentName(dept.name, lang)}
              {lang === "mr" && departmentName(dept.name, lang) !== dept.name && (
                <span className="ml-1.5 text-sm font-normal text-slate-500">{dept.name}</span>
              )}
            </h3>
            <ul className="space-y-2">
              {dept.doctors.map((d) => (
                <li key={d.id}>
                  {d.bookable ? (
                    <button type="button" onClick={() => onPick(d)}
                            className="flex w-full items-center gap-3 rounded-lg border border-rule bg-white p-4 text-left transition-colors hover:border-brand-500 focus-visible:outline focus-visible:outline-2 focus-visible:outline-brand-600">
                      <DoctorInfo d={d} lang={lang} />
                      <ChevronRight className="h-5 w-5 shrink-0 text-brand-600" aria-hidden />
                    </button>
                  ) : (
                    <div className="rounded-lg border border-dashed border-rule bg-white/60 p-4">
                      <DoctorInfo d={d} lang={lang} />
                      <p className="mt-2 text-sm text-slate-600">
                        {d.walkInAllDay ? t.walkIn : (
                          <a href={telHref(hospital.phone)} className="inline-flex items-center gap-1.5 font-medium text-brand-600">
                            <Phone className="h-3.5 w-3.5" aria-hidden />{t.callToBook}
                          </a>
                        )}
                      </p>
                    </div>
                  )}
                </li>
              ))}
            </ul>
          </div>
        ))}
      </div>
    </section>
  );
}

function DoctorInfo({ d, lang }: { d: PublicDoctor; lang: Lang }) {
  const t = bookingText[lang];
  const visiting = !d.bookable && !d.walkInAllDay;
  return (
    <div className="min-w-0 flex-1">
      <div className="flex items-baseline justify-between gap-3">
        <p className="text-lg font-semibold text-ink">{d.name}</p>
        <p className="shrink-0 text-base font-semibold text-ink">{formatRupees(d.fee)}</p>
      </div>
      {d.qualification && <p className="text-sm text-slate-600">{d.qualification}</p>}
      <p className="mt-1 text-sm text-slate-500">
        {visiting ? t.visiting : `${t.opd}: ${opdDaysText(d.opdDays, lang)}${d.walkInAllDay ? "" : `, ${d.opdTimings ?? ""}`}`}
      </p>
    </div>
  );
}

function SelectedDoctor({ doctor, lang, onChange }: { doctor: PublicDoctor; lang: Lang; onChange: () => void }) {
  const t = bookingText[lang];
  return (
    <div className="flex items-center gap-3 rounded-lg border border-rule bg-white p-4">
      <div className="min-w-0 flex-1">
        <p className="text-sm text-slate-500">{departmentName(doctor.department, lang)}</p>
        <p className="text-lg font-semibold text-ink">{doctor.name}</p>
        <p className="text-sm text-slate-600">{t.fee} {formatRupees(doctor.fee)}</p>
      </div>
      <button type="button" onClick={onChange} className="text-base font-medium text-brand-600">{t.change}</button>
    </div>
  );
}

function TimePicker({ days, day, time, lang, today, onDay, onTime }: {
  days: DayView[];
  day: string | null;
  time: string | null;
  lang: Lang;
  today: string;
  onDay: (d: string) => void;
  onTime: (t: string) => void;
}) {
  const t = bookingText[lang];
  const current = days.find((d) => d.date === day);
  const groups = useMemo(() => {
    const out: Record<"morning" | "afternoon" | "evening", { time: string; free: number }[]> = { morning: [], afternoon: [], evening: [] };
    for (const s of current?.slots ?? []) out[slotPart(s.time)].push(s);
    return out;
  }, [current]);

  return (
    <div>
      <div className="-mx-4 flex gap-2 overflow-x-auto px-4 pb-2" role="listbox" aria-label={t.chooseTime}>
        {days.map((d) => {
          const label = dayLabel(d.date, lang, today);
          const selected = d.date === day;
          const unavailable = !d.open || d.free === 0;
          return (
            <button key={d.date} type="button" role="option" aria-selected={selected} onClick={() => onDay(d.date)}
                    className={`flex w-[76px] shrink-0 flex-col items-center rounded-lg border px-2 py-2.5 ${
                      selected ? "border-brand-800 bg-brand-800 text-white" : unavailable ? "border-rule bg-white/60 text-slate-400" : "border-rule bg-white text-ink"
                    }`}>
              <span className="text-sm font-semibold">{label.top}</span>
              <span className="text-sm">{label.bottom}</span>
              <span className={`mt-1 text-xs ${selected ? "text-brand-100" : unavailable ? "" : "text-emerald-700"}`}>
                {!d.open ? t.closed : d.free === 0 ? t.full : t.free(d.free)}
              </span>
            </button>
          );
        })}
      </div>

      {current && (current.slots.length === 0 || current.free === 0) ? (
        <p className="mt-4 rounded-lg bg-white p-4 text-base text-slate-600">{t.noSlots}</p>
      ) : (
        (["morning", "afternoon", "evening"] as const).map((part) => groups[part].length > 0 && (
          <div key={part} className="mt-5">
            <h3 className="mb-2 text-sm font-medium text-slate-600">{t[part]}</h3>
            <div className="grid grid-cols-4 gap-2">
              {groups[part].map((s) => {
                const selected = s.time === time;
                return (
                  <button key={s.time} type="button" disabled={s.free === 0} onClick={() => onTime(s.time)}
                          aria-pressed={selected}
                          aria-label={`${slotWithPart(s.time, lang)}${s.free === 0 ? `, ${t.full}` : ""}`}
                          className={`h-12 rounded-lg border text-base font-medium tabular-nums ${
                            selected ? "border-brand-600 bg-brand-600 text-white"
                              : s.free === 0 ? "border-rule bg-paper text-slate-400 line-through"
                                : "border-rule bg-white text-ink hover:border-brand-500"
                          }`}>
                    {slotLabel(s.time)}
                  </button>
                );
              })}
            </div>
          </div>
        ))
      )}
    </div>
  );
}

function DetailsForm({ code, doctor, day, time, lang, onBack, onSlotGone, onDone }: {
  code: string;
  doctor: PublicDoctor;
  day: string;
  time: string;
  lang: Lang;
  onBack: () => void;
  onSlotGone: () => void;
  onDone: (c: Confirmation) => void;
}) {
  const t = bookingText[lang];
  const [name, setName] = useState("");
  const [phone, setPhone] = useState("");
  const [age, setAge] = useState("");
  const [gender, setGender] = useState<Gender | "">("");
  const [reason, setReason] = useState("");
  const [consent, setConsent] = useState(false);
  const [website, setWebsite] = useState("");
  const [errors, setErrors] = useState<Record<string, string>>({});
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  async function submit(e: FormEvent) {
    e.preventDefault();
    const found: Record<string, string> = {};
    const ageNumber = Number(age);
    if (name.trim().length < 2) found.name = t.errors.name;
    if (!/^[6-9][0-9]{9}$/.test(phone)) found.phone = t.errors.phone;
    if (age === "" || !Number.isInteger(ageNumber) || ageNumber < 0 || ageNumber > 120) found.age = t.errors.age;
    if (!gender) found.gender = t.errors.gender;
    if (!consent) found.consent = t.errors.consent;
    setErrors(found);
    setError(null);
    if (Object.keys(found).length > 0) return;

    setBusy(true);
    try {
      const confirmation = await api<Confirmation>(`/public/hospitals/${encodeURIComponent(code)}/bookings`, {
        method: "POST",
        body: JSON.stringify({
          doctorId: doctor.id, date: day, time, name: name.trim(), phone, age: ageNumber, gender,
          reason: reason.trim() || null, language: lang, consent, website,
        }),
      });
      onDone(confirmation);
    } catch (err) {
      const code = err instanceof ApiError && typeof err.body?.code === "string" ? err.body.code : "";
      if (code === "SLOT_FULL" || code === "SLOT_NOT_OFFERED") {
        window.alert(errorText(err, lang));
        onSlotGone();
        return;
      }
      if (err instanceof ApiError && err.fields) {
        const mapped: Record<string, string> = {};
        for (const key of Object.keys(err.fields)) {
          if (key in t.errors) mapped[key] = t.errors[key as keyof typeof t.errors] as string;
        }
        setErrors(mapped);
      }
      setError(errorText(err, lang));
      setBusy(false);
    }
  }

  const fieldClass = "mt-1 block h-12 w-full rounded-lg border border-rule bg-white px-3 text-base text-ink focus:border-brand-500 focus:outline-none focus:ring-2 focus:ring-brand-100";

  return (
    <form onSubmit={submit} noValidate>
      <div className="rounded-lg border border-rule bg-white p-4">
        <p className="text-sm text-slate-500">{departmentName(doctor.department, lang)}</p>
        <p className="text-lg font-semibold text-ink">{doctor.name}</p>
        <p className="mt-1 text-base text-ink">{longDate(day, lang)}, {slotWithPart(time, lang)}</p>
        <button type="button" onClick={onBack} className="mt-2 text-sm font-medium text-brand-600">{t.change}</button>
      </div>

      <h2 className="mb-3 mt-6 text-lg font-semibold text-ink">{t.yourDetails}</h2>
      {error && <p role="alert" className="mb-4 rounded-lg border border-red-200 bg-red-50 p-3 text-base text-red-800">{error}</p>}

      <div className="space-y-4">
        <label className="block">
          <span className="text-base font-medium text-ink">{t.name}</span>
          <input className={fieldClass} value={name} onChange={(e) => setName(e.target.value)} autoComplete="name"
                 placeholder={t.namePlaceholder} maxLength={200} aria-invalid={!!errors.name} />
          {errors.name && <span className="mt-1 block text-sm text-red-700">{errors.name}</span>}
        </label>
        <label className="block">
          <span className="text-base font-medium text-ink">{t.phone}</span>
          <div className="relative">
            <span className="pointer-events-none absolute left-3 top-1/2 mt-0.5 -translate-y-1/2 text-base text-slate-500">+91</span>
            <input className={`${fieldClass} pl-12 tabular-nums`} value={phone} inputMode="numeric" autoComplete="tel-national"
                   onChange={(e) => setPhone(e.target.value.replace(/\D/g, "").slice(0, 10))} aria-invalid={!!errors.phone} />
          </div>
          {errors.phone ? <span className="mt-1 block text-sm text-red-700">{errors.phone}</span>
            : <span className="mt-1 block text-sm text-slate-500">{t.phoneHint}</span>}
        </label>
        <div className="grid grid-cols-[110px_1fr] gap-3">
          <label className="block">
            <span className="text-base font-medium text-ink">{t.age}</span>
            <input className={`${fieldClass} tabular-nums`} value={age} inputMode="numeric"
                   onChange={(e) => setAge(e.target.value.replace(/\D/g, "").slice(0, 3))} aria-invalid={!!errors.age} />
          </label>
          <fieldset>
            <legend className="text-base font-medium text-ink">{t.gender}</legend>
            <div className="mt-1 grid grid-cols-3 gap-1.5">
              {(["MALE", "FEMALE", "OTHER"] as const).map((g) => (
                <button key={g} type="button" aria-pressed={gender === g} onClick={() => setGender(g)}
                        className={`h-12 rounded-lg border text-base ${gender === g ? "border-brand-600 bg-brand-600 font-semibold text-white" : "border-rule bg-white text-ink"}`}>
                  {g === "MALE" ? t.male : g === "FEMALE" ? t.female : t.other}
                </button>
              ))}
            </div>
          </fieldset>
        </div>
        {(errors.age || errors.gender) && (
          <p className="-mt-2 text-sm text-red-700">{[errors.age, errors.gender].filter(Boolean).join(" · ")}</p>
        )}
        <label className="block">
          <span className="text-base font-medium text-ink">{t.reason}</span>
          <input className={fieldClass} value={reason} onChange={(e) => setReason(e.target.value)} maxLength={300}
                 placeholder={t.reasonPlaceholder} />
        </label>
        {/* Hidden from people; robots that fill every box fill this one too. */}
        <input type="text" name="website" tabIndex={-1} autoComplete="off" aria-hidden className="hidden"
               value={website} onChange={(e) => setWebsite(e.target.value)} />
        <label className="flex gap-3 rounded-lg bg-white p-3">
          <input type="checkbox" className="mt-1 h-5 w-5 shrink-0 accent-brand-600" checked={consent}
                 onChange={(e) => setConsent(e.target.checked)} />
          <span className="text-base text-ink">{t.consent}</span>
        </label>
        {errors.consent && <p className="-mt-2 text-sm text-red-700">{errors.consent}</p>}
      </div>

      <div className="mt-6 flex gap-3">
        <button type="button" onClick={onBack} className="h-12 rounded-lg border border-rule bg-white px-4 text-base font-medium text-ink">
          <ArrowLeft className="mr-1 inline h-4 w-4" aria-hidden />{t.back}
        </button>
        <button type="submit" disabled={busy}
                className="h-12 flex-1 rounded-lg bg-brand-600 px-4 text-base font-semibold text-white disabled:opacity-60">
          {busy ? t.booking : t.confirm}
        </button>
      </div>
    </form>
  );
}

function Confirmed({ booking, lang, code, onAnother }: { booking: Confirmation; lang: Lang; code: string; onAnother: () => void }) {
  const t = bookingText[lang];
  const when = `${longDate(booking.date, lang)}, ${slotWithPart(booking.time, lang)}`;
  const shareText = [
    booking.hospitalName,
    `${t.bookingNumber}: ${booking.reference}`,
    `${booking.doctorName}, ${when}`,
    booking.hospitalAddress ?? "",
    typeof window !== "undefined" ? `${window.location.origin}/book/${code}` : "",
  ].filter(Boolean).join("\n");

  return (
    <section aria-live="polite">
      <div className="flex items-center gap-2 text-emerald-700">
        <span className="flex h-7 w-7 items-center justify-center rounded-full bg-emerald-600 text-white"><Check className="h-4 w-4" aria-hidden /></span>
        <h1 className="font-display text-[26px] font-semibold text-ink">{t.confirmed}</h1>
      </div>
      <BookingCard booking={booking} lang={lang} />
      <p className="mt-4 text-base text-slate-700">{t.showAtDesk}</p>
      <div className="mt-6 flex flex-col gap-3">
        <a href={`https://wa.me/?text=${encodeURIComponent(shareText)}`} target="_blank" rel="noopener noreferrer"
           className="flex h-12 items-center justify-center rounded-lg bg-[#1F8A4C] text-base font-semibold text-white">
          {t.share}
        </a>
        <button type="button" onClick={onAnother} className="h-12 rounded-lg border border-rule bg-white text-base font-medium text-ink">
          {t.bookAnother}
        </button>
      </div>
    </section>
  );
}

function BookingCard({ booking, lang }: { booking: Confirmation; lang: Lang }) {
  const t = bookingText[lang];
  const cancelled = booking.status === "CANCELLED";
  return (
    <div className={`mt-4 overflow-hidden rounded-2xl border ${cancelled ? "border-rule bg-white" : "border-marigold-400 bg-white"}`}>
      <div className={`px-5 py-4 ${cancelled ? "bg-paper" : "bg-marigold-50"}`}>
        <p className="text-sm text-marigold-700">{t.bookingNumber}</p>
        <p className={`font-condensed text-[40px] font-bold leading-none tracking-[0.12em] ${cancelled ? "text-slate-400 line-through" : "text-ink"}`}>
          {booking.reference}
        </p>
        {cancelled && <p className="mt-2 text-base font-semibold text-red-700">{t.cancelled}</p>}
        {booking.status === "ARRIVED" && (
          <p className="mt-2 text-base font-semibold text-emerald-700">
            {t.arrived}{booking.tokenNumber ? ` · ${t.token} ${booking.tokenNumber}` : ""}
          </p>
        )}
      </div>
      <dl className="divide-y divide-rule px-5 text-base">
        <div className="py-3"><dt className="text-sm text-slate-500">{departmentName(booking.departmentName, lang)}</dt><dd className="font-semibold text-ink">{booking.doctorName}</dd></div>
        <div className="py-3"><dd className="font-semibold text-ink">{longDate(booking.date, lang)}</dd><dd className="text-ink">{slotWithPart(booking.time, lang)}</dd></div>
        <div className="py-3"><dt className="text-sm text-slate-500">{t.name}</dt><dd className="text-ink">{booking.patientName}</dd></div>
        <div className="flex items-baseline justify-between py-3"><dt className="text-sm text-slate-500">{t.payAtHospital}</dt><dd className="font-semibold text-ink">{formatRupees(booking.fee)}</dd></div>
      </dl>
    </div>
  );
}

function ManageBooking({ code, lang, onClose }: { code: string; lang: Lang; onClose: () => void }) {
  const t = bookingText[lang];
  const [reference, setReference] = useState("");
  const [phone, setPhone] = useState("");
  const [found, setFound] = useState<Confirmation | null>(null);
  const [confirming, setConfirming] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  async function call(path: "lookup" | "cancel") {
    setBusy(true);
    setError(null);
    try {
      const result = await api<Confirmation>(
        `/public/hospitals/${encodeURIComponent(code)}/bookings/${encodeURIComponent(reference.trim().toUpperCase())}/${path}`,
        { method: "POST", body: JSON.stringify({ phone }) });
      setFound(result);
      setConfirming(false);
    } catch (err) {
      setError(errorText(err, lang));
    } finally {
      setBusy(false);
    }
  }

  function submit(e: FormEvent) {
    e.preventDefault();
    if (!/^[6-9][0-9]{9}$/.test(phone)) {
      setError(t.errors.phone);
      return;
    }
    call("lookup");
  }

  const fieldClass = "mt-1 block h-12 w-full rounded-lg border border-rule bg-white px-3 text-base text-ink focus:border-brand-500 focus:outline-none focus:ring-2 focus:ring-brand-100";
  return (
    <section aria-labelledby="manage-heading">
      <div className="flex items-baseline justify-between">
        <h2 id="manage-heading" className="text-lg font-semibold text-ink">{t.manage}</h2>
        <button type="button" onClick={onClose} className="text-sm text-slate-500">✕</button>
      </div>
      <p className="mt-1 text-base text-slate-600">{t.manageLead}</p>
      {error && <p role="alert" className="mt-3 rounded-lg border border-red-200 bg-red-50 p-3 text-base text-red-800">{error}</p>}
      <form onSubmit={submit} className="mt-3 grid grid-cols-2 gap-3">
        <label className="block">
          <span className="text-base font-medium text-ink">{t.bookingNumber}</span>
          <input className={`${fieldClass} font-condensed uppercase tracking-widest`} value={reference} maxLength={10}
                 onChange={(e) => setReference(e.target.value.replace(/[^a-zA-Z0-9]/g, ""))} autoCapitalize="characters" />
        </label>
        <label className="block">
          <span className="text-base font-medium text-ink">{t.phone}</span>
          <input className={`${fieldClass} tabular-nums`} value={phone} inputMode="numeric"
                 onChange={(e) => setPhone(e.target.value.replace(/\D/g, "").slice(0, 10))} />
        </label>
        <button type="submit" disabled={busy || reference.length < 4}
                className="col-span-2 h-12 rounded-lg bg-brand-800 text-base font-semibold text-white disabled:opacity-50">
          {t.find}
        </button>
      </form>
      {found && (
        <>
          <BookingCard booking={found} lang={lang} />
          {found.status === "BOOKED" && (
            confirming ? (
              <div className="mt-3 flex gap-3">
                <button type="button" disabled={busy} onClick={() => call("cancel")}
                        className="h-12 flex-1 rounded-lg bg-red-700 text-base font-semibold text-white">{t.cancelSure}</button>
                <button type="button" onClick={() => setConfirming(false)}
                        className="h-12 flex-1 rounded-lg border border-rule bg-white text-base text-ink">{t.keep}</button>
              </div>
            ) : (
              <button type="button" onClick={() => setConfirming(true)}
                      className="mt-3 h-12 w-full rounded-lg border border-red-300 bg-white text-base font-medium text-red-700">
                {t.cancelBooking}
              </button>
            )
          )}
        </>
      )}
    </section>
  );
}
