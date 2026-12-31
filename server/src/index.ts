import { createHash, randomBytes } from "node:crypto"
import { createServer } from "node:http"
import type { IncomingMessage, ServerResponse } from "node:http"
import { Laundry, LaundryError, rooms } from "./laundry.ts"
import { buildPlan } from "./plan.ts"
import type { CalendarEntry, MenuEntry } from "./plan.ts"
import { movedOut, residents } from "./residents.ts"

const APP_REDIRECT = "no.foreningenbs.app://login"

class HttpError extends Error {
  status: number
  code: string
  constructor(status: number, code: string, message: string) {
    super(message)
    this.status = status
    this.code = code
  }
}

const realNow = () => Temporal.Now.plainDateTimeISO("Europe/Oslo")
let offset = new Temporal.Duration()
const now = () => realNow().add(offset)
const setClock = (time: string) => {
  offset = realNow().until(Temporal.PlainDateTime.from(time), { largestUnit: "hours" })
}

let laundry = new Laundry(now)

function ignoreRefusal(action: () => void) {
  try {
    action()
  } catch (e) {
    if (!(e instanceof LaundryError)) throw e
  }
}

function seed() {
  const target = now()
  const hour = target.round({ smallestUnit: "hour", roundingMode: "floor" })
  let seedTime = hour.subtract({ hours: 1 })
  laundry = new Laundry(() => seedTime)
  let random = 7
  const next = (max: number) => (random = (random * 48271) % 2147483647) % max
  for (let h = 0; h < 7 * 24; h++) {
    const start = hour.add({ hours: h })
    if (start.hour < 6) continue
    const busy = start.hour >= 16 && start.hour <= 21 ? 3 : start.hour >= 10 ? 2 : 1
    for (const room of rooms)
      for (let n = next(busy + 1); n > 0; n--) {
        const { username } = residents[1 + next(residents.length - 1)]!
        const machines = 1 + next(3)
        ignoreRefusal(() => laundry.book(room.id, start.toString().slice(0, 13), username, machines))
      }
  }
  // Half of those with a booking in the running hour have shown up.
  seedTime = target
  const running = hour.toString().slice(0, 13)
  if (target.minute < 10 && hour.hour >= 6)
    residents.forEach((r, i) => {
      if (i % 2) return
      for (const room of rooms) ignoreRefusal(() => laundry.checkIn(room.id, running, r.username))
    })
  laundry.useClock(now)
}

const cache = new Map<string, { at: number; value: unknown }>()
async function fetchJson<T>(url: string): Promise<T> {
  const hit = cache.get(url)
  if (hit && Date.now() - hit.at < 10 * 60_000) return hit.value as T
  const response = await fetch(url, { signal: AbortSignal.timeout(10_000) })
  if (!response.ok) throw new HttpError(502, "upstream", "Fikk ikke hentet planen.")
  const value = await response.json()
  cache.set(url, { at: Date.now(), value })
  return value as T
}

const codes = new Map<string, { username: string; challenge: string }>()
const tokens = new Map<string, string>()
const secret = () => randomBytes(32).toString("base64url")

function currentUser(request: IncomingMessage) {
  const token = request.headers.authorization?.replace(/^Bearer /, "")
  const username = token && tokens.get(token)
  if (!username) throw new HttpError(401, "unauthorized", "Du må logge inn.")
  const user = residents.find((r) => r.username === username)
  if (!user) throw new HttpError(403, "not_resident", "Dette er bare for beboere.")
  return user
}

async function body(request: IncomingMessage): Promise<Record<string, unknown>> {
  let text = ""
  for await (const chunk of request) text += chunk
  try {
    return JSON.parse(text)
  } catch {
    throw new HttpError(400, "invalid", "Ugyldig forespørsel.")
  }
}

function dateParam(url: URL, name: string) {
  try {
    return Temporal.PlainDate.from(url.searchParams.get(name) ?? "")
  } catch {
    throw new HttpError(400, "invalid", "Ugyldig dato.")
  }
}

