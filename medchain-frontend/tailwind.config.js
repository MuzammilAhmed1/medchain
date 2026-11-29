/** @type {import('tailwindcss').Config} */
export default {
  content: ["./index.html", "./src/**/*.{js,jsx}"],
  theme: {
    extend: {
      colors: {
        primary: {
          DEFAULT: "#174EA6",
          hover: "#123E85",
          active: "#0D2F66",
          tint: "#D7F5EC",
        },
        secondary: {
          DEFAULT: "#16A6B6",
          hover: "#128996",
          tint: "#DDF5F7",
        },
        accent: {
          DEFAULT: "#16A6B6",
          hover: "#128996",
          tint: "#DDF5F7",
        },
        surface: "#FFFFFF",
        canvas: "#E5FFF5",
        ink: {
          DEFAULT: "#071A3D",
          muted: "#3D5270",
          faint: "#6D829E",
        },
        border: {
          DEFAULT: "#CBE6DE",
          strong: "#A3CFC4",
        },
        success: { DEFAULT: "#1E8E5A", tint: "#E5FFF5", text: "#0E6B4E" },
        warning: { DEFAULT: "#D97706", tint: "#FCEEDD", text: "#8A5210" },
        danger: { DEFAULT: "#C23B3B", tint: "#FBEAEA", text: "#8F2A2A" },
        neutralBadge: { tint: "#D9F7ED", text: "#3D5270" },
        teal: { tint: "#DDF5F7", text: "#0E6E79" },
      },
      fontFamily: {
        sans: ["Public Sans", "system-ui", "sans-serif"],
        mono: ["IBM Plex Mono", "monospace"],
      },
      fontSize: {
        h1: ["30px", { lineHeight: "38px", fontWeight: "700" }],
        h2: ["22px", { lineHeight: "30px", fontWeight: "700" }],
        h3: ["17px", { lineHeight: "26px", fontWeight: "600" }],
        body: ["15px", { lineHeight: "24px", fontWeight: "400" }],
        small: ["13px", { lineHeight: "20px", fontWeight: "400" }],
        label: ["13px", { lineHeight: "18px", fontWeight: "600" }],
      },
      borderRadius: {
        xs: "4px",
        md: "8px",
      },
      boxShadow: {
        overlay: "0 8px 24px rgba(20,24,29,0.12)",
      },
      spacing: {
        4.5: "18px",
      },
    },
  },
  plugins: [],
};
