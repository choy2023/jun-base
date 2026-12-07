#!/usr/bin/env node
// JUN's 6-person week: every day opening 10:20-18:00 x2 + late 18:00-02:00 x2, everyone can do either.
// Hand-built so the server validates it (R6 10h rest, one shift a day, 40h, a senior on every template).
// Usage: PW=<password> node scripts/scenario-6flex.js
const BASE = process.env.BASE || "http://127.0.0.1:8083/base";
const PW = process.env.PW;
if (!PW) { console.error("PW=<password> required"); process.exit(2); }
let cookie = "", xsrf = "";
async function call(method, path, body) {
  const r = await fetch(BASE + path, { method, headers: { "Content-Type": "application/json", ...(cookie ? { Cookie: cookie } : {}), ...(xsrf ? { "X-XSRF-TOKEN": xsrf } : {}) }, body: body === undefined ? undefined : JSON.stringify(body) });
  for (const c of r.headers.getSetCookie ? r.headers.getSetCookie() : []) {
    const [kv] = c.split(";");
    cookie = cookie.includes(kv.split("=")[0] + "=") ? cookie.replace(new RegExp(`(^|; )${kv.split("=")[0]}=[^;]*`), `$1${kv}`) : (cookie ? cookie + "; " + kv : kv);
    if (kv.startsWith("XSRF-TOKEN=")) xsrf = decodeURIComponent(kv.split("=")[1]);
  }
  const text = await r.text(); let json; try { json = JSON.parse(text); } catch { json = undefined; }
  return { status: r.status, json, text };
}
const T = (day, s, e, n, label) => ({ id: null, dayOfWeek: day, startTime: s, endTime: e, headcount: n, label, active: true });
const TEMPLATES = [0, 1, 2, 3, 4, 5, 6].flatMap((d) => [T(d, "10:20:00", "18:00:00", 2, "opening"), T(d, "18:00:00", "02:00:00", 2, "late")]);
// Everyone is flexible (available every day). Two seniors + a manager so R7 is easy to satisfy.
const STAFF = [
  { name: "JUN",   role: "SENIOR" },
  { name: "SARAH", role: "MANAGER" },
  { name: "MINHO", role: "SENIOR" },
  { name: "CLEO",  role: "JUNIOR" },
  { name: "HANA",  role: "JUNIOR" },
  { name: "LEO",   role: "JUNIOR" },
];
// Mon..Sun per person. O = opening, N = late, - = off.
// Rule of thumb: nobody opens the morning after a late (02:00 to 10:20 is 8h20). Each person gets 4-5
// shifts, 2 days off somewhere. Seniors (JUN, MINHO, SARAH) are spread so every O and every N has one.
// Seniors first: each takes 4-5 shifts and alternates O/N so a late is always followed by a rest or another late.
//   JUN   N - O O - N N   (5)   MINHO  O O N - N - O   (5)   SARAH  O N - O N - O   (5)
// Remaining 13 slots go to the juniors: CLEO 4, HANA 4, LEO 5 (HANA also covers Mon N with JUN).
// Day-by-day, two per slot. N never followed by O for the same person; five shifts each for four
// people, four each for two (5x4 + 4x2 = 28). Everyone under 40h (O = 7h40, N = 8h).
//   Mon      Tue      Wed      Thu      Fri      Sat      Sun
//   O JUN    O MINHO   O CLEO   O JUN    O LEO    O SARAH   O HANA
//   O SARAH  O SARAH   O HANA   O MINHO   O CLEO   O CLEO    O JUN
//   N MINHO  N JUN     N LEO    N SARAH  N MINHO  N HANA    N LEO
//   N HANA   N CLEO    N MINHO  N HANA    N LEO    N JUN     N SARAH
const PLAN = {
  JUN:   ["O", "N", "-", "O", "-", "N", "O"],   // 7h40 x3 + 8 x2   = 39h20
  MINHO: ["N", "O", "N", "O", "N", "-", "-"],   // 7h40 x2 + 8 x3   = 39h20
  SARAH: ["O", "O", "-", "N", "-", "O", "N"],   // 7h40 x3 + 8 x2   = 39h20
  CLEO:  ["-", "N", "O", "-", "O", "O", "-"],   // 7h40 x3 + 8      = 31h00
  HANA:  ["N", "-", "O", "N", "-", "-", "O"],   // 7h40 x2 + 8 x2   = 31h20
  LEO:   ["-", "-", "N", "-", "O", "N", "N"],   // 7h40 + 8 x3      = 31h40
};

function monday(d) { const x = new Date(d); const k = (x.getDay() + 6) % 7; x.setDate(x.getDate() - k); return x; }
const iso = (d) => `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`;
const DAY = ["Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"];

(async () => {
  let r = await call("POST", "/api/auth/login", { password: PW });
  if (r.status !== 200) { console.error("login failed"); process.exit(1); }
  r = await call("PUT", "/api/shift/staff", STAFF.map((s) => ({ id: null, name: s.name, role: s.role, maxHoursPerWeek: 40, minHoursPerWeek: 0, availability: [true, true, true, true, true, true, true], active: true })));
  if (r.status !== 200) { console.error("staff", r.status, r.text.slice(0, 300)); process.exit(1); }
  const staff = r.json;
  r = await call("PUT", "/api/shift/templates", TEMPLATES);
  if (r.status !== 200) { console.error("templates", r.status, r.text.slice(0, 300)); process.exit(1); }
  const tpls = r.json;
  const cover = {}; for (const d of [0, 1, 2, 3, 4, 5, 6]) for (const k of ["O", "N"]) cover[`${d}${k}`] = 0;
  for (const days of Object.values(PLAN)) days.forEach((c, d) => { if (c !== "-") cover[`${d}${c}`]++; });
  const mism = Object.keys(cover).filter((k) => cover[k] !== 2);
  console.log("coverage:", mism.length ? mism.map((k) => `${DAY[k[0]]} ${k[1]}=${cover[k]}`) : "exact (2 per slot)");

  const week = iso(monday(new Date()));
  const rows = [];
  for (const [name, days] of Object.entries(PLAN)) {
    const s = staff.find((x) => x.name === name);
    days.forEach((c, d) => {
      if (c === "-") return;
      const t = tpls.find((x) => x.dayOfWeek === d && x.label === (c === "O" ? "opening" : "late"));
      rows.push({ staffId: s.id, templateId: t.id, pinned: true });
    });
  }
  r = await call("PUT", `/api/shift/week?weekStart=${week}`, rows);
  if (r.status !== 200) { console.error("PUT week", r.status, r.text.slice(0, 400)); process.exit(1); }
  const w = r.json;
  console.log(`\n${week}: assigned ${w.assignments.length}, violations ${w.violations.length}`);
  for (const v of w.violations) console.log("  !", v.severity, v.code, v.message);
  console.log("\n        " + DAY.map((d) => d.padEnd(6)).join("") + "  hours");
  for (const name of Object.keys(PLAN)) {
    const s = staff.find((x) => x.name === name);
    const mine = w.assignments.filter((a) => a.staffId === s.id);
    const row = DAY.map((_, d) => { const a = mine.find((x) => x.dayOfWeek === d); return a ? (a.label === "opening" ? "OPEN" : "LATE") : "-"; });
    const min = mine.reduce((n, a) => n + a.minutes, 0);
    console.log(name.padEnd(8) + row.map((c) => c.padEnd(6)).join("") + `  ${Math.floor(min / 60)}h${String(min % 60).padStart(2, "0")}`);
  }
  await call("POST", "/api/auth/logout", {});
})();
