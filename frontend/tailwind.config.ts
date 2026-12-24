import type { Config } from "tailwindcss";

// MediCore design tokens: "Ward board" (see DESIGN.md).
// paper: the limewash wall behind everything. ink: text. brand: theatre teal, for actions, links and
// "you are here". marigold: haldi, for the OPD token and anything happening now (never for warnings).
// Alerts use Tailwind red / amber; "paid / normal / done" uses emerald.
//
// Font sizes are CSS variables (set in globals.css) so the app can use Mukta's larger optical scale while
// print pages, which wrap themselves in .print-classic, keep their original sizes and IBM Plex.
const size = (name: string) => [`var(--fs-${name})`, { lineHeight: `var(--lh-${name})` }] as [string, { lineHeight: string }];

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
        ink: {
          DEFAULT: "#16252A",
          900: "#0B1C20",
          800: "#16252A",
          700: "#213A40",
          600: "#34525A",
          400: "#7C9399",
          300: "#B5C7CA",
        },
        // Limewash wall.
        paper: "#EEF2F1",
        rule: "#D5DFDE",
        brand: {
          50: "#E9F3F3",
          100: "#CFE5E6",
          200: "#A7CFD2",
          500: "#2B7F8A",
          600: "#1F6F7A",
          700: "#155560",
          800: "#0F3E46",
          900: "#0A2D33",
        },
        // Haldi (turmeric). Name kept as marigold so every screen keeps working.
        marigold: {
          50: "#FFF6DA",
          100: "#FCE6A6",
          200: "#FAD978",
          400: "#F6C343",
          500: "#E3A812",
          700: "#7A5300",
        },
        // Muted greys a touch darker than Tailwind's, so secondary text passes AA on the limewash wall.
        slate: {
          500: "#586678",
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
