package link;

/** Ticks on the checklists, as the lists change on the A17. */
public class TicksCheck {
    static void check(boolean ok, String what) {
        if (!ok) { System.out.println("FAILED: " + what); System.exit(1); }
    }

    public static void main(String[] a) {
        String[][] l = Ticks.lists(Wire.split(Wire.fields(new String[] {"1", "Home", "2", "Keys", "Wallet", "Empty", "0", "Trip", "1", "Keys"}), 2));
        check(l.length == 3 && l[0].length == 3 && l[1].length == 1 && l[2][1].equals("Keys"), "reading lists");
        check(Ticks.lists(new String[] {"1", "Home", "9", "Keys"})[0].length == 2, "a list cut short");
        check(Ticks.lists(new String[] {"1", "Home", "-4", "x", "y"}).length > 0, "an odd count");
        Ticks t = new Ticks();
        t.flip("Home", "Keys");
        t.flip("Home", "Wallet");
        t.flip("Home", "Wallet");
        t.flip("Trip", "Keys");
        check(t.on("Home", "Keys") && !t.on("Home", "Wallet") && t.count("Home", new String[] {"Keys", "Wallet"}) == 1, "ticking");
        Ticks later = new Ticks();
        later.load(t.save());
        check(later.on("Home", "Keys") && later.on("Trip", "Keys"), "remembering");
        later.clear("Home");
        check(!later.on("Home", "Keys") && later.on("Trip", "Keys"), "starting one again");
        t.keep(new String[][] {{"Home", "Wallet"}, {"Trip", "Keys"}});
        check(!t.on("Home", "Keys") && t.on("Trip", "Keys"), "forgetting a line that has gone");
        later.load("");
        check(later.save().equals(""), "nothing ticked");
        System.out.println("Checklists OK");
    }
}
