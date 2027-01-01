# Contract AccountContract

Always holds:

- `total() == 150`

## balance(String account): long

- No contract of its own

## total(): long

- No contract of its own

## transfer(String source, String destination, long amount): void

- TRF-1 Only positive amounts: `IllegalArgumentException` when `#amount <= 0`
- TRF-2 Source and destination differ: `IllegalArgumentException` when `#source == #destination`
- TRF-3 No overdraft: `InsufficientFunds` when `balance(#source) < #amount`
- TRF-4 The source is debited by exactly the amount: `balance(#source) == old(balance(#source)) - #amount`
- TRF-5 The full amount arrives: `balance(#destination) == old(balance(#destination)) + #amount`
- TRF-6 No money is lost according to the database, counted independently of this class: `@jdbcTemplate.queryForObject('SELECT SUM(balance) FROM account', T(Long)) == 150`
- Changes at most the tables: account
