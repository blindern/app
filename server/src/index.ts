import { createHash, randomBytes } from "node:crypto"
import { createServer } from "node:http"
import type { IncomingMessage, ServerResponse } from "node:http"
import { Laundry, LaundryError, rooms } from "./laundry.ts"
import type { Booking } from "./laundry.ts"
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
const nameOf = (username: string) => residents.find((r) => r.username === username)!.name

/** Who has machine 1 to 5 in an hour. Most people book all of them. */
const hourPatterns = ["aaaaa", "aaaaa", "aaaaa", "aabbb", "aaa  ", " aaab", "aa aa", "", "", "", "", ""]

function seed() {
  const hour = now().round({ smallestUnit: "hour", roundingMode: "floor" })
  let random = 2
  const next = (max: number) => {
    random = (random * 48271) % 2147483647
    return Math.floor((random / 2147483647) * max)
  }
  // Anna is the one the tests log in as.
  const others = residents.slice(1)
  const bookings: Booking[] = []
  for (let h = 0; h < 7 * 24; h++) {
    const time = hour.add({ hours: h })
    if (time.hour < 6) continue
    for (const room of rooms) {
      const pattern = hourPatterns[next(hourPatterns.length)]!
      const first = next(others.length)
      ;[...pattern].forEach((person, i) => {
        if (person === " ") return
        const { username } = others[(first + (person === "a" ? 0 : 1)) % others.length]!
        bookings.push({ room: room.id, start: time.toString().slice(0, 13), machine: i + 1, username })
      })
    }
  }
  laundry = new Laundry(now, bookings)
}

async function fromIntern(path: string): Promise<unknown> {
  const response = await fetch(INTERN + path, { signal: AbortSignal.timeout(10_000) })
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

function currentUser({ headers: { authorization } }: IncomingMessage) {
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
  ["GET", "/residents", ({ request }) => {
    currentUser(request)
    return { residents }
  }],
  ["GET", "/laundry/rooms", ({ request }) => ({
    notice: "Dette er en testserver. Bestillingene er oppdiktede, så skriv deg fortsatt opp på lista i vaskeriet.",
    rooms: laundry.rooms(currentUser(request).username, nameOf),
  })],
  ["GET", "/laundry/mine", ({ request }) => ({ bookings: laundry.mine(currentUser(request).username) })],
  ["PUT", "/laundry/:room/:start/booking", async ({ request, params }) => {
    const { username } = currentUser(request)
    const { machines } = await body(request)
    laundry.book(params.room!, params.start!, username, machines)
    return { bookings: laundry.mine(username) }
  }],
  ["DELETE", "/laundry/:room/:start/booking", ({ request, params }) => {
    const { username } = currentUser(request)
    laundry.book(params.room!, params.start!, username, [])
    return { bookings: laundry.mine(username) }
  }],
  // Makes the access tokens expire, so that the app has to refresh.
  ["POST", "/test/expire", () => accessTokens.clear()],
  ["GET", "/test/clock", () => ({ time: now().toString({ smallestUnit: "second" }) })],
  ["POST", "/test/clock", async ({ request }) => {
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
server.listen(port, "127.0.0.1", () =>
  console.log(`http://localhost:${port}, klokka er ${now().toString({ smallestUnit: "minute" })}`),
)
