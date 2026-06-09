import React from "react";
import { createRoot } from "react-dom/client";
import { ReplayViewerApp } from "./app/ReplayViewerApp";
import "./styles/app.css";

createRoot(document.getElementById("root")!).render(
  <React.StrictMode>
    <ReplayViewerApp />
  </React.StrictMode>,
);
