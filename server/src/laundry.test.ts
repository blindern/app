import assert from "node:assert/strict"
import { test } from "node:test"
import { Laundry } from "./laundry.ts"

function setup(start = "2027-01-06T12:00") {
  let now = Temporal.PlainDateTime.from(start)
  const laundry = new Laundry(() => now)
  return {
    laundry,
    at: (time: string) => (now = Temporal.PlainDateTime.from(time)),
    slot: (room: string, slotStart: string, user = "ola") =>
      laundry
        .rooms(user)
        .find((r) => r.id === room)!
        .slots.find((s) => s.start === slotStart)!,
  }
}
const code = (expected: string) => (e: unknown) =>
  (e as { code: string }).code === expected
const SIX = "2027-01-06T18"

test("opens at 06 and last start is 23", () => {
  const { laundry } = setup()
  const slots = laundry.rooms("ola")[0]!.slots.filter((s) => s.start.startsWith("2027-01-07"))
  assert.equal(slots[0]!.start, "2027-01-07T06")
  assert.equal(slots.at(-1)!.start, "2027-01-07T23")
  assert.throws(() => laundry.book("nordfloy", "2027-01-07T05", "ola", 1), code("closed"))
})

test("booking takes machines, and repeating it changes nothing", () => {
  const { laundry, slot } = setup()
  laundry.book("nordfloy", SIX, "ola", 2)
  laundry.book("nordfloy", SIX, "ola", 2)
  assert.equal(slot("nordfloy", SIX).free, 3)
  assert.equal(slot("nordfloy", SIX).mine!.machines, 2)
  assert.throws(() => laundry.book("nordfloy", SIX, "kari", 4), code("full"))
  laundry.release("nordfloy", SIX, "ola")
  assert.equal(slot("nordfloy", SIX).free, 5)
})

test("one week ahead, to the hour", () => {
  const { laundry } = setup()
  const { slots } = laundry.rooms("ola")[0]!
  assert.deepEqual([slots[0]!.start, slots.at(-1)!.start], ["2027-01-06T12", "2027-01-13T12"])
  laundry.book("nordfloy", "2027-01-13T12", "ola", 1)
  assert.throws(() => laundry.book("nordfloy", "2027-01-13T13", "ola", 1), code("too_early"))
})

test("five machines per hour across both rooms", () => {
  const { laundry } = setup()
  laundry.book("nordfloy", SIX, "ola", 3)
  assert.throws(() => laundry.book("vestfloy", SIX, "ola", 3), code("too_many"))
  laundry.book("vestfloy", SIX, "ola", 2)
})

test("Vestfløy has one dryer too few, and 23 has none", () => {
  const { laundry, slot } = setup()
  laundry.book("vestfloy", SIX, "ola", 3)
  laundry.book("vestfloy", SIX, "kari", 2)
  assert.equal(slot("vestfloy", SIX, "ola").mine!.dryers, 3)
  assert.equal(slot("vestfloy", SIX, "per").dryers, 0)
  assert.equal(slot("vestfloy", SIX, "kari").dryers, 1)
  assert.equal(slot("vestfloy", SIX, "kari").mine!.dryers, 1)
  laundry.book("nordfloy", "2027-01-06T23", "ola", 2)
  assert.equal(slot("nordfloy", "2027-01-06T23").mine!.dryers, 0)
})

test("unclaimed machines can be taken from five past", () => {
  const { laundry, at, slot } = setup()
  laundry.book("nordfloy", SIX, "ola", 3)
  laundry.book("nordfloy", SIX, "kari", 2)
  at("2027-01-06T18:04")
  laundry.checkIn("nordfloy", SIX, "kari")
  assert.throws(() => laundry.book("nordfloy", SIX, "per", 1), code("full"))
  at("2027-01-06T18:05")
  assert.equal(slot("nordfloy", SIX, "per").unclaimed, 3)
  laundry.book("nordfloy", SIX, "per", 1)
  assert.equal(slot("nordfloy", SIX, "per").mine!.checkedIn, true)
  laundry.checkIn("nordfloy", SIX, "ola")
  assert.equal(slot("nordfloy", SIX, "ola").mine!.machines, 2)
})

test("the booking is gone when all its machines are taken", () => {
  const { laundry, at } = setup()
  laundry.book("nordfloy", SIX, "ola", 3)
  at("2027-01-06T18:05")
  laundry.book("nordfloy", SIX, "per", 5)
  assert.throws(() => laundry.checkIn("nordfloy", SIX, "ola"), code("not_found"))
})

