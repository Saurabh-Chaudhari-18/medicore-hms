"use client";

import { DEFAULT_THEME, setTheme, themeNames, useTheme, type UiTheme } from "@/lib/theme";

/** Choose the screen design for this browser. The other design is kept so the hospital can go back at any time. */
export function DesignSwitch() {
  const theme = useTheme();
  const options: UiTheme[] = ["register", "classic"];
  return (
    <fieldset className="card mt-6 space-y-3">
      <legend className="sr-only">Screen design</legend>
      <div>
        <h2 className="text-sm font-semibold text-slate-700">Screen design <span lang="mr" className="font-normal">स्क्रीनची रचना</span></h2>
        <p className="mt-0.5 text-xs text-slate-600">Only changes how MediCore looks on this computer. Nothing in the records changes.</p>
      </div>
      {options.map((t) => (
        <label key={t} className={`flex cursor-pointer items-start gap-3 rounded border px-3 py-2.5 ${theme === t ? "border-ink bg-brand-50" : "border-rule hover:bg-brand-50/60"}`}>
          <input type="radio" name="design" className="mt-1 accent-[rgb(var(--c-ink-800))]" checked={theme === t} onChange={() => setTheme(t)} />
          <span>
            <span className="block text-sm font-semibold text-ink">
              {themeNames[t].en} <span lang="mr" className="font-normal text-slate-600">{themeNames[t].mr}</span>
              {t === DEFAULT_THEME && <span className="ml-2 text-xs font-normal text-slate-600">(hospital default)</span>}
            </span>
            <span className="block text-xs text-slate-600">{themeNames[t].note}</span>
          </span>
        </label>
      ))}
    </fieldset>
  );
}
