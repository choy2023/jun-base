// End-to-end API test against the running container (localhost:8083): login (cookie + xsrf), CRUD, auto-schedule, validate, ICS.
// Usage: PW=manager-password node scripts/api-test.js   (against a running container on 127.0.0.1:8083)
const BASE = process.env.BASE || "http://127.0.0.1:8083/base";
const PW = process.env.PW; if (!PW) { console.error("set PW=<manager password>"); process.exit(2); }
// The browser sends every cookie automatically; here we track the two we need and send them together.
let cookies = {}, xsrf = "";
const checks = [];
let cookie = "";
const c = (n, ok, extra) => { checks.push([n, !!ok]); console.log((ok ? "✓ " : "✗ ") + n + (extra !== undefined ? "  " + JSON.stringify(extra).slice(0, 120) : "")); };

async function call(method, path, body, { raw = false } = {}) {
  const r = await fetch(BASE + path, {
    method, headers: { "Content-Type": "application/json", ...(cookie ? { Cookie: cookie } : {}), ...(xsrf ? { "X-XSRF-TOKEN": xsrf } : {}) },
    body: body === undefined ? undefined : JSON.stringify(body), redirect: "manual",
  });
  const sc = r.headers.getSetCookie ? r.headers.getSetCookie() : [];
  for (const s of sc) {
    const [k, ...rest] = s.split(";")[0].split("=");
    cookies[k] = rest.join("=");
    if (k === "XSRF-TOKEN") xsrf = decodeURIComponent(cookies[k]);
  }
  cookie = Object.entries(cookies).map(([k, v]) => `${k}=${v}`).join("; ");
  if (raw) return r;
  const text = await r.text();
  try { return { status: r.status, json: JSON.parse(text) }; } catch (_) { return { status: r.status, text }; }
}

