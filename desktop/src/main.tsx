import React from "react";
import ReactDOM from "react-dom/client";
import "./styles.css";
import "./theme"; // применить тему, акцент и масштаб до первого кадра

// Окно мини-плеера грузит только себя: плеер, загрузки и прочее живут в главном окне.
const root = ReactDOM.createRoot(document.getElementById("root") as HTMLElement);
if (location.hash === "#mini") {
  void import("./MiniPlayer").then(({ MiniPlayer }) =>
    root.render(
      <React.StrictMode>
        <MiniPlayer />
      </React.StrictMode>,
    ),
  );
} else {
  void import("./App").then(({ default: App }) =>
    root.render(
      <React.StrictMode>
        <App />
      </React.StrictMode>,
    ),
  );
}
