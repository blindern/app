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
  const response = await fetch(`${base}/oidc/authorization`, {
    method: "POST",
    redirect: "manual",
    body: new URLSearchParams({ username, code_challenge: challenge, state: "s" }),
  })
  const url = new URL(response.headers.get("location")!)
  assert.equal(url.searchParams.get("state"), "s")
  return url.searchParams.get("code")!
}
const token = (form: Record<string, string>) =>
  fetch(`${base}/oidc/token`, { method: "POST", body: new URLSearchParams(form) })
const exchange = (code: string, code_verifier = verifier) =>
  token({ grant_type: "authorization_code", code, code_verifier })
const refresh = (refresh_token: string) => token({ grant_type: "refresh_token", refresh_token })
const logIn = async (username: string) => json(exchange(await code(username)))
const json = async (response: Response | Promise<Response>) => (await (await response).json()) as any
const get = (path: string, token: string, init = {}) =>
  fetch(base + path, { headers: { authorization: `Bearer ${token}` }, ...init })

test("login gives a token that works until it expires", async () => {
  const { access_token } = await logIn("test anna")
  assert.equal((await json(get("/me", access_token))).name, "Anna Eksempel")
  assert.equal((await get("/residents", access_token)).status, 200)
  await fetch(`${base}/test/expire`, { method: "POST" })
  assert.equal((await get("/me", access_token)).status, 401)
})

test("a refresh token gives new tokens once", async () => {
  const { refresh_token } = await logIn("test anna")
  const { access_token } = await json(refresh(refresh_token))
  assert.equal((await get("/me", access_token)).status, 200)
  const again = await refresh(refresh_token)
  assert.equal(again.status, 400)
  assert.deepEqual(await again.json(), { error: "invalid_grant" })
})

test("a code works once, and only with the right verifier", async () => {
  assert.equal((await exchange(await code("test anna"), "wrong")).status, 400)
  const once = await code("test anna")
  assert.equal((await exchange(once)).status, 200)
  assert.equal((await exchange(once)).status, 400)
})

test("those who have moved out are refused", async () => {
  const { access_token } = await logIn("test ulrik")
  const response = await get("/me", access_token)
  assert.equal(response.status, 403)
  assert.equal((await json(response)).code, "not_resident")
})

test("residents and laundry need login", async () => {
  for (const path of ["/residents", "/laundry/rooms", "/laundry/mine"])
    assert.equal((await fetch(base + path)).status, 401)
})

test("booking over the API", async () => {
  const { access_token } = await logIn("test anna")
  const path = "/laundry/nordfloy/2027-01-12T07/booking"
  const booked = await json(get(path, access_token, { method: "PUT", body: '{"machines":1}' }))
  assert.deepEqual(booked.bookings.map((b: { start: string }) => b.start), ["2027-01-12T07"])
  assert.deepEqual(await json(get("/laundry/mine", access_token)), booked)
  const other = await logIn("test bjørn")
  const { rooms } = await json(get("/laundry/rooms", other.access_token))
  const slot = rooms[1].slots.find((s: { start: string }) => s.start === "2027-01-12T07")
  assert.deepEqual(slot.bookings.find((b: { name: string }) => b.name === "Anna Eksempel"), {
    name: "Anna Eksempel",
    machines: 1,
    checkedIn: false,
  })
  assert.equal(slot.mine, null)
  assert.equal((await get(path, access_token, { method: "PUT", body: '{"machines":9}' })).status, 409)
  assert.deepEqual(await json(get(path, access_token, { method: "DELETE" })), { bookings: [] })
})
