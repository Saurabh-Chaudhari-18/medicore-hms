import type { Config } from "tailwindcss";

const config: Config = {
  content: ["./src/**/*.{ts,tsx}"],
  theme: {
    extend: {
      colors: {
        brand: {
          50: "#eef6ff",
          100: "#d9eaff",
          500: "#2b74d8",
          600: "#1f5fbb",
          700: "#1a4c94",
        },
      },
    },
  },
  plugins: [],
};

export default config;