test("latecomer keeps the machines if nobody took them", () => {
  const { laundry, at, slot } = setup()
  laundry.book("nordfloy", SIX, "ola", 3)
  at("2027-01-06T18:08")
  laundry.checkIn("nordfloy", SIX, "ola")
  assert.equal(slot("nordfloy", SIX, "per").free, 2)
})

test("shows who has booked, but not no-shows", () => {
  const { laundry, at, slot } = setup()
  laundry.book("nordfloy", SIX, "ola", 1)
  laundry.book("nordfloy", SIX, "kari", 2)
  at("2027-01-06T18:02")
  laundry.checkIn("nordfloy", SIX, "kari")
  const kari = { username: "kari", machines: 2, checkedIn: true }
  assert.deepEqual(slot("nordfloy", SIX, "per").bookings, [{ username: "ola", machines: 1, checkedIn: false }, kari])
  assert.deepEqual(slot("vestfloy", SIX).bookings, [])
  at("2027-01-06T18:59")
  assert.deepEqual(slot("nordfloy", SIX, "per").bookings, [kari])
  assert.equal(slot("nordfloy", SIX, "per").free, 0)
  at("2027-01-06T19:00")
  assert.equal(slot("nordfloy", SIX, "per"), undefined)
})

test("own unclaimed machines are not counted as free", () => {
  const { laundry, at, slot } = setup()
  laundry.book("nordfloy", SIX, "ola", 3)
  at("2027-01-06T18:06")
  assert.equal(slot("nordfloy", SIX, "ola").free, 2)
  assert.equal(slot("nordfloy", SIX, "per").free, 5)
})

test("nothing can start after ten past", () => {
  const { laundry, at } = setup()
  laundry.book("nordfloy", SIX, "ola", 1)
  at("2027-01-06T18:10")
  assert.throws(() => laundry.checkIn("nordfloy", SIX, "ola"), code("not_now"))
  assert.throws(() => laundry.book("nordfloy", SIX, "per", 1), code("too_late"))
})

test("own bookings stay listed until the dryers are done", () => {
  const { laundry, at } = setup()
  laundry.book("nordfloy", SIX, "ola", 1)
  at("2027-01-06T18:02")
  laundry.checkIn("nordfloy", SIX, "ola")
  at("2027-01-06T19:59")
  assert.equal(laundry.mine("ola").length, 1)
  at("2027-01-06T20:00")
  assert.equal(laundry.mine("ola").length, 0)
})

test("machines in use can't be given back", () => {
  const { laundry, at, slot } = setup()
  laundry.book("nordfloy", SIX, "ola", 3)
  at("2027-01-06T18:02")
  laundry.checkIn("nordfloy", SIX, "ola")
  assert.throws(() => laundry.release("nordfloy", SIX, "ola"), code("started"))
  assert.throws(() => laundry.book("nordfloy", SIX, "ola", 2), code("started"))
  laundry.book("nordfloy", SIX, "ola", 4)
  assert.equal(slot("nordfloy", SIX).free, 1)
})

test("a repeated booking doesn't say that you are there", () => {
  const { laundry, at, slot } = setup()
  laundry.book("nordfloy", SIX, "ola", 2)
  at("2027-01-06T18:00")
  laundry.book("nordfloy", SIX, "ola", 2)
  at("2027-01-06T18:05")
  assert.equal(slot("nordfloy", SIX, "kari").unclaimed, 2)
})

test("no-shows leave the list and the dryers", () => {
  const { laundry, at, slot } = setup()
  laundry.book("vestfloy", SIX, "kari", 3)
  laundry.book("vestfloy", SIX, "ola", 2)
  at("2027-01-06T18:04")
  laundry.checkIn("vestfloy", SIX, "ola")
  assert.equal(laundry.mine("ola")[0]!.dryers, 1)
  at("2027-01-06T18:10")
  assert.equal(laundry.mine("ola")[0]!.dryers, 2)
  assert.equal(laundry.mine("kari").length, 0)
  assert.equal(slot("vestfloy", SIX, "kari").mine, null)
})

test("the last hour has no drying hour to wait for", () => {
  const { laundry, at } = setup("2027-01-06T23:00")
  laundry.book("nordfloy", "2027-01-06T23", "ola", 1)
  assert.equal(laundry.mine("ola").length, 1)
  at("2027-01-07T00:00")
  assert.equal(laundry.mine("ola").length, 0)
})
