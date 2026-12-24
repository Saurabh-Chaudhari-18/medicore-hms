"use client";

import { Maximize, Volume2, VolumeX } from "lucide-react";
import Link from "next/link";
import { useCallback, useEffect, useRef, useState } from "react";
import { Mark } from "@/components/ui";
import { api, ApiError } from "@/lib/api";
import { marathiDate } from "@/lib/marathi";
import type { QueueBoard } from "@/lib/types";

// The waiting-room TV. It shows token numbers and doctor names only: the screen faces the public,
// so no patient name ever reaches this page (the backend leaves them out of the response).

const REFRESH_MS = 5000;

function useClock() {
  // Starts empty and fills in after the page loads, so the server-rendered page and the browser agree.
  const [now, setNow] = useState<Date | null>(null);
  useEffect(() => {
    setNow(new Date());
    const t = setInterval(() => setNow(new Date()), 1000);
    return () => clearInterval(t);
  }, []);
  return now;
}

/** Two soft notes, made in the browser, so there is no audio file to ship. */
function chime(ctx: AudioContext) {
  const start = ctx.currentTime;
  [[659.25, 0], [880, 0.22]].forEach(([freq, offset]) => {
    const osc = ctx.createOscillator();
    const gain = ctx.createGain();
    osc.type = "sine";
    osc.frequency.value = freq;
    gain.gain.setValueAtTime(0.0001, start + offset);
    gain.gain.exponentialRampToValueAtTime(0.25, start + offset + 0.02);
    gain.gain.exponentialRampToValueAtTime(0.0001, start + offset + 0.9);
    osc.connect(gain).connect(ctx.destination);
    osc.start(start + offset);
    osc.stop(start + offset + 1);
  });
}

