import type { Config } from "tailwindcss";

// MediCore design tokens.
// ink: the sidebar and headings, a deep register-book navy.
// paper: the app background. brand: actions and links. marigold: the token and anything "now".
const config: Config = {
  content: ["./src/**/*.{ts,tsx}"],
  theme: {
    extend: {
      fontFamily: {
        sans: ['"IBM Plex Sans"', '"IBM Plex Sans Devanagari"', "system-ui", "sans-serif"],
        condensed: ['"IBM Plex Sans Condensed"', '"IBM Plex Sans"', '"IBM Plex Sans Devanagari"', "sans-serif"],
      },
      colors: {
        ink: {
          DEFAULT: "#12203A",
          900: "#0D182C",
          800: "#12203A",
          700: "#1B2D4F",
          600: "#2A3E66",
          400: "#8A97B3",
          300: "#B7C1D6",
        },
        paper: "#F3F5F8",
        rule: "#E2E6EE",
        brand: {
          50: "#EEF3FB",
          100: "#D9E4F6",
          500: "#2C5BB8",
          600: "#1E4FA3",
          700: "#163D80",
        },
        marigold: {
          50: "#FFF8E6",
          100: "#FDEDBD",
          400: "#F2B92C",
          500: "#E0A100",
          700: "#8A6200",
        },
      },
    },
  },
  plugins: [],
};

export default config;
