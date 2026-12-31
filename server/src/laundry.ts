export const rooms = [
  { id: "vestfloy", name: "Vestfløy", washers: 5, dryers: 4 },
  { id: "nordfloy", name: "Nordfløy", washers: 5, dryers: 5 },
] as const

type Room = (typeof rooms)[number]

const OPENS = 6
const LAST_HOUR = 23
const MAX_PER_HOUR = 5
const CLAIM_MINUTES = 5
const START_MINUTES = 10
const DAYS_AHEAD = 7

interface Booking {
  room: string
  start: string
  username: string
  machines: number
  checkedIn: boolean
}

export interface OwnBooking {
  room: string
  start: string
  machines: number
  dryers: number
  checkedIn: boolean
}

export interface Slot {
  start: string
  free: number
  /** Booked by others, but not claimed in time, so anyone can take them now. */
  unclaimed: number
  /** Dryers you can get in the following hour, own ones included. */
  dryers: number
  mine: OwnBooking | null
  bookings: { username: string; machines: number; checkedIn: boolean }[]
}

export class LaundryError extends Error {
  code: string
  constructor(code: string, message: string) {
    super(message)
    this.code = code
  }
}

const pad = (n: number) => String(n).padStart(2, "0")
const parse = (start: string) => Temporal.PlainDateTime.from(`${start}:00`)
const format = (t: Temporal.PlainDateTime) =>
  `${t.toPlainDate().toString()}T${pad(t.hour)}`

const started = () =>
  new LaundryError("started", "Du har sagt at du er her, så maskinene er i bruk.")

export class Laundry {
  private bookings: Booking[] = []
  private now: () => Temporal.PlainDateTime

  constructor(now: () => Temporal.PlainDateTime) {
    this.now = now
  }

  useClock(now: () => Temporal.PlainDateTime) {
    this.now = now
  }

  rooms(username: string) {
    const today = this.now().toPlainDate()
    const starts = Array.from({ length: DAYS_AHEAD + 1 }, (_, day) =>
      Array.from(
        { length: LAST_HOUR - OPENS + 1 },
        (_, i) => `${today.add({ days: day }).toString()}T${pad(OPENS + i)}`,
      ),
    ).flat()
    return rooms.map((room) => ({
      ...room,
      slots: starts.map((start) => this.slot(room, start, username)).filter(
        (slot) =>
          slot.mine ||
          (this.isRunning(slot.start) && slot.bookings.length > 0) ||
          !(this.isOver(slot.start) || this.isTooEarly(slot.start)),
      ),
    }))
  }

  mine(username: string): OwnBooking[] {
    return this.bookings
      .filter((b) => b.username === username && !this.isDone(b))
      .sort((a, b) => a.start.localeCompare(b.start))
      .map((b) => this.own(b))
  }

  /** Sets the number of machines, so that a repeated request is harmless. */
  book(roomId: string, start: string, username: string, machines: number) {
    const room = this.validate(roomId, start)
    if (!Number.isInteger(machines) || machines < 1 || machines > MAX_PER_HOUR)
      throw new LaundryError("invalid", "Velg mellom 1 og 5 maskiner.")
    if (this.isOver(start))
      throw new LaundryError("too_late", "Det er for sent å starte denne timen.")
    if (this.isTooEarly(start))
      throw new LaundryError("too_early", "Du kan bestille én uke i forveien.")

    const elsewhere = this.bookings
      .filter(
        (b) =>
          b.start === start && b.username === username && b.room !== roomId,
      )
      .reduce((sum, b) => sum + b.machines, 0)
    if (elsewhere + machines > MAX_PER_HOUR)
      throw new LaundryError(
        "too_many",
        "Du kan ha inntil fem maskiner samme time.",
      )

    const existing = this.find(roomId, start, username)
    const available = room.washers - this.taken(roomId, start, existing)
    if (machines > available)
      throw new LaundryError(
        "full",
        available > 0 ? `Det er bare ${available} igjen.` : "Timen er full.",
      )

    if (existing?.machines === machines) return
    if (existing?.checkedIn && machines < existing.machines) throw started()

    // Whoever books in the running hour is standing by the machines.
    const checkedIn = this.isRunning(start)
    if (existing) {
      existing.machines = machines
      existing.checkedIn ||= checkedIn
    } else {
      this.bookings.push({ room: roomId, start, username, machines, checkedIn })
    }
    this.dropOvertaken(room, start)
  }

  release(roomId: string, start: string, username: string) {
    this.validate(roomId, start)
    const booking = this.find(roomId, start, username)
    if (booking?.checkedIn) throw started()
    this.bookings = this.bookings.filter((b) => b !== booking)
  }

