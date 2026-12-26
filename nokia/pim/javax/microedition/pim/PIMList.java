package javax.microedition.pim;

public interface PIMList {
    java.util.Enumeration items() throws PIMException;

    boolean isSupportedField(int field);

    void close() throws PIMException;
}
