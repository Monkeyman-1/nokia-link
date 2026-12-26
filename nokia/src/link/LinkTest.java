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
        if (phone != null) phone.stop();
    }

    void quit() {
        destroyApp(true);
        notifyDestroyed();
    }
}