export default function QueueDisplayPage() {
  const now = useClock();
  const [board, setBoard] = useState<QueueBoard | null>(null);
  const [problem, setProblem] = useState<"signin" | "forbidden" | "offline" | null>(null);
  const [sound, setSound] = useState(false);
  const [flash, setFlash] = useState<Record<string, number>>({});
  const previous = useRef<Record<string, number | null>>({});
  const audio = useRef<AudioContext | null>(null);

  const load = useCallback(async () => {
    try {
      const next = await api<QueueBoard>("/queue/board");
      const changed: string[] = [];
      for (const d of next.doctors) {
        const before = previous.current[d.doctorId];
        if (before !== undefined && d.nowServing !== null && d.nowServing !== before) changed.push(d.doctorId);
        previous.current[d.doctorId] = d.nowServing;
      }
      if (changed.length) {
        const stamp = Date.now();
        setFlash((f) => ({ ...f, ...Object.fromEntries(changed.map((id) => [id, stamp])) }));
        if (audio.current) chime(audio.current);
      }
      setBoard(next);
      setProblem(null);
    } catch (err) {
      if (err instanceof ApiError && err.status === 401) setProblem("signin");
      else if (err instanceof ApiError && err.status === 403) setProblem("forbidden");
      else setProblem("offline");
    }
  }, []);

  useEffect(() => {
    load();
    const t = setInterval(load, REFRESH_MS);
    return () => clearInterval(t);
  }, [load]);

  function toggleSound() {
    if (sound) {
      setSound(false);
      audio.current?.close().catch(() => undefined);
      audio.current = null;
      return;
    }
    const Ctx = window.AudioContext || (window as unknown as { webkitAudioContext: typeof AudioContext }).webkitAudioContext;
    audio.current = new Ctx();
    chime(audio.current);
    setSound(true);
  }

  if (problem === "signin" || problem === "forbidden") {
    return (
      <main className="flex min-h-screen items-center justify-center bg-brand-900 p-8 text-center text-white">
        <div>
          <p className="font-display text-3xl font-semibold">
            {problem === "signin" ? "This screen needs a signed-in reception or admin account." : "Only reception and admin accounts can open the waiting-room screen."}
          </p>
          <Link href="/login" className="mt-6 inline-block rounded-md bg-marigold-400 px-5 py-2.5 font-semibold text-ink">Sign in</Link>
        </div>
      </main>
    );
  }

  const time = now ? now.toLocaleTimeString("en-IN", { hour: "numeric", minute: "2-digit", hour12: true, timeZone: "Asia/Kolkata" }) : "";
  const date = now ? now.toLocaleDateString("en-IN", { weekday: "long", day: "numeric", month: "long", timeZone: "Asia/Kolkata" }) : "";
  const dateMr = now ? marathiDate(now) : "";
  const doctors = board?.doctors ?? [];
  const cols = doctors.length <= 4 ? "lg:grid-cols-2" : "lg:grid-cols-2 2xl:grid-cols-3";

  return (
    <main className="flex min-h-screen flex-col bg-brand-900 text-white">
      <header className="flex items-center justify-between gap-6 border-b-4 border-marigold-400 bg-brand-800 px-10 py-5">
        <div className="flex min-w-0 items-center gap-4">
          <Mark size={52} />
          <div className="min-w-0">
            <p className="truncate font-display text-[28px] font-semibold leading-tight">{board?.hospitalName ?? "OPD"}</p>
            <p className="text-lg text-brand-100">
              OPD queue <span lang="mr" className="ml-1">ओपीडी रांग</span>
              <span className="ml-4 text-brand-100/80">{date}</span><span lang="mr" className="ml-3 text-brand-100/80">{dateMr}</span>
            </p>
          </div>
        </div>
        <div className="flex items-center gap-6">
          <p className="font-condensed text-[56px] font-semibold leading-none tabular-nums [font-stretch:80%]" aria-label="Time">{time}</p>
          <div className="flex gap-2 opacity-60 hover:opacity-100 focus-within:opacity-100">
            <button onClick={toggleSound} className="rounded-md border border-white/20 p-2.5 hover:bg-white/10"
                    aria-label={sound ? "Turn the chime off" : "Turn the chime on"} title={sound ? "Chime on" : "Chime off"}>
              {sound ? <Volume2 className="h-5 w-5" /> : <VolumeX className="h-5 w-5" />}
            </button>
            <button onClick={() => document.documentElement.requestFullscreen?.().catch(() => undefined)}
                    className="rounded-md border border-white/20 p-2.5 hover:bg-white/10" aria-label="Full screen" title="Full screen">
              <Maximize className="h-5 w-5" />
            </button>
          </div>
        </div>
      </header>

      {problem === "offline" && (
        <p className="bg-red-800 px-10 py-2 text-base font-medium">Connection lost. Showing the last known queue and retrying every few seconds.</p>
      )}

      <section className={`grid flex-1 content-start gap-5 px-10 py-7 ${cols}`} aria-live="polite">
        {board && doctors.length === 0 && (
          <p className="col-span-full mt-20 text-center text-3xl text-brand-100">
            The OPD queue opens with the first token of the day.
            <span lang="mr" className="mt-3 block text-2xl">दिवसाच्या पहिल्या टोकनपासून रांग सुरू होईल.</span>
          </p>
        )}
        {doctors.map((d) => {
          const flashing = flash[d.doctorId] && Date.now() - flash[d.doctorId] < 8000;
          return (
            <article key={d.doctorId}
                     className={`flex flex-col overflow-hidden rounded-lg border-2 bg-brand-800 transition-colors duration-700 ${flashing ? "border-marigold-400" : "border-white/10"}`}>
              <div className="border-b border-white/10 px-7 py-4">
                <p className="font-display text-[30px] font-semibold leading-tight">{d.doctorName}</p>
                <p className="text-lg text-brand-100">{d.departmentName}</p>
              </div>
              <div className="flex flex-1 flex-wrap items-center gap-x-8 gap-y-5 px-7 py-6">
                <div>
                  <p className="text-lg text-brand-100">Now serving <span lang="mr" className="ml-1">आता तपासणी</span></p>
                  {d.nowServing !== null ? (
                    <p className={`token-lg mt-2 h-32 min-w-40 px-6 text-[108px] tabular-nums 2xl:h-40 2xl:min-w-48 2xl:text-[136px] ${flashing ? "animate-pulse" : ""}`}>{d.nowServing}</p>
                  ) : (
                    <p className="mt-2 flex h-32 min-w-40 flex-col items-center justify-center rounded-lg border-2 border-dashed border-white/20 px-6 text-xl text-brand-100">
                      Please wait<span lang="mr" className="text-lg">कृपया थांबा</span>
                    </p>
                  )}
                </div>
                <div className="min-w-0 flex-1">
                  <p className="text-lg text-brand-100">Next <span lang="mr" className="ml-1">पुढील</span></p>
                  <div className="mt-2 flex flex-wrap gap-3">
                    {d.next.length === 0 && <span className="text-xl text-brand-100">No one waiting</span>}
                    {d.next.map((n) => (
                      <span key={n} className="token h-16 min-w-[4.5rem] bg-white/15 px-3 text-[48px] text-white">{n}</span>
                    ))}
                  </div>
                  {d.waiting > d.next.length && <p className="mt-3 text-lg text-brand-100">and {d.waiting - d.next.length} more waiting</p>}
                </div>
              </div>
            </article>
          );
        })}
      </section>

      <footer className="flex items-center justify-between gap-6 bg-brand-800 px-10 py-4 text-xl text-brand-100">
        <p>Please wait for your token number to be called.</p>
        <p lang="mr">कृपया आपला टोकन क्रमांक पुकारला जाईपर्यंत प्रतीक्षा करा.</p>
      </footer>
    </main>
  );
}
