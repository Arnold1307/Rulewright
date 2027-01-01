# Contract RoomContract

## book(String room, LocalDate arrival, LocalDate departure): void

- Requires: `#arrival != null and #departure != null`
- ROOM-1 [SPEC-7#AK-1] Departure is after arrival: `IllegalArgumentException` when `#departure <= #arrival`
- ROOM-2 [SPEC-7#AK-2] No room is booked twice: `RoomTaken` when `#departure > #arrival and @jdbcTemplate.queryForObject('SELECT COUNT(*) FROM booking WHERE room = ? AND arrival < ? AND departure > ?', T(Integer), #room, #departure, #arrival) > 0`
- ROOM-3 [SPEC-7#AK-3] Exactly one booking is added: `@jdbcTemplate.queryForObject('SELECT COUNT(*) FROM booking WHERE room = ? AND arrival = ? AND departure = ?', T(Integer), #room, #arrival, #departure) == old(@jdbcTemplate.queryForObject('SELECT COUNT(*) FROM booking WHERE room = ? AND arrival = ? AND departure = ?', T(Integer), #room, #arrival, #departure)) + 1`
- Changes at most the tables: booking
