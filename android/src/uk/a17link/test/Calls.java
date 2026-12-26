package uk.a17link.test;

import android.app.ActivityOptions;
import android.app.Notification;
import android.app.PendingIntent;
import android.content.Context;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import java.util.Locale;

/** Sees the A17's notifications. Follows WhatsApp calls itself, and hands messages to Notes. */
public class Calls extends NotificationListenerService {
    static final String WHATSAPP = "com.whatsapp";
    /** Between ringing and talking, WhatsApp may have no notification for a moment. */
    private static final int GAP_MS = 1500;
    private static final int NONE = 0, RINGING = 1, TALKING = 2;

    // Everything here is only touched on the main thread.
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static final Runnable ended = () -> say(NONE);
    private static String ringKey, talkKey;
    private static PendingIntent answer, decline, hangUp;
    private static String who = "WhatsApp call";
    private static int said = NONE;
    private static String lastSeen = "";

    @Override public void onListenerConnected() {
        StatusBarNotification[] all = getActiveNotifications();
        if (all != null) for (StatusBarNotification n : all) seen(n, false);
    }

    @Override public void onNotificationPosted(StatusBarNotification n) {
        seen(n, true);
    }

    private void seen(StatusBarNotification n, boolean live) {
        if (WHATSAPP.equals(n.getPackageName())) posted(this, n.getKey(), n.getNotification());
        Notes.posted(this, n.getKey(), n.getPackageName(), n.getPostTime(), n.getNotification(), live);
    }

    @Override public void onNotificationRemoved(StatusBarNotification n) {
        removed(n.getKey());
        Notes.removed(n.getKey());
    }

    static void posted(Context c, String key, Notification n) {
        PendingIntent[] b = buttons(n);
        boolean call = Notification.CATEGORY_CALL.equals(n.category) || (b[2] != null && (n.flags & Notification.FLAG_ONGOING_EVENT) != 0);
        if (!call) return;
        note(c, n);
        if (key.equals(ringKey)) stopRinging();
        if (key.equals(talkKey)) stopTalking();
        if (b[0] != null) {
            ringKey = key;
            answer = b[0];
            decline = b[1];
            who = name(n);
        } else if (b[2] != null) {
            if (said == NONE) who = name(n);
            talkKey = key;
            hangUp = b[2];
        }
        now();
    }

    static void removed(String key) {
        if (key.equals(ringKey)) stopRinging();
        else if (key.equals(talkKey)) stopTalking();
        else return;
        now();
    }

    private static void stopRinging() {
        ringKey = null;
        answer = null;
        decline = null;
    }

    private static void stopTalking() {
        talkKey = null;
        hangUp = null;
    }

    private static void now() {
        main.removeCallbacks(ended);
        int state = ringKey != null ? RINGING : talkKey != null ? TALKING : NONE;
        if (state != NONE) say(state);
        else if (said != NONE) main.postDelayed(ended, GAP_MS);
    }

    private static void say(int state) {
        if (state == said) return;
        said = state;
        LinkService link = LinkService.live;
        if (link == null) return;
        if (state == RINGING) link.call(who);
        else if (state == TALKING) link.inCall(who);
        else link.callEnded();
    }

    /** Tells a Nokia that has just linked about a call that is already there. */
    static void again() {
        int state = said;
        if (state == NONE) return;
        said = NONE;
        say(state);
    }

    /** Writes down which buttons WhatsApp offers, never who is calling. */
    private static void note(Context c, Notification n) {
        StringBuilder s = new StringBuilder("WhatsApp call notification, buttons:");
        if (n.actions != null) for (Notification.Action a : n.actions) s.append(" [").append(a.title).append(']');
        for (String x : new String[] {"answerIntent", "declineIntent", "hangUpIntent"}) {
            if (n.extras.getParcelable("android." + x) != null) s.append(' ').append(x);
        }
        if (s.toString().equals(lastSeen)) return;
        lastSeen = s.toString();
        Results.log(c, lastSeen);
    }

    private static String name(Notification n) {
        CharSequence who = n.extras.getCharSequence(Notification.EXTRA_TITLE);
        return who == null ? "WhatsApp call" : who.toString();
    }

    /** Finds the answer, decline and hang up buttons, in that order. Any can be null. */
    static PendingIntent[] buttons(Notification n) {
        Bundle x = n.extras;
        PendingIntent yes = x.getParcelable("android.answerIntent");
        PendingIntent no = x.getParcelable("android.declineIntent");
        PendingIntent end = x.getParcelable("android.hangUpIntent");
        if (n.actions != null) {
            for (Notification.Action a : n.actions) {
                String t = a.title == null ? "" : a.title.toString().toLowerCase(Locale.ROOT);
                if (yes == null && has(t, "answer", "accept", "annehmen")) yes = a.actionIntent;
                if (no == null && has(t, "decline", "reject", "ablehnen")) no = a.actionIntent;
                if (end == null && has(t, "hang up", "end call", "leave", "auflegen", "beenden")) end = a.actionIntent;
            }
        }
        return new PendingIntent[] {yes, no, end};
    }

    private static boolean has(String title, String... words) {
        for (String w : words) if (title.contains(w)) return true;
        return false;
    }

    static String answer(Context c) {
        if (answer == null) return ringKey == null ? "No WhatsApp call to answer" : "WhatsApp gave no answer button";
        return send(c, answer, "Answer was pressed. Talk on the A17");
    }

    static String decline(Context c) {
        if (decline == null) return ringKey == null ? "No WhatsApp call to decline" : "WhatsApp gave no decline button";
        return send(c, decline, "Decline was pressed");
    }

    /** Ends the call under way. If it is still ringing, declines it. */
    static String hangUp(Context c) {
        if (hangUp != null) return send(c, hangUp, "Hang up was pressed");
        if (decline != null) return send(c, decline, "Decline was pressed");
        return "WhatsApp gave no hang up button. End the call on the A17";
    }

    private static String send(Context c, PendingIntent p, String done) {
        try {
            ActivityOptions o = ActivityOptions.makeBasic();
            if (Build.VERSION.SDK_INT >= 34) {
                o.setPendingIntentBackgroundActivityStartMode(
                    ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED);
            }
            p.send(c, 0, null, null, null, null, o.toBundle());
            return done;
        } catch (PendingIntent.CanceledException e) {
            return "The call had already ended";
        }
    }
}
