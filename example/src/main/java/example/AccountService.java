package example;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AccountService implements AccountContract {
    private final JdbcTemplate db;
    public AccountService(JdbcTemplate db) { this.db = db; }

    @Override public long balance(String account) {
        return db.queryForObject("SELECT balance FROM account WHERE name = ?", Long.class, account);
    }
    @Override public long total() { return db.queryForObject("SELECT SUM(balance) FROM account", Long.class); }

    @Override @Transactional
    public void transfer(String source, String destination, long amount) {
        validate(source, destination, amount);
        post(source, -amount);
        post(destination, amount);
    }
    protected void validate(String source, String destination, long amount) {
        if (amount <= 0) throw new IllegalArgumentException("Amount must be positive");
        if (source.equals(destination)) throw new IllegalArgumentException("Source and destination are the same");
        if (balance(source) < amount) throw new InsufficientFunds(source);
    }
    protected void post(String account, long amount) {
        db.update("UPDATE account SET balance = balance + ? WHERE name = ?", amount, account);
    }
}
