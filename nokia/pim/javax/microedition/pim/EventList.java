package javax.microedition.pim;

public interface EventList extends PIMList {
    Event createEvent();

    void removeEvent(Event event) throws PIMException;
}