const escape = (s: string) => s.replace(/[&<>"]/g, (c) => `&#${c.charCodeAt(0)};`)

const loginPage = (challenge: string, state: string) => `<!doctype html><html lang="nb"><meta charset="utf-8">
<meta name="viewport" content="width=device-width"><title>Testinnlogging</title>
<style>body{font:17px system-ui;background:#fff4da;color:#271c18;margin:24px}button{font:inherit;display:block;width:100%;text-align:left;padding:14px;margin:8px 0;border:0;border-radius:12px;background:#fffdf7;color:inherit}</style>
<h1>Testinnlogging</h1><p>Her kommer den vanlige innloggingen. Velg en oppdiktet beboer:</p>
<form method="post" action="login"><input type="hidden" name="code_challenge" value="${escape(challenge)}"><input type="hidden" name="state" value="${escape(state)}">
${[...residents.slice(0, 5), movedOut].map((r) => `<button name="username" value="${r.username}">${r.name}</button>`).join("")}</form></html>`

type Context = {
  request: IncomingMessage
  response: ServerResponse
  url: URL
  params: Record<string, string | undefined>
}

const routes: [string, string, (c: Context) => unknown][] = [
  ["GET", "/plan", async ({ url }) => {
    const from = dateParam(url, "from")
    const to = dateParam(url, "to")
    const days = from.until(to).days
    if (days < 0 || days > 366) throw new HttpError(400, "invalid", "Ugyldig periode.")
    const [menu, calendar] = await Promise.all([
      fetchJson<MenuEntry[]>(`https://foreningenbs.no/intern/api/matmeny/data?from=${from}&to=${to}`),
      fetchJson<CalendarEntry[]>("https://foreningenbs.no/calendar-api/events"),
    ])
    return { days: buildPlan(from, to, menu, calendar) }
  }],
  ["GET", "/login", ({ url, response }) => {
    const challenge = url.searchParams.get("code_challenge")
    const state = url.searchParams.get("state")
    if (!challenge || !state) throw new HttpError(400, "invalid", "Ugyldig innlogging.")
    response.setHeader("content-type", "text/html; charset=utf-8")
    response.end(loginPage(challenge, state))
  }],
  ["POST", "/login", async ({ request, response }) => {
    let text = ""
    for await (const chunk of request) text += chunk
    const form = new URLSearchParams(text)
    const code = secret()
    codes.set(code, { username: form.get("username") ?? "", challenge: form.get("code_challenge") ?? "" })
    setTimeout(() => codes.delete(code), 60_000).unref()
    response.writeHead(302, { location: `${APP_REDIRECT}?${new URLSearchParams({ code, state: form.get("state") ?? "" })}` })
    response.end()
  }],
  ["POST", "/token", async ({ request }) => {
    const { code, code_verifier } = await body(request)
    const login = codes.get(String(code))
    codes.delete(String(code))
    const challenge = createHash("sha256").update(String(code_verifier)).digest("base64url")
    if (!login || login.challenge !== challenge)
      throw new HttpError(400, "invalid", "Innloggingen er utløpt. Prøv igjen.")
    if (!residents.some((r) => r.username === login.username))
      throw new HttpError(403, "not_resident", "Dette er bare for beboere.")
    const token = secret()
    tokens.set(token, login.username)
    return { token }
  }],
  ["POST", "/logout", ({ request }) => {
    tokens.delete(request.headers.authorization?.replace(/^Bearer /, "") ?? "")
  }],
  ["GET", "/me", ({ request }) => currentUser(request)],
  ["GET", "/residents", ({ request }) => {
    currentUser(request)
    return { residents }
  }],
  ["GET", "/laundry", ({ request, url }) => {
    const user = currentUser(request)
    return { rooms: laundry.day(dateParam(url, "date").toString(), user.username) }
  }],
  ["GET", "/laundry/mine", ({ request }) => ({ bookings: laundry.mine(currentUser(request).username) })],
  ["PUT", "/laundry/:room/:start/booking", async ({ request, params }) => {
    const user = currentUser(request)
    const { machines } = await body(request)
    laundry.book(params.room!, params.start!, user.username, Number(machines))
    return { bookings: laundry.mine(user.username) }
  }],
  ["DELETE", "/laundry/:room/:start/booking", ({ request, params }) => {
    const { username } = currentUser(request)
    laundry.release(params.room!, params.start!, username)
    return { bookings: laundry.mine(username) }
  }],
  ["POST", "/laundry/:room/:start/check-in", ({ request, params }) => {
    const { username } = currentUser(request)
    laundry.checkIn(params.room!, params.start!, username)
    return { bookings: laundry.mine(username) }
  }],
  ["GET", "/test/clock", () => ({ time: now().toString({ smallestUnit: "second" }) })],
  ["POST", "/test/clock", async ({ request }) => {
    if (process.env.TEST_CLOCK === "off") throw new HttpError(403, "locked", "Klokka er låst på denne serveren.")
    const { time, reset } = await body(request)
    if (time === null) offset = new Temporal.Duration()
    else if (time !== undefined) setClock(String(time))
    if (reset) seed()
    return { time: now().toString({ smallestUnit: "second" }) }
  }],
]

const compiled = routes.map(
  ([method, pathname, handle]) => [method, new URLPattern({ pathname }), handle] as const,
)

const server = createServer(async (request, response) => {
  const url = new URL(request.url ?? "/", "http://localhost")
  const send = (status: number, value?: unknown) => {
    if (value === undefined) return response.writeHead(status).end()
    response.writeHead(status, { "content-type": "application/json" }).end(JSON.stringify(value))
  }
  try {
    for (const [method, pattern, handle] of compiled) {
      const match = method === request.method && pattern.exec(url)
      if (!match) continue
      const value = await handle({ request, response, url, params: match.pathname.groups })
      if (!response.writableEnded) send(value === undefined ? 204 : 200, value)
      return
    }
    throw new HttpError(404, "not_found", "Finnes ikke.")
  } catch (e) {
    if (e instanceof HttpError) send(e.status, { code: e.code, message: e.message })
    else if (e instanceof LaundryError) send(409, { code: e.code, message: e.message })
    else {
      console.error(e)
      send(500, { code: "error", message: "Noe gikk galt." })
    }
  }
})

if (process.env.TEST_TIME) setClock(process.env.TEST_TIME)
seed()
const port = Number(process.env.PORT ?? 8787)
server.listen(port, process.env.HOST ?? "127.0.0.1", () =>
  console.log(`http://localhost:${port}, klokka er ${now().toString({ smallestUnit: "minute" })}`),
)
