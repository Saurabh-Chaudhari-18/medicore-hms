import type { Config } from "tailwindcss";

// MediCore design tokens. Two designs share these names: "Register and seal" (default) and "Classic"
// (the first approved "Ward board"); see src/lib/theme.ts and DESIGN.md. Below, the classic meanings:
// paper: the limewash wall behind everything. ink: text. brand: theatre teal, for actions, links and
// "you are here". marigold: haldi, for the OPD token and anything happening now (never for warnings).
// Alerts use Tailwind red / amber; "paid / normal / done" uses emerald.
//
// Font sizes are CSS variables (set in globals.css) so the app can use Mukta's larger optical scale while
// print pages, which wrap themselves in .print-classic, keep their original sizes and IBM Plex.
const size = (name: string) => [`var(--fs-${name})`, { lineHeight: `var(--lh-${name})` }] as [string, { lineHeight: string }];

const v = (name: string) => `rgb(var(--c-${name}) / <alpha-value>)`;

const config: Config = {
  content: ["./src/**/*.{ts,tsx}"],
  theme: {
    extend: {
      fontFamily: {
        sans: ["var(--font-text)"],
        // Anek, the signboard voice: tokens, bed codes, figures. Width is set in globals.css (.font-condensed).
        condensed: ["var(--font-display)"],
        display: ["var(--font-display)"],
        plex: ['"IBM Plex Sans"', '"IBM Plex Sans Devanagari"', "system-ui", "sans-serif"],
      },
      fontSize: {
        xs: size("xs"),
        sm: size("sm"),
        base: size("base"),
        lg: size("lg"),
        xl: size("xl"),
        "2xl": size("2xl"),
        "3xl": size("3xl"),
        "4xl": size("4xl"),
        "5xl": size("5xl"),
      },
      colors: {
        // Every colour is a CSS variable (globals.css) so the two designs can swap at run time.
        ink: {
          DEFAULT: v("ink-800"),
          900: v("ink-900"),
          800: v("ink-800"),
          700: v("ink-700"),
          600: v("ink-600"),
          400: v("ink-400"),
          300: v("ink-300"),
        },
        // The page behind everything.
        paper: v("paper"),
        rule: v("rule"),
        // Input borders and stronger rules.
        line: { DEFAULT: v("line"), strong: v("line-strong") },
        // Table header band.
        band: v("band"),
        // A sheet (card) on the page.
        sheet: v("sheet"),
        // Behind the menu.
        wall: v("wall"),
        // The seal red: signatures and the margin line only, never alerts.
        seal: v("seal"),
        brand: {
          50: v("brand-50"),
          100: v("brand-100"),
          200: v("brand-200"),
          500: v("brand-500"),
          600: v("brand-600"),
          700: v("brand-700"),
          800: v("brand-800"),
          900: v("brand-900"),
        },
        // "Happening now" and the token slip. Haldi in the classic design, salvia blue in Register and seal.
        marigold: {
          50: v("marigold-50"),
          100: v("marigold-100"),
          200: v("marigold-200"),
          400: v("marigold-400"),
          500: v("marigold-500"),
          700: v("marigold-700"),
        },
        // Muted greys a touch darker than Tailwind's, so secondary text passes AA on the page.
        slate: {
          500: v("slate-500"),
          600: v("slate-600"),
          700: v("slate-700"),
        },
      },
      borderRadius: {
        sheet: "6px",
      },
    },
  },
  plugins: [],
};

export default config;
