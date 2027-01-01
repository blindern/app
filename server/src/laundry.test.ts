import assert from "node:assert/strict"
import { test } from "node:test"
import { Laundry } from "./laundry.ts"

function setup(start = "2027-01-06T12:00") {
  let now = Temporal.PlainDateTime.from(start)
  const laundry = new Laundry(() => now)
  const slots = (room: string, user = "ola") =>
    laundry.rooms(user, (name) => name.toUpperCase()).find((r) => r.id === room)!.slots
  return {
    laundry,
    at: (time: string) => (now = Temporal.PlainDateTime.from(time)),
    slots,
    slot: (room: string, slotStart: string, user?: string) => slots(room, user).find((s) => s.start === slotStart)!,
  }
}
const code = (expected: string) => (e: unknown) => (e as { code: string }).code === expected
const SIX = "2027-01-06T18"

test("opens at 06, last start is 23, and one week ahead to the hour", () => {
  const { laundry, slots } = setup()
  const starts = slots("nordfloy").map((s) => s.start)
  assert.deepEqual([starts[0], starts.at(-1)], ["2027-01-06T12", "2027-01-13T12"])
  const thursday = starts.filter((s) => s.startsWith("2027-01-07"))
  assert.deepEqual([thursday[0], thursday.at(-1)], ["2027-01-07T06", "2027-01-07T23"])
  laundry.book("nordfloy", "2027-01-13T12", "ola", [1])
  assert.throws(() => laundry.book("nordfloy", "2027-01-13T13", "ola", [1]), code("too_early"))
  for (const start of ["2027-01-07T05", "2027-01-07T24"])
    assert.throws(() => laundry.book("nordfloy", start, "ola", [1]), code("closed"))
})

test("booking, changing and giving back machines", () => {
  const { laundry, slot } = setup()
  laundry.book("nordfloy", SIX, "ola", [2, 1])
  laundry.book("nordfloy", SIX, "ola", [1, 2])
  assert.deepEqual(slot("nordfloy", SIX, "kari").bookings, [
    { machine: 1, name: "OLA", mine: false },
    { machine: 2, name: "OLA", mine: false },
  ])
  assert.throws(() => laundry.book("nordfloy", SIX, "kari", [2, 3]), code("taken"))
  laundry.book("nordfloy", SIX, "ola", [2, 3])
  assert.deepEqual(laundry.mine("ola"), [{ room: "nordfloy", start: SIX, machines: [2, 3] }])
  laundry.book("nordfloy", SIX, "ola", [])
  assert.deepEqual(slot("nordfloy", SIX).bookings, [])
})

test("five machines per hour across both rooms", () => {
  const { laundry } = setup()
  laundry.book("nordfloy", SIX, "ola", [1, 2, 3])
  assert.throws(() => laundry.book("vestfloy", SIX, "ola", [1, 2, 4]), code("too_many"))
  laundry.book("vestfloy", SIX, "ola", [1, 2])
})

test("unknown and broken machines are refused", () => {
  const { laundry } = setup()
  for (const machines of [[6], [1, 1], ["1"], 2])
    assert.throws(() => laundry.book("nordfloy", SIX, "ola", machines), code("invalid"))
  assert.throws(() => laundry.book("vestfloy", SIX, "ola", [3]), code("broken"))
})

test("nothing can change after ten past, but the hour is still shown", () => {
  const { laundry, at, slot } = setup()
  laundry.book("nordfloy", SIX, "ola", [1])
  at("2027-01-06T18:09")
  laundry.book("nordfloy", SIX, "ola", [1, 2])
  assert.equal(slot("nordfloy", SIX).open, true)
  at("2027-01-06T18:10")
  assert.throws(() => laundry.book("nordfloy", SIX, "ola", []), code("too_late"))
  assert.equal(slot("nordfloy", SIX).open, false)
  assert.equal(slot("nordfloy", SIX).bookings.length, 2)
  at("2027-01-06T19:00")
  assert.equal(slot("nordfloy", SIX), undefined)
})

test("own bookings stay listed until the dryers are done", () => {
  const { laundry, at } = setup()
  laundry.book("nordfloy", "2027-01-06T23", "ola", [1])
  laundry.book("nordfloy", SIX, "ola", [1])
  assert.deepEqual(laundry.mine("ola").map((b) => b.start), [SIX, "2027-01-06T23"])
  at("2027-01-06T19:59")
  assert.equal(laundry.mine("ola").length, 2)
  at("2027-01-06T20:00")
  assert.equal(laundry.mine("ola").length, 1)
  at("2027-01-07T00:00")
  assert.equal(laundry.mine("ola").length, 0)
})
