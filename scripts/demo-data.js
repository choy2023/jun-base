#!/usr/bin/env node
// Seed a believable demo roster through the public API. Use after scripts/api-test.js, which wipes staff and
// templates on its way out. Usage: PW=<manager password> node scripts/demo-data.js [BASE]
// Signs in with the password (not the demo button) so it also works when BASE_DEMO_LOGIN=false.
const BASE = process.argv[2] || "http://127.0.0.1:8080/base";
const PW = process.env.PW;
if (!PW) { console.error("PW=<password> required"); process.exit(2); }

let cookie = "", xsrf = "";
async function call(method, path, body) {
  const r = await fetch(BASE + path, {
    method,
    headers: { "Content-Type": "application/json", ...(cookie ? { Cookie: cookie } : {}), ...(xsrf ? { "X-XSRF-TOKEN": xsrf } : {}) },
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  const sc = r.headers.getSetCookie ? r.headers.getSetCookie() : [];
  for (const c of sc) {
    const [kv] = c.split(";");
    cookie = cookie ? cookie.replace(new RegExp(`(^|; )${kv.split("=")[0]}=[^;]*`), `$1${kv}`) : kv;
    if (kv.startsWith("XSRF-TOKEN=")) xsrf = decodeURIComponent(kv.split("=")[1]);
    if (!cookie.includes(kv)) cookie += "; " + kv;
  }
  const text = await r.text();
  let json; try { json = JSON.parse(text); } catch { json = undefined; }
  return { status: r.status, json, text };
}

const STAFF = [
  { name: "JUN", role: "SENIOR", avail: [1, 1, 1, 1, 1, 1, 1] },
  { name: "CLEO", role: "TRIAL", avail: [1, 0, 1, 0, 1, 1, 0] },
  { name: "ALEX", role: "JUNIOR", avail: [0, 1, 1, 1, 1, 1, 1] },
  { name: "SARAH", role: "MANAGER", avail: [1, 1, 0, 0, 1, 0, 0] },
];
const TEMPLATES = [
  { dayOfWeek: 0, startTime: "10:20:00", endTime: "17:00:00", headcount: 1, label: "Opening", active: true },
  { dayOfWeek: 0, startTime: "17:00:00", endTime: "22:00:00", headcount: 2, label: "Close", active: true },
  { dayOfWeek: 1, startTime: "17:00:00", endTime: "22:00:00", headcount: 2, label: "", active: true },
  { dayOfWeek: 2, startTime: "10:20:00", endTime: "17:00:00", headcount: 1, label: "Opening", active: true },
  { dayOfWeek: 2, startTime: "17:00:00", endTime: "22:00:00", headcount: 2, label: "", active: true },
  { dayOfWeek: 3, startTime: "17:00:00", endTime: "22:00:00", headcount: 2, label: "", active: true },
  { dayOfWeek: 4, startTime: "17:00:00", endTime: "02:00:00", headcount: 2, label: "Late close", active: true },
  { dayOfWeek: 5, startTime: "10:00:00", endTime: "18:00:00", headcount: 2, label: "", active: true },
];

function monday(d) { const x = new Date(d); const k = (x.getDay() + 6) % 7; x.setDate(x.getDate() - k); return x; }
const iso = (d) => `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`;

(async () => {
  let r = await call("POST", "/api/auth/login", { password: PW });
  if (r.status !== 200) { console.error("login failed", r.status); process.exit(1); }

  // Replace everything: the demo roster is the whole staff list and template list.
  // PUT /staff is a full-list replace (ADR-0008), so all four go in one call or only the last survives.
  r = await call("PUT", "/api/shift/staff", STAFF.map((s) => ({ id: null, name: s.name, role: s.role, maxHoursPerWeek: 40, minHoursPerWeek: 0, availability: s.avail.map(Boolean), active: true })));
  if (r.status !== 200) { console.error("staff", r.status, r.text.slice(0, 200)); process.exit(1); }
  r = await call("PUT", "/api/shift/templates", TEMPLATES.map((t) => ({ id: null, ...t })));
  if (r.status !== 200) { console.error("templates", r.status, r.text.slice(0, 200)); process.exit(1); }
  const tpl = r.json;

  const thisMonday = monday(new Date());
  for (const off of [-1, 0, 1, 2, 3]) {
    const wk = iso(new Date(thisMonday.getTime() + off * 7 * 864e5));
    r = await call("POST", `/api/shift/auto?weekStart=${wk}&seed=7`);
    if (r.status !== 200) console.error("auto", wk, r.status, r.text.slice(0, 160));
    else console.log(`${wk}: ${r.json.assigned} assigned, ${r.json.unfilled} unfilled`);
  }
  // Christmas Day 2026 is closed on the demo roster, if that week is in range.
  r = await call("PUT", "/api/shift/day-notes", { day: "2026-12-25", kind: "CLOSED", note: "Christmas" });
  console.log("12/25 closed:", r.status);

  await call("POST", "/api/auth/logout", {});
  r = await call("GET", "/api/shift/staff");
  console.log("public staff:", r.json.map((s) => s.name).join(", "), "| templates:", tpl.length);
})();
