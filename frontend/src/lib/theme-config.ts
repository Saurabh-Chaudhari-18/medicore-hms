// Two screen designs ship side by side, so the hospital can go back to the old one without a code change.
//   register: "Register and seal" (the default from January 2027): paper, ink-violet, index tabs, red seals.
//   classic:  "Ward board", the design the client first approved (also kept in git as the tag design-classic).
// The default for everyone is fixed when the web app is built (NEXT_PUBLIC_UI_THEME); each browser can
// override it on the My account page. The choice lives in this browser only, never on the server.
export type UiTheme = "register" | "classic";

export const DEFAULT_THEME: UiTheme = process.env.NEXT_PUBLIC_UI_THEME === "classic" ? "classic" : "register";
export const STORAGE_KEY = "medicore.design";

/** Runs in <head> before the first paint, so the right colours show at once (no flash of the other design). */
export const themeBootScript = `try{var t=localStorage.getItem("${STORAGE_KEY}");if(t==="register"||t==="classic")document.documentElement.dataset.theme=t;}catch(e){}`;

export const themeNames: Record<UiTheme, { en: string; mr: string; note: string }> = {
  register: { en: "Register and seal", mr: "नोंदवही आणि शिक्का", note: "Paper, ink-violet text, index tabs on the right, red seals." },
  classic: { en: "Classic (ward board)", mr: "जुनी रचना", note: "The first approved design: teal menu on the left, white sheets." },
};