  checkIn(roomId: string, start: string, username: string) {
    const room = this.validate(roomId, start)
    const booking = this.find(roomId, start, username)
    if (!booking)
      throw new LaundryError("not_found", "Du har ikke denne timen lenger.")
    if (booking.checkedIn) return
    if (!this.isRunning(start) || this.isOver(start))
      throw new LaundryError(
        "not_now",
        "Du kan si at du er her fra hel til ti over hel.",
      )
    booking.checkedIn = true
    this.dropOvertaken(room, start)
  }

  private slot(room: Room, start: string, username: string): Slot {
    const own = this.find(room.id, start, username)
    const over = this.isOver(start)
    const taken = this.taken(room.id, start, own) + (own?.machines ?? 0)
    return {
      start,
      free: over ? 0 : Math.max(0, room.washers - taken),
      unclaimed:
        over || !this.isPastClaim(start)
          ? 0
          : this.at(room.id, start)
              .filter((b) => !b.checkedIn && b !== own)
              .reduce((sum, b) => sum + b.machines, 0),
      dryers: this.dryersLeft(room.id, start, own),
      mine: own && !this.isDone(own) ? this.own(own) : null,
      bookings: this.at(room.id, start)
        .filter((b) => b.checkedIn || !over)
        .map(({ username, machines, checkedIn }) => ({ username, machines, checkedIn })),
    }
  }

  private own(booking: Booking): OwnBooking {
    const { room, start, machines, checkedIn } = booking
    return {
      room,
      start,
      machines,
      dryers: Math.min(machines, this.dryersLeft(room, start, booking)),
      checkedIn,
    }
  }

  /** Dryers follow the wash one hour later, first booked first served. */
  private dryersLeft(roomId: string, start: string, own?: Booking) {
    if (parse(start).hour === LAST_HOUR) return 0
    const bookings = this.at(roomId, start)
    const before = own ? bookings.slice(0, bookings.indexOf(own)) : bookings
    const claimedOnly = this.isPastClaim(start)
    const taken = before
      .filter((b) => b.checkedIn || !claimedOnly)
      .reduce((sum, b) => sum + b.machines, 0)
    return Math.max(0, rooms.find((r) => r.id === roomId)!.dryers - taken)
  }

  private taken(roomId: string, start: string, except?: Booking) {
    const claimedOnly = this.isPastClaim(start)
    return this.at(roomId, start)
      .filter((b) => b !== except && (b.checkedIn || !claimedOnly))
      .reduce((sum, b) => sum + b.machines, 0)
  }

  /** Unclaimed bookings keep the machines that are left after someone took over. */
  private dropOvertaken(room: Room, start: string) {
    if (!this.isPastClaim(start)) return
    const left = room.washers - this.taken(room.id, start)
    for (const b of this.at(room.id, start))
      if (!b.checkedIn) b.machines = Math.min(b.machines, left)
    this.bookings = this.bookings.filter((b) => b.machines > 0)
  }

  private at(roomId: string, start: string) {
    return this.bookings.filter((b) => b.room === roomId && b.start === start)
  }

  private find(roomId: string, start: string, username: string) {
    return this.at(roomId, start).find((b) => b.username === username)
  }

  private validate(roomId: string, start: string) {
    const room = rooms.find((r) => r.id === roomId)
    if (!room) throw new LaundryError("not_found", "Ukjent vaskeri.")
    if (!/^\d{4}-\d{2}-\d{2}T\d{2}$/.test(start))
      throw new LaundryError("invalid", "Ugyldig tidspunkt.")
    let hour: number
    try {
      hour = parse(start).hour
    } catch {
      throw new LaundryError("invalid", "Ugyldig tidspunkt.")
    }
    if (hour < OPENS)
      throw new LaundryError("closed", "Vaskeriet er åpent fra 06 til 00.")
    return room
  }

  private isRunning(start: string) {
    return format(this.now()) === start
  }

  private isPastClaim(start: string) {
    const now = this.now()
    return (
      start < format(now) ||
      (this.isRunning(start) && now.minute >= CLAIM_MINUTES)
    )
  }

  /** Machines may only be started during the first ten minutes. */
  private isOver(start: string) {
    const now = this.now()
    return (
      start < format(now) ||
      (this.isRunning(start) && now.minute >= START_MINUTES)
    )
  }

  private isTooEarly(start: string) {
    return start > format(this.now().add({ days: DAYS_AHEAD }))
  }

  /** Never started, or both the wash and the drying hour are over. */
  private isDone(booking: Booking) {
    if (!booking.checkedIn) return this.isOver(booking.start)
    const hours = parse(booking.start).hour === LAST_HOUR ? 0 : 1
    return format(this.now().subtract({ hours })) > booking.start
  }
}
