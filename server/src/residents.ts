const groups = {
  uka: "UKA",
  festforeningen: "Festforeningen",
  idrett: "Idrettsforeningen",
  bibliotek: "Biblioteket",
  it: "IT-gruppa",
}

const people: [string, ...string[]][] = [
  ["Anna Eksempel", groups.festforeningen],
  ["Bjørn Prøve", groups.bibliotek],
  ["Camilla Testesen", groups.uka, groups.idrett],
  ["Daniel Modell"],
  ["Eline Utkast", groups.idrett],
  ["Fredrik Skisse", groups.it],
  ["Guro Mønster", groups.uka],
  ["Håkon Påfunn"],
  ["Ingrid Oppdiktet", groups.bibliotek, groups.festforeningen],
  ["Jonas Figur"],
  ["Kari Kladd", groups.uka],
  ["Lars Liksom", groups.idrett],
  ["Marte Mal"],
  ["Nils Notat", groups.it, groups.uka],
  ["Oda Øvelse"],
  ["Petter Påskudd", groups.festforeningen],
  ["Ragnhild Rekvisitt"],
  ["Sindre Simulert", groups.idrett],
  ["Tuva Tenkt", groups.bibliotek],
  ["Øyvind Ånd"],
]

export const residents = people.map(([name, ...memberOf], i) => ({
  // No real username has a space, so nobody gets the made-up bookings.
  username: `test ${name.split(" ")[0]!.toLowerCase()}`,
  name,
  // Not a valid Norwegian number, so a test call reaches no one.
  phone: i % 7 === 6 ? null : `+470000${String(1001 + i)}`,
  groups: memberOf,
}))

export const movedOut = { username: "test ulrik", name: "Ulrik Utflyttet" }
