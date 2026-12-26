package link;

/** Checks the gym timer's counting. */
public class GymCheck {
    static void is(String what, Object want, Object got) {
        if (!want.equals(got)) throw new AssertionError(what + ": wanted " + want + ", got " + got);
    }
    public static void main(String[] a) {
        Gym g = new Gym();
        g.sets = 3; g.work = 0; g.rest = 60;
        g.start(1000);
        is("counts up", 5, g.seconds(6900));
        is("waits for a key", Gym.NOTHING, g.tick(500000));
        g.next(10000);
        is("rest", Gym.REST, g.phase());
        is("counts down", 60, g.seconds(10001));
        is("quiet", Gym.NOTHING, g.tick(60000));
        is("three", Gym.SOON, g.tick(67500));
        is("only once", Gym.NOTHING, g.tick(67600));
        g.pause(68000);
        is("paused", 2, g.seconds(99000));
        is("no sound while paused", Gym.NOTHING, g.tick(200000));
        g.pause(168000);
        is("goes on", 2, g.seconds(168000));
        is("rest over", Gym.CHANGED, g.tick(170000));
        is("second set", Gym.WORK, g.phase());
        g.next(171000); g.next(172000); g.next(173000);
        is("done", Gym.DONE, g.phase());
        is("all sets", 3, g.finished());
        g.work = 20; g.rest = 10; g.start(0);
        is("catches up", Gym.CHANGED, g.tick(65000));
        is("third set", 2, g.finished());
        is("part way", 15, g.seconds(65000));
        g.rest = 0; g.start(0); g.tick(61000);
        is("no rest", Gym.DONE, g.phase());
        g.load("7,30,90");
        is("kept", "7 sets, 0:30 work, 1:30 rest", g.plan());
        g.load("junk"); g.load("99,-5,x");
        is("limits", "20,0,90", g.save());
        System.out.println("Gym timer OK");
    }
}
