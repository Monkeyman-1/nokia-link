package javax.microedition.pim;

/** Only to compile against: the Nokia has the real one. The numbers are from the JSR-75 documentation. */
public abstract class PIM {
    public static final int EVENT_LIST = 2, WRITE_ONLY = 2, READ_WRITE = 3;

    public static PIM getInstance() { return null; }

    public abstract PIMList openPIMList(int type, int mode) throws PIMException;
}
