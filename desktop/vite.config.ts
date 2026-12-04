import { defineConfig } from "vite";
import react from "@vitejs/plugin-react";

// Tauri ждёт фронтенд на фиксированном порту (см. tauri.conf.json → devUrl).
export default defineConfig({
  plugins: [react()],
  clearScreen: false,
  server: {
    host: "127.0.0.1",
    port: 1430,
    strictPort: true,
    // shared/cats.json лежит вне desktop/ — разрешаем dev-серверу его читать.
    fs: { allow: [".."] },
    watch: { ignored: ["**/src-tauri/**"] },
  },
});
