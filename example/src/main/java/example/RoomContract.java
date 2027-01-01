package example;

import io.github.arnold1307.rulewright.*;
import java.time.LocalDate;

/** Room booking. The next guest may arrive on the departure day. */
public interface RoomContract {
    String OVERLAPPING = "@jdbcTemplate.queryForObject('SELECT COUNT(*) FROM booking WHERE room = ? AND arrival < ? AND departure > ?',"
            + " T(Integer), #room, #departure, #arrival)";
    String MATCHING_BOOKINGS = "@jdbcTemplate.queryForObject('SELECT COUNT(*) FROM booking WHERE room = ? AND arrival = ? AND departure = ?',"
            + " T(Integer), #room, #arrival, #departure)";

    @Requires("#arrival != null and #departure != null")
    @ThrowsWhen(id = "ROOM-1", text = "Departure is after arrival", when = "#departure <= #arrival", exception = IllegalArgumentException.class,
           criteria = "SPEC-7#AK-1")
    @ThrowsWhen(id = "ROOM-2", text = "No room is booked twice", when = "#departure > #arrival and " + OVERLAPPING + " > 0",
           exception = RoomTaken.class, criteria = "SPEC-7#AK-2")
    @Rule(id = "ROOM-3", text = "Exactly one booking is added", old = MATCHING_BOOKINGS, holds = MATCHING_BOOKINGS + " == #old[0] + 1",
           criteria = "SPEC-7#AK-3")
    @Modifies("booking")
    void book(String room, LocalDate arrival, LocalDate departure);
}