(async () => {
  console.log("=== auth ===");
  let r = await call("GET", "/api/shift/staff");
  c("unauthenticated GET /api/shift/staff → 401", r.status === 401);
  r = await call("GET", "/api/auth/me");
  c("/me → authenticated=false", r.json.authenticated === false);
  c("GET /me (CSRF filter runs) issues XSRF-TOKEN cookie", xsrf.length > 10, xsrf ? "yes" : "no");
  r = await call("POST", "/api/auth/login", { password: "wrong" });
  c("wrong password → 401", r.status === 401);
  r = await call("POST", "/api/auth/login", { password: PW });
  c("correct password → 200", r.status === 200, r.json);
  c("session cookie set", Object.keys(cookies).includes("JSESSIONID"));
  r = await call("GET", "/api/auth/me");
  c("/me → authenticated=true", r.json.authenticated === true);

  console.log("=== csrf ===");
  const saved = xsrf; xsrf = "";
  r = await call("PUT", "/api/shift/staff", []);
  c("PUT without X-XSRF-TOKEN → 403", r.status === 403, r.status);
  xsrf = saved;

  // The script owns the data set: replace staff + templates with its own fixtures, and clear them at the end.
  await call("PUT", "/api/shift/week?weekStart=2026-12-07", []);

  console.log("=== staff ===");
  const staffIn = [
    { id: null, name: "Alice", maxHoursPerWeek: 40, minHoursPerWeek: 0, availability: [true, true, true, true, true, false, false], active: true },
    { id: null, name: "Bob", maxHoursPerWeek: 24, minHoursPerWeek: 8, availability: [false, true, true, true, true, true, true], active: true },
    { id: null, name: "Miu", maxHoursPerWeek: 40, minHoursPerWeek: 0, availability: [true, false, true, false, true, true, true], active: true },
  ];
  r = await call("PUT", "/api/shift/staff", staffIn);
  c("PUT staff → 3", r.status === 200 && r.json.length === 3, r.json.map((s) => s.id));
  const alice = r.json.find((s) => s.name === "Alice");
  r = await call("PUT", "/api/shift/staff", [{ ...staffIn[0], maxHoursPerWeek: 99 }]);
  c("max hours 99 → 400 (validation)", r.status === 400, r.status);
  r = await call("PUT", "/api/shift/staff", [{ ...staffIn[0], availability: [true, false] }]);
  c("availability length 2 → 400", r.status === 400, r.status);

  console.log("=== templates ===");
  const tplIn = [
    { id: null, dayOfWeek: 0, startTime: "09:00:00", endTime: "17:00:00", headcount: 1, label: "Open", active: true },
    { id: null, dayOfWeek: 1, startTime: "09:00:00", endTime: "17:00:00", headcount: 2, active: true },
    { id: null, dayOfWeek: 5, startTime: "17:00:00", endTime: "22:00:00", headcount: 1, label: "Sat close", active: true },
  ];
  r = await call("PUT", "/api/shift/templates", tplIn);
  c("PUT templates → 3", r.status === 200 && r.json.length === 3);
  r = await call("PUT", "/api/shift/templates", [{ ...tplIn[0], endTime: "08:00:00" }]);
  c("end before start → 400", r.status === 400, r.status);
  r = await call("GET", "/api/shift/templates");
  c("GET templates → 3", r.json.length === 3);

  console.log("=== week / auto ===");
  const week = "2026-12-07";
  await call("PUT", `/api/shift/week?weekStart=${week}`, []); // start from a clean week so the script is re-runnable
  r = await call("GET", `/api/shift/week?date=2026-12-09`); // Wednesday → same Monday
  c("GET week normalises to Monday", r.json.weekStart === week, r.json.weekStart);
  c("empty week: 0 filled / 4 required", r.json.filledSlots === 0 && r.json.requiredSlots === 4, [r.json.filledSlots, r.json.requiredSlots]);
  c("empty week has UNDERSTAFFED violations", r.json.violations.some((v) => v.code === "R5_UNDERSTAFFED"));
  r = await call("POST", `/api/shift/auto?weekStart=${week}&seed=1`);
  c("auto → 4 assigned, 0 unfilled", r.json.assigned === 4 && r.json.unfilled === 0, [r.json.assigned, r.json.unfilled]);
  const w = r.json.week;
  c("week after auto: no violations", w.violations.length === 0, w.violations.map((v) => v.code));
  const mon = w.assignments.filter((a) => a.dayOfWeek === 0);
  c("Monday (Alice-only available) → Alice", mon.length === 1 && mon[0].staffName === "Alice", mon.map((a) => a.staffName));
  const tue = w.assignments.filter((a) => a.dayOfWeek === 1);
  // Alice [T,T,T,T,T,F,F] and Bob [F,T,T,T,T,T,T] can do Tue; Miu [T,F,...] cannot → Tue 2 = Alice + Bob
  c("Tuesday needs 2 → Alice + Bob (Miu unavailable Tue)", tue.length === 2 && !tue.some((a) => a.staffName === "Miu"), tue.map((a) => a.staffName));
  const sat = w.assignments.filter((a) => a.dayOfWeek === 5);
  c("Saturday (Alice off) → Bob or Miu", sat.length === 1 && sat[0].staffName !== "Alice", sat.map((a) => a.staffName));
  c("auto rows are not pinned", w.assignments.every((a) => !a.pinned));

  console.log("=== manual pin + validation ===");
  const bob = (await call("GET", "/api/shift/staff")).json.find((s) => s.name === "Bob");
  const monTpl = (await call("GET", "/api/shift/templates")).json.find((x) => x.dayOfWeek === 0);
  r = await call("PUT", `/api/shift/week?weekStart=${week}`, [{ staffId: bob.id, templateId: monTpl.id, pinned: true }]);
  c("PUT week with Bob pinned on Monday (Bob unavailable) → R1 flagged", r.json.violations.some((v) => v.code === "R1_AVAILABILITY"));
  c("pinned row persisted as pinned", r.json.assignments[0].pinned === true);

  console.log("=== ICS ===");
  r = await call("POST", `/api/shift/auto?weekStart=${week}&seed=1`);
  const ics = await (await call("GET", `/api/shift/ics?weekStart=${week}`, undefined, { raw: true })).text();
  c("ICS: BEGIN/END VCALENDAR with CRLF", ics.startsWith("BEGIN:VCALENDAR\r\n") && ics.trimEnd().endsWith("END:VCALENDAR"));
  c("ICS: 4 VEVENT", (ics.match(/BEGIN:VEVENT/g) || []).length === 4, (ics.match(/BEGIN:VEVENT/g) || []).length);
  c("ICS: DTSTART has date+time+TZID", /DTSTART;TZID=Pacific\/Auckland:2026120[7-9]T0[0-9]{5}/.test(ics), ics.match(/DTSTART[^\r]*/)?.[0]);
  c("ICS: stable UID", /UID:2026-12-07-\d+-\d+@junhub\.dev/.test(ics));
  c("ICS: DTSTAMP is UTC", /DTSTAMP:\d{8}T\d{6}Z/.test(ics));
  const icsBob = await (await call("GET", `/api/shift/ics?weekStart=${week}&staffId=${bob.id}`, undefined, { raw: true })).text();
  c("ICS filtered to Bob only", (icsBob.match(/BEGIN:VEVENT/g) || []).length >= 1 && !icsBob.includes("SUMMARY:Alice"));

  console.log("=== cleanup ===");
  await call("PUT", "/api/shift/week?weekStart=2026-12-07", []);
  r = await call("PUT", "/api/shift/staff", []);
  c("cleanup: staff cleared", r.status === 200);
  r = await call("PUT", "/api/shift/templates", []);
  c("cleanup: templates cleared", r.status === 200);

  console.log("=== logout ===");
  r = await call("POST", "/api/auth/logout", {});
  c("logout → 200", r.status === 200);
  r = await call("GET", "/api/shift/staff");
  c("after logout → 401", r.status === 401);

  const passed = checks.filter((x) => x[1]).length;
  console.log(`\n${passed}/${checks.length} passed`);
  process.exit(passed === checks.length ? 0 : 1);
})().catch((e) => { console.error("CRASH", e); process.exit(2); });
