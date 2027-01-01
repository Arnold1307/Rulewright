package example;

import io.github.arnold1307.rulewright.test.*;
import java.math.*;
import java.time.LocalDate;
import java.util.*;
import org.springframework.boot.test.context.*;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;

/** Two services written by an AI, and typical bugs the contract must reject. */
@SpringBootTest
@TestValues({"Berlin", "Hamburg"})
@TestValues(type = int.class, value = {"-1", "0", "1", "2", "3", "7", "12"})
@TestValues(type = LocalDate.class, value = {"2026-03-08", "2026-03-09", "2026-03-10", "2026-03-12", "2026-03-15", "2026-03-16", "2026-03-20", "2026-03-22", "2026-03-25"})
class PilotTest {
    @TestConfiguration static class Broken {
        @Bean(defaultCandidate = false) InvoiceContract roundedHalfUp() {
            return (amount, installments) -> {
                if (installments < 1 || amount.signum() < 0) throw new IllegalArgumentException();
                return new ArrayList<>(Collections.nCopies(installments, amount.divide(BigDecimal.valueOf(installments), 2, RoundingMode.HALF_UP)));
            };
        }
        @Bean(defaultCandidate = false) InvoiceContract remainderInLastInstallment() {
            return (amount, installments) -> {
                if (installments < 1 || amount.signum() < 0) throw new IllegalArgumentException();
                BigDecimal base = amount.divide(BigDecimal.valueOf(installments), 2, RoundingMode.DOWN);
                var l = new ArrayList<>(Collections.nCopies(installments - 1, base));
                l.add(amount.subtract(base.multiply(BigDecimal.valueOf(installments - 1))));
                return l;
            };
        }
        @Bean(defaultCandidate = false) RoomContract departureDayBlocked(JdbcTemplate db) {
            return new RoomService(db) {
                @Override protected boolean isFree(String room, LocalDate arrival, LocalDate departure) {
                    return db.queryForObject("SELECT COUNT(*) FROM booking WHERE room = ? AND arrival <= ? AND departure >= ?", Integer.class, room, departure, arrival) == 0;
                }
            };
        }
        @Bean(defaultCandidate = false) RoomContract enclosingForgotten(JdbcTemplate db) {
            return new RoomService(db) {
                @Override protected boolean isFree(String room, LocalDate arrival, LocalDate departure) {
                    return db.queryForObject("SELECT COUNT(*) FROM booking WHERE room = ? AND ((arrival <= ? AND departure > ?) OR (arrival < ? AND departure >= ?))",
                            Integer.class, room, arrival, arrival, departure, departure) == 0;
                }
            };
        }
        @Bean(defaultCandidate = false) RoomContract writesOnTheSide(JdbcTemplate db) {
            return new RoomService(db) {
                @Override public void book(String room, LocalDate arrival, LocalDate departure) {
                    super.book(room, arrival, departure);
                    db.update("INSERT INTO audit_log (text) VALUES (?)", room);
                }
            };
        }
    }

    @ContractApproval({InvoiceContract.class, RoomContract.class}) void contractsAreApproved() {}
    @ContractTest(value = InvoiceContract.class, bean = "invoiceService") void invoice() {}
    @ContractTest(value = InvoiceContract.class, bean = "roundedHalfUp", expectViolation = true) void roundingError() {}
    @ContractTest(value = InvoiceContract.class, bean = "remainderInLastInstallment", expectViolation = true) void remainderInLastInstallment() {}
    @ContractTest(value = RoomContract.class, bean = "roomService") void room() {}
    @ContractTest(value = RoomContract.class, bean = "departureDayBlocked", expectViolation = true) void departureDay() {}
    @ContractTest(value = RoomContract.class, bean = "enclosingForgotten", expectViolation = true) void enclosing() {}
    @ContractTest(value = RoomContract.class, bean = "writesOnTheSide", expectViolation = true) void sideEffect() {}
}
