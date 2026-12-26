package javax.microedition.pim;

public interface PIMItem {
    int ATTR_NONE = 0;

    int countValues(int field);

    void addString(int field, int attributes, String value);

    void addDate(int field, int attributes, long value);

    String getString(int field, int index);

    long getDate(int field, int index);

    void commit() throws PIMException;
}
