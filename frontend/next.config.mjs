/** @type {import('next').NextConfig} */
const backend = process.env.BACKEND_URL || "http://localhost:8080";

const nextConfig = {
  // Off so each screen loads once in development too; otherwise every record view is audited twice.
  reactStrictMode: false,
  poweredByHeader: false,
  // No floating dev badge over the menu in development.
  devIndicators: false,
  // Docker runs the self-contained server that this produces (see frontend/Dockerfile).
  output: "standalone",
  // The browser only ever talks to this web app; API calls are forwarded to the backend,
  // so the session cookie stays same-origin and no CORS is needed.
  async rewrites() {
    return [{ source: "/api/:path*", destination: `${backend}/api/:path*` }];
  },
};

export default nextConfig;
