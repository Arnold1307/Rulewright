package example;

public class InsufficientFunds extends RuntimeException {
    public InsufficientFunds(String account) { super("Account " + account + " has insufficient funds"); }
}
