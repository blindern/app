export const rooms = [
  { id: "vestfloy", name: "Vestfløy", washers: 5, dryers: 4 },
  { id: "nordfloy", name: "Nordfløy", washers: 5, dryers: 5 },
]

const OPENS = 6
const LAST_HOUR = 23
const MAX_PER_HOUR = 5
const START_MINUTES = 10
const DAYS_AHEAD = 7

export interface Booking {
  room: string
  start: string
  machine: number
  username: string
}

/** A machine out of order, so that the apps have one to show. */
const fault = { room: "vestfloy", kind: "washers", machine: 3, note: "Lekker" }

export class LaundryError extends Error {
  code: string
  constructor(code: string, message: string) {
    super(message)
    this.code = code
  }
}

const pad = (n: number) => String(n).padStart(2, "0")
const hourOf = (t: Temporal.PlainDateTime) => `${t.toPlainDate().toString()}T${pad(t.hour)}`

/** The same rules as in intern. */
export class Laundry {
  private bookings: Booking[]
  private now: () => Temporal.PlainDateTime

  constructor(now: () => Temporal.PlainDateTime, bookings: Booking[] = []) {
    this.now = now
    this.bookings = bookings
  }

  rooms(username: string, nameOf: (username: string) => string) {
    const now = this.now()
    const starts = Array.from({ length: DAYS_AHEAD + 1 }, (_, days) =>
      Array.from(
        { length: LAST_HOUR - OPENS + 1 },
        (_, i) => `${now.toPlainDate().add({ days }).toString()}T${pad(OPENS + i)}`,
      ),
    )
      .flat()
      .filter((start) => start >= hourOf(now) && start <= this.last())
    return rooms.map((room) => {
      const machines = (kind: "washers" | "dryers") =>
        Array.from({ length: room[kind] }, (_, i) => ({
          number: i + 1,
          fault: fault.room === room.id && fault.kind === kind && fault.machine === i + 1 ? fault.note : null,
        }))
      return {
        id: room.id,
        name: room.name,
        washers: machines("washers"),
        dryers: machines("dryers"),
        slots: starts.map((start) => ({
          start,
          open: start >= this.first(),
          bookings: this.bookings
            .filter((b) => b.room === room.id && b.start === start)
            .sort((a, b) => a.machine - b.machine)
            .map((b) => ({ machine: b.machine, name: nameOf(b.username), mine: b.username === username })),
        })),
      }
    })
  }

  /** Until the dryers are done. */
  mine(username: string) {
    const now = this.now()
    const own = this.bookings.filter((b) => {
      const hoursInUse = b.start.endsWith(String(LAST_HOUR)) ? 1 : 2
      return b.username === username && b.start > hourOf(now.subtract({ hours: hoursInUse }))
    })
    return [...Map.groupBy(own, (b) => `${b.start} ${b.room}`)]
      .sort(([a], [b]) => a.localeCompare(b))
      .map(([, bookings]) => ({
        room: bookings[0]!.room,
        start: bookings[0]!.start,
        machines: bookings.map((b) => b.machine).sort((a, b) => a - b),
      }))
  }

  /** Sets which machines someone has, so that a repeated request is harmless. */
  book(roomId: string, start: string, username: string, machines: unknown) {
    const room = rooms.find((r) => r.id === roomId)
    if (!room) throw new LaundryError("not_found", "Ukjent vaskeri.")
    if (!/^\d{4}-\d{2}-\d{2}T\d{2}$/.test(start) || !Array.isArray(machines))
      throw new LaundryError("invalid", "Ugyldig bestilling.")
    const hour = Number(start.slice(-2))
    if (hour < OPENS || hour > LAST_HOUR) throw new LaundryError("closed", "Vaskeriet er åpent fra 06 til 00.")
    if (start < this.first()) throw new LaundryError("too_late", "Det er for sent å endre denne timen.")
    if (start > this.last()) throw new LaundryError("too_early", "Du kan bestille én uke i forveien.")
    if (
      !machines.every((m) => Number.isInteger(m) && m >= 1 && m <= room.washers) ||
      new Set(machines).size !== machines.length
    )
      throw new LaundryError("invalid", "Ukjent maskin.")

    const inHour = this.bookings.filter((b) => b.start === start)
    const own = inHour.filter((b) => b.room === roomId && b.username === username)
    const wanted = machines.filter((m) => !own.some((b) => b.machine === m))
    if (wanted.length > 0) {
      const elsewhere = inHour.filter((b) => b.room !== roomId && b.username === username)
      if (elsewhere.length + machines.length > MAX_PER_HOUR)
        throw new LaundryError("too_many", "Du kan ha inntil fem maskiner samme time.")
      if (roomId === fault.room && wanted.includes(fault.machine))
        throw new LaundryError("broken", `Maskin ${fault.machine} er ute av drift.`)
      if (inHour.some((b) => b.room === roomId && wanted.includes(b.machine)))
        throw new LaundryError("taken", "Noen andre rakk å bestille før deg.")
    }
    this.bookings = [
      ...this.bookings.filter((b) => !own.includes(b)),
      ...machines.map((machine) => ({ room: roomId, start, machine, username })),
    ]
  }

  /** Machines may only be started during the first ten minutes. */
  private first() {
    const now = this.now()
    return hourOf(now.minute < START_MINUTES ? now : now.add({ hours: 1 }))
  }

  private last() {
    return hourOf(this.now().add({ days: DAYS_AHEAD }))
  }
}
