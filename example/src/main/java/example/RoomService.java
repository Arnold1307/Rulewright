package example;

import java.time.LocalDate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RoomService implements RoomContract {
    protected final JdbcTemplate db;
    public RoomService(JdbcTemplate db) { this.db = db; }

    @Override @Transactional
    public void book(String room, LocalDate arrival, LocalDate departure) {
        if (!departure.isAfter(arrival)) throw new IllegalArgumentException("Departure must be after arrival");
        if (!isFree(room, arrival, departure)) throw new RoomTaken(room);
        db.update("INSERT INTO booking (room, arrival, departure) VALUES (?, ?, ?)", room, arrival, departure);
    }
    protected boolean isFree(String room, LocalDate arrival, LocalDate departure) {
        return db.queryForObject("SELECT COUNT(*) FROM booking WHERE room = ? AND arrival < ? AND departure > ?", Integer.class, room, departure, arrival) == 0;
    }
}
