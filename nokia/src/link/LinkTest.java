package link;

import javax.microedition.lcdui.Display;
import javax.microedition.midlet.MIDlet;

public class LinkTest extends MIDlet {
    private Phone phone;

    protected void startApp() {
        if (phone == null) {
            phone = new Phone(this);
            phone.start();
        }
        Display.getDisplay(this).setCurrent(phone.screen);
    }

    protected void pauseApp() { }

    protected void destroyApp(boolean unconditional) {
        if (phone == null) return;
        // The red key closes the app, and nobody pressing it during a call wants the call to go on.
        phone.hangUpNow();
        phone.closing(quitting ? "with Exit" : (phone.screen.talking() || phone.screen.ringing())
            ? "by the phone, during a call" : "by the phone");
        phone.stop();
    }

    private boolean quitting;

    void quit() {
        quitting = true;
        destroyApp(true);
        notifyDestroyed();
    }
}
