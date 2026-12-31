import { createHash, randomBytes } from "node:crypto"
import { createServer } from "node:http"
import type { IncomingMessage, ServerResponse } from "node:http"
import { Laundry, LaundryError, rooms } from "./laundry.ts"
import type { Slot } from "./laundry.ts"
import { movedOut, residents } from "./residents.ts"

const APP_REDIRECT = "no.foreningenbs.app://login"
const INTERN = process.env.INTERN ?? "https://foreningenbs.no/intern/api/app"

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
/** Those who have booked, also real users with `REAL_USERS`. */
const names = new Map(residents.map((r) => [r.username, r.name]))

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

async function fromIntern(path: string, authorization = ""): Promise<any> {
  const response = await fetch(INTERN + path, {
    headers: { authorization },
    signal: AbortSignal.timeout(10_000),
  })
  if (response.ok) return response.json()
  if (response.status >= 500) throw new HttpError(502, "upstream", "Noe gikk galt.")
  const { code, message } = (await response.json()) as { code: string; message: string }
  throw new HttpError(response.status, code, message)
}

const codes = new Map<string, { username: string; challenge: string }>()
const accessTokens = new Map<string, string>()
const refreshTokens = new Map<string, string>()
const secret = () => randomBytes(32).toString("base64url")

function issueTokens(username: string) {
  const [access_token, refresh_token] = [secret(), secret()]
  accessTokens.set(access_token, username)
  refreshTokens.set(refresh_token, username)
  return { token_type: "Bearer", expires_in: 3600, access_token, refresh_token }
}

async function currentUser({ headers: { authorization } }: IncomingMessage): Promise<{ username: string; name: string }> {
  if (process.env.REAL_USERS) return fromIntern("/me", authorization)
  const username = accessTokens.get(authorization?.replace(/^Bearer /, "") ?? "")
  if (!username) throw new HttpError(401, "unauthorized", "Du må logge inn.")
  const user = residents.find((r) => r.username === username)
  if (!user) throw new HttpError(403, "not_resident", "Dette er bare for beboere.")
  return user
}

async function readText(request: IncomingMessage) {
  let text = ""
  for await (const chunk of request) text += chunk
  return text
}

async function body(request: IncomingMessage): Promise<Record<string, unknown>> {
  try {
    return JSON.parse(await readText(request))
  } catch {
    throw new HttpError(400, "invalid", "Ugyldig forespørsel.")
  }
}

const escape = (s: string) => s.replace(/[&<>"]/g, (c) => `&#${c.charCodeAt(0)};`)

const loginPage = (challenge: string, state: string) => `<!doctype html><html lang="nb"><meta charset="utf-8">
<meta name="viewport" content="width=device-width"><title>Testinnlogging</title>
<style>body{font:17px system-ui;background:#fff4da;color:#271c18;margin:24px}button{font:inherit;display:block;width:100%;text-align:left;padding:14px;margin:8px 0;border:0;border-radius:12px;background:#fffdf7;color:inherit}</style>
<h1>Testinnlogging</h1><p>Her kommer den vanlige innloggingen. Velg en oppdiktet beboer:</p>
<form method="post" action="authorization"><input type="hidden" name="code_challenge" value="${escape(challenge)}"><input type="hidden" name="state" value="${escape(state)}">
${[...residents.slice(0, 5), movedOut].map((r) => `<button name="username" value="${r.username}">${r.name}</button>`).join("")}</form></html>`

type Context = {
  request: IncomingMessage
  response: ServerResponse
  url: URL
  params: Record<string, string | undefined>
}

const routes: [string, string, (c: Context) => unknown][] = [
  ["GET", "/plan", ({ url }) => fromIntern(`/plan${url.search}`)],
  // The same as SimpleSAMLphp has, but without a password.
  ["GET", "/oidc/authorization", ({ url, response }) => {
    const challenge = url.searchParams.get("code_challenge")
    const state = url.searchParams.get("state")
    if (!challenge || !state) throw new HttpError(400, "invalid", "Ugyldig innlogging.")
    response.setHeader("content-type", "text/html; charset=utf-8")
    response.end(loginPage(challenge, state))
  }],
  ["POST", "/oidc/authorization", async ({ request, response }) => {
    const form = new URLSearchParams(await readText(request))
    const code = secret()
    codes.set(code, { username: form.get("username") ?? "", challenge: form.get("code_challenge") ?? "" })
    setTimeout(() => codes.delete(code), 60_000).unref()
    response.writeHead(302, { location: `${APP_REDIRECT}?${new URLSearchParams({ code, state: form.get("state") ?? "" })}` })
    response.end()
  }],
  ["POST", "/oidc/token", async ({ request, response }) => {
    const form = new URLSearchParams(await readText(request))
    const take = <T>(from: Map<string, T>, name: string) => {
      const key = form.get(name) ?? ""
      const value = from.get(key)
      from.delete(key)
      return value
    }
    const refused = () => {
      response.writeHead(400, { "content-type": "application/json" }).end('{"error":"invalid_grant"}')
    }
    if (form.get("grant_type") === "refresh_token") {
      const username = take(refreshTokens, "refresh_token")
      return username ? issueTokens(username) : refused()
    }
    const login = take(codes, "code")
    const challenge = createHash("sha256").update(form.get("code_verifier") ?? "").digest("base64url")
    return login?.challenge === challenge ? issueTokens(login.username) : refused()
  }],
  ["GET", "/me", ({ request }) => currentUser(request)],
  ["GET", "/residents", async ({ request }) => {
    await currentUser(request)
    return { residents }
  }],
  ["GET", "/laundry/rooms", async ({ request }) => {
    const { username } = await currentUser(request)
    const named = (slot: Slot) => ({
      ...slot,
      bookings: slot.bookings.map(({ username, ...b }) => ({ name: names.get(username), ...b })),
    })
    return { rooms: laundry.rooms(username).map((room) => ({ ...room, slots: room.slots.map(named) })) }
  }],
  ["GET", "/laundry/mine", async ({ request }) => ({ bookings: laundry.mine((await currentUser(request)).username) })],
  ["PUT", "/laundry/:room/:start/booking", async ({ request, params }) => {
    const user = await currentUser(request)
    const { machines } = await body(request)
    laundry.book(params.room!, params.start!, user.username, Number(machines))
    names.set(user.username, user.name)
    return { bookings: laundry.mine(user.username) }
  }],
  ["DELETE", "/laundry/:room/:start/booking", async ({ request, params }) => {
    const { username } = await currentUser(request)
    laundry.release(params.room!, params.start!, username)
    return { bookings: laundry.mine(username) }
  }],
  ["POST", "/laundry/:room/:start/check-in", async ({ request, params }) => {
    const { username } = await currentUser(request)
    laundry.checkIn(params.room!, params.start!, username)
    return { bookings: laundry.mine(username) }
  }],
  // Makes the access tokens expire, so that the app has to refresh.
  ["POST", "/test/expire", () => accessTokens.clear()],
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
