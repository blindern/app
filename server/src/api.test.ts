import assert from "node:assert/strict"
import { spawn } from "node:child_process"
import { createHash } from "node:crypto"
import { after, before, test } from "node:test"

const port = 8799
const base = `http://localhost:${port}`
const server = spawn(process.execPath, ["src/index.ts"], {
  env: { ...process.env, PORT: String(port), TEST_TIME: "2027-01-06T18:03" },
  stdio: ["ignore", "pipe", "inherit"],
})
before(
  () =>
    new Promise((resolve, reject) => {
      server.stdout.once("data", resolve)
      server.once("exit", () => reject(new Error("The server did not start")))
    }),
)
after(() => server.kill())

const verifier = "a-verifier-that-only-the-app-knows"
const challenge = createHash("sha256").update(verifier).digest("base64url")

async function code(username: string) {
  const response = await fetch(`${base}/login`, {
    method: "POST",
    redirect: "manual",
    body: new URLSearchParams({ username, code_challenge: challenge, state: "s" }),
  })
  const url = new URL(response.headers.get("location")!)
  assert.equal(url.searchParams.get("state"), "s")
  return url.searchParams.get("code")!
}
const exchange = (code: string, code_verifier = verifier) =>
  fetch(`${base}/token`, { method: "POST", body: JSON.stringify({ code, code_verifier }) })
const json = async (response: Response | Promise<Response>) => (await (await response).json()) as any
const get = (path: string, token: string, init = {}) =>
  fetch(base + path, { headers: { authorization: `Bearer ${token}` }, ...init })

test("login gives a token that works until logout", async () => {
  const { token } = await json(exchange(await code("anna")))
  assert.equal((await json(get("/me", token))).name, "Anna Eksempel")
  assert.equal((await get("/residents", token)).status, 200)
  assert.equal((await get("/logout", token, { method: "POST" })).status, 204)
  assert.equal((await get("/me", token)).status, 401)
})

test("the login form works below a path, as on foreningenbs.no", async () => {
  const page = await (await fetch(`${base}/login?code_challenge=c&state=s`)).text()
  const action = page.match(/<form[^>]* action="([^"]*)"/)![1]!
  assert.equal(new URL(action, "https://foreningenbs.no/app-test/login").pathname, "/app-test/login")
})

test("a code works once, and only with the right verifier", async () => {
  assert.equal((await exchange(await code("anna"), "wrong")).status, 400)
  const once = await code("anna")
  assert.equal((await exchange(once)).status, 200)
  assert.equal((await exchange(once)).status, 400)
})

test("those who have moved out are refused", async () => {
  const response = await exchange(await code("ulrik"))
  assert.equal(response.status, 403)
  assert.equal((await json(response)).code, "not_resident")
})

test("residents and laundry need login", async () => {
  for (const path of ["/residents", "/laundry?date=2027-01-06", "/laundry/mine"])
    assert.equal((await fetch(base + path)).status, 401)
})

test("a date that does not exist is refused", async () => {
  const { token } = await json(exchange(await code("anna")))
  assert.equal((await get("/laundry?date=2027-01-32", token)).status, 400)
})

test("booking over the API", async () => {
  const { token } = await json(exchange(await code("anna")))
  const path = "/laundry/nordfloy/2027-01-12T07/booking"
  const booked = await json(get(path, token, { method: "PUT", body: '{"machines":1}' }))
  assert.deepEqual(booked.bookings.map((b: { start: string }) => b.start), ["2027-01-12T07"])
  assert.deepEqual(await json(get("/laundry/mine", token)), booked)
  assert.equal((await get(path, token, { method: "PUT", body: '{"machines":9}' })).status, 409)
  assert.deepEqual(await json(get(path, token, { method: "DELETE" })), { bookings: [] })
})
