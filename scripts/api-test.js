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
  c("unauthenticated GET /api/shift/staff → 200 (public read, ADR-0012)", r.status === 200, r.status);
  r = await call("PUT", "/api/shift/staff", []);
  c("unauthenticated PUT /api/shift/staff → 401", r.status === 401, r.status);
  r = await call("GET", "/api/shift/week?date=2026-12-07");
  c("unauthenticated GET /api/shift/week → 200", r.status === 200, r.status);
  r = await call("GET", "/api/shift/ics?weekStart=2026-12-07", undefined, { raw: true });
  c("unauthenticated GET /api/shift/ics → 200 text/calendar", r.status === 200 && /text\/calendar/.test(r.headers.get("content-type") || ""), r.status);
  r = await call("GET", "/api/shift/month?month=2026-12");
  c("unauthenticated GET /api/shift/month → 200", r.status === 200, r.status);
  r = await call("GET", "/api/shift/staff");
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
    { id: null, name: "Alice", maxHoursPerWeek: 40, minHoursPerWeek: 0, availability: [true, true, true, true, true, false, false], active: true, role: "SENIOR" },
    { id: null, name: "Bob", maxHoursPerWeek: 24, minHoursPerWeek: 8, availability: [false, true, true, true, true, true, true], active: true, role: "SENIOR" },
    { id: null, name: "Cleo", maxHoursPerWeek: 40, minHoursPerWeek: 0, availability: [true, false, true, false, true, true, true], active: true, role: "SENIOR" },
  ];
  r = await call("PUT", "/api/shift/staff", staffIn);
  c("PUT staff → 3", r.status === 200 && r.json.length === 3, r.json.map((s) => s.id));
  c("roles round-trip as enum names", r.json.every((s) => s.role === "SENIOR"), r.json.map((s) => s.role));
  r = await call("PUT", "/api/shift/staff", [{ ...staffIn[0], role: "shift lead" }]);
  c("unknown role → 400", r.status === 400, r.status);
  r = await call("PUT", "/api/shift/staff", [{ ...staffIn[0], role: "junior" }]);
  c("role parse is case-insensitive ('junior' → JUNIOR)", r.status === 200 && r.json[0].role === "JUNIOR", r.json[0]?.role);
  r = await call("PUT", "/api/shift/staff", staffIn); // restore
  let alice = r.json.find((s) => s.name === "Alice");
  r = await call("PUT", "/api/shift/staff", [{ ...staffIn[0], maxHoursPerWeek: 99 }]);
  c("max hours 99 → 400 (validation)", r.status === 400, r.status);
  r = await call("PUT", "/api/shift/staff", [{ ...staffIn[0], availability: [true, false] }]);
  c("availability length 2 → 400", r.status === 400, r.status);

  console.log("=== templates ===");
  r = await call("PUT", "/api/shift/templates", []); // start clean, the UI may have left rows
  c("templates cleared before fixtures", r.status === 200 && r.json.length === 0);
  const tplIn = [
    { id: null, dayOfWeek: 0, startTime: "09:00:00", endTime: "17:00:00", headcount: 1, label: "Open", active: true },
    { id: null, dayOfWeek: 1, startTime: "09:00:00", endTime: "17:00:00", headcount: 2, active: true },
    { id: null, dayOfWeek: 5, startTime: "17:00:00", endTime: "22:00:00", headcount: 1, label: "Sat close", active: true },
  ];
  r = await call("PUT", "/api/shift/templates", tplIn);
  c("PUT templates → 3", r.status === 200 && r.json.length === 3);
  r = await call("PUT", "/api/shift/templates", [{ ...tplIn[0], headcount: 0 }]);
  c("headcount 0 → 400 (validation)", r.status === 400, r.status);
  r = await call("GET", "/api/shift/templates");
  c("GET templates → 3", r.json.length === 3);

  console.log("=== week / auto ===");
  const week = "2026-12-07", prevWeek = "2026-11-30";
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
  // Alice [T,T,T,T,T,F,F] and Bob [F,T,T,T,T,T,T] can do Tue; Cleo [T,F,...] cannot → Tue 2 = Alice + Bob
  c("Tuesday needs 2 → Alice + Bob (Cleo unavailable Tue)", tue.length === 2 && !tue.some((a) => a.staffName === "Cleo"), tue.map((a) => a.staffName));
  const sat = w.assignments.filter((a) => a.dayOfWeek === 5);
  c("Saturday (Alice off) → Bob or Cleo", sat.length === 1 && sat[0].staffName !== "Alice", sat.map((a) => a.staffName));
  c("auto rows are not pinned", w.assignments.every((a) => !a.pinned));

  console.log("=== manual pin + validation ===");
  let bob = (await call("GET", "/api/shift/staff")).json.find((s) => s.name === "Bob");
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

  console.log("=== roles + R7 (ADR-0010) ===");
  // two juniors only on a template → R7 error; adding a senior clears it
  r = await call("PUT", "/api/shift/staff", [
    { id: null, name: "J1", maxHoursPerWeek: 40, minHoursPerWeek: 0, availability: [true, true, true, true, true, true, true], active: true, role: "JUNIOR" },
    { id: null, name: "J2", maxHoursPerWeek: 40, minHoursPerWeek: 0, availability: [true, true, true, true, true, true, true], active: true, role: "TRIAL" },
    { id: null, name: "S1", maxHoursPerWeek: 40, minHoursPerWeek: 0, availability: [true, true, true, true, true, true, true], active: true, role: "SENIOR" },
  ]);
  const [j1, j2, s1] = r.json;
  r = await call("PUT", "/api/shift/templates", [{ id: null, dayOfWeek: 0, startTime: "17:00:00", endTime: "22:00:00", headcount: 2, label: "Close", active: true }]);
  const closeR7 = r.json[0];
  r = await call("PUT", `/api/shift/week?weekStart=${week}`, [
    { staffId: j1.id, templateId: closeR7.id, pinned: true }, { staffId: j2.id, templateId: closeR7.id, pinned: true },
  ]);
  c("R7_NO_SENIOR when a junior and a trial are alone", r.json.violations.some((v) => v.code === "R7_NO_SENIOR" && v.severity === "ERROR"), r.json.violations.map((v) => v.code));
  c("R7 detail carries have=2", r.json.violations.find((v) => v.code === "R7_NO_SENIOR")?.detail?.have === 2);
  r = await call("PUT", `/api/shift/week?weekStart=${week}`, [
    { staffId: s1.id, templateId: closeR7.id, pinned: true }, { staffId: j2.id, templateId: closeR7.id, pinned: true },
  ]);
  c("a senior on the shift clears R7", !r.json.violations.some((v) => v.code === "R7_NO_SENIOR"));
  // auto with a junior-only roster → refuses to fill (no "junior alone" roster)
  await call("PUT", `/api/shift/week?weekStart=${week}`, []);
  r = await call("POST", `/api/shift/auto?weekStart=${week}&seed=1`);
  c("auto puts a senior + one other on the 2-slot close", r.json.week.assignments.length === 2 && r.json.week.assignments.some((a) => a.staffId === s1.id), r.json.week.assignments.map((a) => a.staffName));
  c("auto result has no R7", !r.json.week.violations.some((v) => v.code === "R7_NO_SENIOR"));
  r = await call("PUT", "/api/shift/staff", [{ ...j1 }, { ...j2 }]); // juniors only
  await call("PUT", `/api/shift/week?weekStart=${week}`, []);
  r = await call("POST", `/api/shift/auto?weekStart=${week}&seed=1`);
  c("auto with no senior available → slot unfilled, never junior-only", r.json.assigned === 0 && r.json.unfilled === 2 && r.json.week.assignments.length === 0, { assigned: r.json.assigned, unfilled: r.json.unfilled });
  // restore the standard roster + clean this template. replaceAll re-creates rows with NEW ids, so
  // every id captured earlier (alice/bob/cleo) is stale from here on, re-read them.
  r = await call("PUT", "/api/shift/staff", staffIn);
  alice = r.json.find((x) => x.name === "Alice");
  bob = r.json.find((x) => x.name === "Bob");
  await call("PUT", "/api/shift/templates", []);

  console.log("=== day notes (ADR-0011) ===");
  // week = 2026-12-07 → Friday 2026-12-11. Close it: Friday's template must vanish from R5 and the scheduler.
  const fri = "2026-12-11";
  r = await call("PUT", "/api/shift/templates", [
    { id: null, dayOfWeek: 0, startTime: "17:00:00", endTime: "22:00:00", headcount: 1, label: "Mon", active: true },
    { id: null, dayOfWeek: 4, startTime: "17:00:00", endTime: "22:00:00", headcount: 2, label: "Fri", active: true },
  ]);
  const [monT, friT] = r.json;
  await call("PUT", `/api/shift/week?weekStart=${week}`, []);
  r = await call("POST", `/api/shift/auto?weekStart=${week}&seed=1`);
  c("before closing: required = 3 (Mon 1 + Fri 2)", r.json.week.requiredSlots === 3, r.json.week.requiredSlots);
  c("before closing: Friday has 2 assignments", r.json.week.assignments.filter((a) => a.templateId === friT.id).length === 2);

  r = await call("PUT", "/api/shift/day-notes", { day: fri, kind: "CLOSED", note: "Christmas do" });
  c("CLOSED: 200 + reports removed assignments", r.status === 200 && r.json.removedAssignments === 2, r.json);
  r = await call("GET", `/api/shift/week?date=${week}`);
  c("CLOSED: Friday assignments gone", r.json.assignments.length === 1 && r.json.assignments[0].templateId === monT.id, r.json.assignments.map((a) => a.templateId));
  c("CLOSED: required drops to 1, no R5 for Friday", r.json.requiredSlots === 1 && !r.json.violations.some((v) => v.code === "R5_UNDERSTAFFED"), { req: r.json.requiredSlots, v: r.json.violations.map((x) => x.code) });
  c("CLOSED: week view carries the note", r.json.dayNotes.length === 1 && r.json.dayNotes[0].day === fri && r.json.dayNotes[0].kind === "CLOSED" && r.json.dayNotes[0].note === "Christmas do");
  r = await call("PUT", `/api/shift/week?weekStart=${week}`, [{ staffId: alice.id, templateId: friT.id, pinned: true }]);
  c("hand-placing on a closed day → 400 'is closed'", r.status === 400 && /closed/.test(JSON.stringify(r.json)), r.json);
  await call("PUT", `/api/shift/week?weekStart=${week}`, []);
  r = await call("POST", `/api/shift/auto?weekStart=${week}&seed=1`);
  c("auto: nothing placed on the closed day", r.json.week.assignments.every((a) => a.templateId !== friT.id) && r.json.unfilled === 0);
  // a different week is untouched
  r = await call("GET", `/api/shift/week?date=2026-12-14`);
  c("next week: Friday template still required", r.json.requiredSlots === 3 && r.json.dayNotes.length === 0, r.json.requiredSlots);
  // NOTE kind: templates intact, nothing removed, text lands in ICS DESCRIPTION for that day's events
  r = await call("PUT", "/api/shift/day-notes", { day: "2026-12-07", kind: "NOTE", note: "Stocktake Monday" });
  c("NOTE: 200, removes nothing", r.status === 200 && r.json.removedAssignments === 0, r.json);
  await call("PUT", `/api/shift/week?weekStart=${week}`, [{ staffId: alice.id, templateId: monT.id, pinned: true }]);
  const icsNote = await (await call("GET", `/api/shift/ics?weekStart=${week}`, undefined, { raw: true })).text();
  c("NOTE: text appears in ICS DESCRIPTION", icsNote.includes("Stocktake Monday"), icsNote.match(/DESCRIPTION[^\r]*/)?.[0]);
  r = await call("GET", `/api/shift/week?date=${week}`);
  c("NOTE: required still counts Monday (open as usual)", r.json.requiredSlots === 1, r.json.requiredSlots);
  r = await call("PUT", "/api/shift/day-notes", { day: fri, kind: "WEIRD", note: "" });
  c("unknown kind → 400", r.status === 400, r.status);
  r = await call("DELETE", `/api/shift/day-notes?day=${fri}`);
  c("DELETE → 204", r.status === 204, r.status);
  r = await call("GET", `/api/shift/week?date=${week}`);
  c("after DELETE: Friday required again, assignments NOT resurrected", r.json.requiredSlots === 3 && r.json.assignments.filter((a) => a.templateId === friT.id).length === 0, r.json.requiredSlots);
  r = await call("DELETE", `/api/shift/day-notes?day=2026-12-07`);
  await call("PUT", `/api/shift/week?weekStart=${week}`, []);
  await call("PUT", "/api/shift/templates", []);

  console.log("=== label presets (ADR-0015) ===");
  // The label is a plain string; the preset vocabulary is a front-end concern. The API must store and return the
  // key verbatim so the DB stays language-neutral (never the translated word).
  r = await call("PUT", "/api/shift/templates", [
    { id: null, dayOfWeek: 5, startTime: "09:00:00", endTime: "13:00:00", headcount: 1, label: "opening", active: true },
    { id: null, dayOfWeek: 5, startTime: "14:00:00", endTime: "18:00:00", headcount: 1, label: "Team lunch rush", active: true },
    { id: null, dayOfWeek: 6, startTime: "10:00:00", endTime: "16:00:00", headcount: 1, label: null, active: true },
  ]);
  c("labels: preset key, free text and null all accepted", r.status === 200 && r.json.length === 3, r.status);
  c("labels: returned verbatim (key stays 'opening', custom stays as typed, null stays null)",
    r.json[0].label === "opening" && r.json[1].label === "Team lunch rush" && r.json[2].label === null, r.json.map((x) => x.label));
  r = await call("PUT", "/api/shift/templates", [{ id: null, dayOfWeek: 0, startTime: "09:00:00", endTime: "13:00:00", headcount: 1, label: "x".repeat(41), active: true }]);
  c("labels: 41 chars → 400 (column is varchar(40))", r.status === 400, r.status);
  await call("PUT", "/api/shift/templates", []);

  console.log("=== shift types / fixed crews (ADR-0016) ===");
  // Staff carry an optional list of labels they work. Empty = any. PUT /staff is a full replace, so every
  // call here sends the whole current list back with only shiftTypes changed. Ends with all cleared.
  const cur = (await call("GET", "/api/shift/staff")).json;
  const withTypes = (types) => cur.map((s) => ({ id: s.id, name: s.name, maxHoursPerWeek: s.maxHoursPerWeek, minHoursPerWeek: s.minHoursPerWeek, availability: s.availability, active: s.active, role: s.role, shiftTypes: types[s.name] ?? [] }));
  // Alice is the only one available Monday; Bob and Cleo are the other two (order from GET: by name).
  const st0 = cur.find((s) => s.name === "Alice"), st1 = cur.find((s) => s.name === "Bob");
  const LATE_ONLY = Object.fromEntries(cur.filter((s) => s.name !== "Alice").map((s) => [s.name, ["late"]]));
  r = await call("PUT", "/api/shift/staff", withTypes({ [st0.name]: ["opening", " Team lunch rush "], ...LATE_ONLY }));
  c("shift types: trimmed, deduplicated, empty stays empty", r.status === 200
    && r.json.find((s) => s.name === st0.name).shiftTypes.join("|") === "opening|Team lunch rush"
    && r.json.filter((s) => s.name !== st0.name).every((s) => s.shiftTypes.join("|") === "late"), r.json.map((s) => [s.name, s.shiftTypes]));
  r = await call("PUT", "/api/shift/staff", withTypes({ [st0.name]: ["x".repeat(41)] }));
  c("shift types: 41-char label → 400", r.status === 400, r.status);
  r = await call("PUT", "/api/shift/staff", withTypes({ [st0.name]: Array.from({ length: 13 }, (_, i) => "l" + i) }));
  c("shift types: 13 labels → 400 (max 12)", r.status === 400, r.status);
  c("shift types: a rejected PUT changes nothing", (await call("GET", "/api/shift/staff")).json.find((s) => s.name === st0.name).shiftTypes.join("|") === "opening|Team lunch rush");
  // Scheduler: a Monday "late" that needs 1, with everyone available but the first person opening-only.
  // The second person (late-only) takes it; then make the second opening-only too and it must go unfilled.
  r = await call("PUT", "/api/shift/templates", [{ id: null, dayOfWeek: 0, startTime: "18:00:00", endTime: "02:00:00", headcount: 1, label: "late", active: true }]);
  const lateId = r.json[0].id;
  r = await call("PUT", `/api/shift/week?weekStart=${week}`, []);
  r = await call("POST", `/api/shift/auto?weekStart=${week}&seed=1`);
  // Alice (opening-only) is available Monday; so is Cleo (late-only). The late must go to Cleo, never Alice.
  c("shift types: a late shift goes to a late-only person, never to opening-only Alice", r.json.assigned === 1 && r.json.week.assignments[0].staffName === "Cleo", r.json.week.assignments.map((x) => x.staffName));
  // Everyone opening-only → the late has nobody.
  r = await call("PUT", "/api/shift/staff", withTypes({}).map((s) => ({ ...s, shiftTypes: ["opening"] })));
  r = await call("PUT", `/api/shift/week?weekStart=${week}`, []);
  r = await call("POST", `/api/shift/auto?weekStart=${week}&seed=1`);
  c("shift types: nobody works 'late' → unfilled, not violated", r.json.assigned === 0 && r.json.unfilled === 1, [r.json.assigned, r.json.unfilled]);
  r = await call("PUT", "/api/shift/templates", [{ id: lateId, dayOfWeek: 0, startTime: "18:00:00", endTime: "02:00:00", headcount: 1, label: null, active: true }]);
  r = await call("POST", `/api/shift/auto?weekStart=${week}&seed=1`);
  c("shift types: an unlabelled template is open to restricted staff", r.json.assigned === 1 && r.json.unfilled === 0, [r.json.assigned, r.json.unfilled]);
  r = await call("PUT", "/api/shift/staff", withTypes({}));
  c("shift types: cleared back to any-shift", r.json.every((s) => s.shiftTypes.length === 0), r.json.map((s) => [s.name, s.shiftTypes]));
  await call("PUT", `/api/shift/week?weekStart=${week}`, []);

  console.log("=== month view (ADR-0013) ===");
  // The day-notes block cleared the templates; make a fresh 5h Monday template so two weeks can carry one shift each.
  r = await call("PUT", "/api/shift/templates", [
    { id: null, dayOfWeek: 0, startTime: "17:00:00", endTime: "22:00:00", headcount: 1, label: "Mon", active: true },
  ]);
  const monT2 = r.json[0];
  r = await call("PUT", `/api/shift/week?weekStart=2026-12-07`, [{ staffId: alice.id, templateId: monT2.id, pinned: true }]);
  c("month setup: Mon 12/7 pinned for Alice", r.status === 200 && r.json.assignments.length === 1, r.status);
  r = await call("PUT", `/api/shift/week?weekStart=2026-12-14`, [{ staffId: bob.id, templateId: monT2.id, pinned: true }]);
  c("month setup: Mon 12/14 pinned for Bob", r.status === 200 && r.json.assignments.length === 1, r.status);
  r = await call("GET", "/api/shift/month?month=2026-12");
  c("month: 200, covers Dec 2026 with Mondays 11/30 … 12/28", r.status === 200 && r.json.weeks[0] === "2026-11-30" && r.json.weeks.at(-1) === "2026-12-28" && r.json.weeks.length === 5, r.json.weeks);
  const mA = r.json.assignments;
  c("month: assignments carry a calendar date (Mon 12/7 and Mon 12/14)", mA.some((a) => a.date === "2026-12-07") && mA.some((a) => a.date === "2026-12-14") && mA.every((a) => a.date.endsWith("07") || a.date.endsWith("14")), mA.map((a) => a.date));
  c("month: per-staff minutes = 300 per shift, 1 shift each", r.json.staff.find((x) => x.staffId === alice.id)?.minutes === 300 && r.json.staff.find((x) => x.staffId === alice.id)?.shifts === 1, r.json.staff);
  c("month: total = sum of assignments", r.json.totalMinutes === mA.length * 300, r.json.totalMinutes);
  c("month: no violations field (week owns them)", !("violations" in r.json));
  r = await call("GET", "/api/shift/month?month=2027-01");
  // Jan 1 2027 is a Friday → the grid opens on its Monday, Dec 28 2026 (same rule the unit test pins for Feb 2026).
  c("month: Jan 2027 is empty but valid (Mondays 12/28 … 1/25)", r.status === 200 && r.json.weeks[0] === "2026-12-28" && r.json.weeks.at(-1) === "2027-01-25" && r.json.assignments.length === 0, r.json.weeks);
  r = await call("GET", "/api/shift/month?month=2026-12-01");
  c("month: bad format → 400", r.status === 400, r.status);
  // (anonymous access to /month is covered in the auth block at the top, same rule as the other GETs)
  await call("PUT", `/api/shift/week?weekStart=2026-12-07`, []);
  await call("PUT", `/api/shift/week?weekStart=2026-12-14`, []);
  await call("PUT", "/api/shift/templates", []);

  console.log("=== overnight + R6 (ADR-0009) ===");
  // The shop's real pattern: close Sun 22:00→02:00, open Mon 10:20. Only 8h20m of rest → R6_REST error.
  const closeTpl = { id: null, dayOfWeek: 6, startTime: "22:00:00", endTime: "02:00:00", headcount: 1, label: "Close", active: true };
  const openTpl = { id: null, dayOfWeek: 0, startTime: "10:20:00", endTime: "22:00:00", headcount: 1, label: "Open", active: true };
  r = await call("PUT", "/api/shift/templates", [closeTpl, openTpl]);
  c("overnight template accepted (end < start)", r.status === 200 && r.json.length === 2, r.json?.map?.((x) => [x.id, x.startTime, x.endTime]));
  const closeT = r.json[0], openT = r.json[1];
  // Alice (available all 7 days) pinned on BOTH → the validator must flag the 8h20m gap across the week boundary
  await call("PUT", `/api/shift/week?weekStart=${prevWeek}`, [{ staffId: alice.id, templateId: closeT.id, pinned: true }]);
  r = await call("PUT", `/api/shift/week?weekStart=${week}`, [{ staffId: alice.id, templateId: openT.id, pinned: true }]);
  const r6 = r.json.violations.filter((v) => v.code === "R6_REST");
  c("R6_REST error for 02:00 → 10:20 (8h20m)", r6.length === 1 && r6[0].message.includes("8h20m"), r.json.violations.map((v) => v.code + ": " + v.message));
  c("previous week's row did not leak into this week (no R2/R3)", !r.json.violations.some((v) => v.code === "R2_DOUBLE_DAY" || v.code === "R3_MAX_HOURS"));
  // Bob and Cleo available → auto-fill must NOT hand Monday's open to Alice (who closed Sunday night)
  // Alice's Monday row is pinned (kept by auto). Un-pin it by clearing the week so auto decides freely.
  await call("PUT", `/api/shift/week?weekStart=${week}`, []);
  r = await call("POST", `/api/shift/auto?weekStart=${week}&seed=1`);
  const mondayOpen = r.json.week.assignments.filter((a) => a.templateId === openT.id);
  c("auto never creates a rest error (Alice excluded)", mondayOpen.length === 1 && mondayOpen[0].staffId !== alice.id, mondayOpen.map((a) => a.staffName));
  c("auto result has no R6 errors", !r.json.week.violations.some((v) => v.code === "R6_REST"));
  // ICS for Alice across the week boundary: Sunday close must END on Monday's date
  const icsAlice = await (await call("GET", `/api/shift/ics?weekStart=${prevWeek}&staffId=${alice.id}`, undefined, { raw: true })).text();
  const sunDate = "2026-12-06", monDate = "2026-12-07";
  c("ICS: overnight DTEND is next day", icsAlice.includes(`DTSTART;TZID=Pacific/Auckland:${sunDate.replace(/-/g, "")}T220000`) && icsAlice.includes(`DTEND;TZID=Pacific/Auckland:${monDate.replace(/-/g, "")}T020000`), icsAlice.match(/DT(?:START|END)[^\r]*/g));
  c("ICS: one VEVENT for the overnight shift", (icsAlice.match(/BEGIN:VEVENT/g) || []).length === 1);
  // clean the extra week
  await call("PUT", `/api/shift/week?weekStart=${prevWeek}`, []);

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
  c("after logout: GET still 200 (public read)", r.status === 200, r.status);
  r = await call("PUT", "/api/shift/staff", []);
  c("after logout: PUT → 401 again", r.status === 401, r.status);
  r = await call("GET", "/api/auth/me");
  c("after logout: /me says not authenticated", r.status === 200 && r.json.authenticated === false, r.json);
  c("/me advertises demoLogin=true on this instance (ADR-0014)", r.json.demoLogin === true, r.json);
  r = await call("POST", "/api/auth/demo", {});
  c("after logout: /me still has the XSRF cookie, so demo sign-in → 200 + demo=true", r.status === 200 && r.json.demo === true, r.json);
  r = await call("GET", "/api/auth/me");
  c("demo session: /me authenticated=true demo=true", r.status === 200 && r.json.authenticated === true && r.json.demo === true, r.json);
  r = await call("PUT", "/api/shift/staff", []);
  c("demo session can write (it is the manager session)", r.status === 200, r.status);
  r = await call("POST", "/api/auth/logout", {});
  c("logout → 200", r.status === 200);
  { const saved = cookie, savedX = xsrf; cookie = ""; xsrf = "";
    r = await call("POST", "/api/auth/demo", {});
    c("demo sign-in with NO cookies → 403 (CSRF gate, not a free session)", r.status === 403, r.status);
    cookie = saved; xsrf = savedX; }

  const passed = checks.filter((x) => x[1]).length;
  console.log(`\n${passed}/${checks.length} passed`);
  process.exit(passed === checks.length ? 0 : 1);
})().catch((e) => { console.error("CRASH", e); process.exit(2); });
