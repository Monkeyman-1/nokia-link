package uk.a17link.test;

import android.app.ActivityOptions;
import android.app.Notification;
import android.app.PendingIntent;
import android.content.Context;
import android.os.Build;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import java.util.Locale;

/** Watches for WhatsApp's incoming call notification. It ignores every other notification. */
public class Calls extends NotificationListenerService {
    static final String WHATSAPP = "com.whatsapp";

    private static String key;
    private static PendingIntent answer;
    private static PendingIntent decline;

    @Override public void onNotificationPosted(StatusBarNotification n) {
        if (!WHATSAPP.equals(n.getPackageName())) return;
        Notification note = n.getNotification();
        if (!Notification.CATEGORY_CALL.equals(note.category)) return;
        PendingIntent[] buttons = buttons(note);
        LinkService link = LinkService.live;
        if (buttons[0] == null) {
            // A call notification with nothing to answer: the call is already under way, or was missed.
            if (n.getKey().equals(key)) forget(link);
            return;
        }
        boolean fresh = !n.getKey().equals(key);
        key = n.getKey();
        answer = buttons[0];
        decline = buttons[1];
        if (fresh && link != null) link.call(name(note));
    }

    @Override public void onNotificationRemoved(StatusBarNotification n) {
        if (n.getKey().equals(key)) forget(LinkService.live);
    }

    private static void forget(LinkService link) {
        key = null;
        answer = null;
        decline = null;
        if (link != null) link.callEnded();
    }

    private static String name(Notification n) {
        CharSequence who = n.extras.getCharSequence(Notification.EXTRA_TITLE);
        return who == null ? "WhatsApp call" : who.toString();
    }

    /** Finds the answer and decline buttons, in that order. Either can be null. */
    static PendingIntent[] buttons(Notification n) {
        Bundle x = n.extras;
        PendingIntent yes = x.getParcelable("android.answerIntent");
        PendingIntent no = x.getParcelable("android.declineIntent");
        if (n.actions != null) {
            for (Notification.Action a : n.actions) {
                String t = a.title == null ? "" : a.title.toString().toLowerCase(Locale.ROOT);
                if (yes == null && (t.contains("answer") || t.contains("accept") || t.contains("annehmen"))) {
                    yes = a.actionIntent;
                }
                if (no == null && (t.contains("decline") || t.contains("reject") || t.contains("ablehnen"))) {
                    no = a.actionIntent;
                }
            }
        }
        return new PendingIntent[] {yes, no};
    }

    /** Presses a button on the call notification, and says how it went. */
    static String press(Context c, boolean yes) {
        PendingIntent p = yes ? answer : decline;
        if (p == null) return key == null ? "No WhatsApp call to " + (yes ? "answer" : "decline")
            : "WhatsApp gave no " + (yes ? "answer" : "decline") + " button";
        try {
            ActivityOptions o = ActivityOptions.makeBasic();
            if (Build.VERSION.SDK_INT >= 34) {
                o.setPendingIntentBackgroundActivityStartMode(
                    ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED);
            }
            p.send(c, 0, null, null, null, null, o.toBundle());
            return yes ? "Answer was pressed. Talk on the A17" : "Decline was pressed";
        } catch (PendingIntent.CanceledException e) {
            return "The call had already ended";
        }
    }
}
