package example;

import io.github.arnold1307.rulewright.*;

/** Owned by a human. The AI implements against it and does not change this file. */
@Invariant("total() == 150")
public interface AccountContract {
    long balance(String account);
    long total();

    @ThrowsWhen(id = "TRF-1", text = "Only positive amounts", when = "#amount <= 0", exception = IllegalArgumentException.class)
    @ThrowsWhen(id = "TRF-2", text = "Source and destination differ", when = "#source == #destination", exception = IllegalArgumentException.class)
    @ThrowsWhen(id = "TRF-3", text = "No overdraft", when = "balance(#source) < #amount", exception = InsufficientFunds.class)
    @Rule(id = "TRF-4", text = "The source is debited by exactly the amount",
           old = "balance(#source)", holds = "balance(#source) == #old[0] - #amount")
    @Rule(id = "TRF-5", text = "The full amount arrives",
           old = "balance(#destination)", holds = "balance(#destination) == #old[0] + #amount")
    @Rule(id = "TRF-6", text = "No money is lost according to the database, counted independently of this class",
           holds = "@jdbcTemplate.queryForObject('SELECT SUM(balance) FROM account', T(Long)) == 150")
    @Modifies("account")
    void transfer(String source, String destination, long amount);
}
