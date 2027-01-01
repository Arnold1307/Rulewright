package example;

public class RoomTaken extends RuntimeException {
    public RoomTaken(String room) { super("Room " + room + " is taken"); }
}
