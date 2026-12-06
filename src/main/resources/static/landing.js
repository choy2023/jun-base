// jun-base tool registry — the landing page renders from this list, so adding a tool is one entry.
// Mirrors jun-hub's tools.registry.js, but each tool here is server-backed (its own URL under /base/).
export const TOOLS = [
  {
    id: "shift",
    href: "/base/shift/",
    icon: "🗓️",
    nameKey: "tool.shift.name",
    descKey: "tool.shift.desc",
    nameFallback: "Shift Planner",
    descFallback: "Weekly roster builder: staff availability, recurring templates, constraint-based auto-fill (fairness, max hours, minimum rest), ICS export.",
    tags: ["Spring Boot", "PostgreSQL"],
  },
];

const GRID = document.getElementById("tool-grid");
GRID.innerHTML = TOOLS.map(
  (t) => `
  <a class="card tool" href="${t.href}">
    <div class="tool-top"><span class="tool-icon" aria-hidden="true">${t.icon}</span>
      <span class="tag mono">${t.tags.map((x) => `<span>${x}</span>`).join("")}</span></div>
    <b>${t.nameFallback}</b>
    <span class="tool-desc">${t.descFallback}</span>
    <span class="tool-open">Open →</span>
  </a>`
).join("");

// i18n: init applies all data-i18n attributes; cards are rendered from JS so they are re-translated on change.
import { init as i18nInit, onChange, switcher, t } from "/base/i18n.js";

function translateCards() {
  const cards = GRID.querySelectorAll(".tool");
  TOOLS.forEach((tool, i) => {
    const card = cards[i];
    if (!card) return;
    card.querySelector("b").textContent = t(tool.nameKey, null, tool.nameFallback);
    card.querySelector(".tool-desc").textContent = t(tool.descKey, null, tool.descFallback);
    card.querySelector(".tool-open").textContent = t("landing.open", null, "Open →");
  });
}
onChange(translateCards);

// theme toggle + language switcher come from the shared modules, exactly like the hub
await i18nInit();
translateCards();
document.getElementById("lang-sw").appendChild(switcher());
const themeBtn = document.getElementById("theme-btn");
themeBtn.addEventListener("click", () => {
  const r = document.documentElement;
  r.dataset.theme = r.dataset.theme === "dark" ? "light" : "dark";
  try { localStorage.setItem("jun-theme", r.dataset.theme); } catch (_) {}
});
