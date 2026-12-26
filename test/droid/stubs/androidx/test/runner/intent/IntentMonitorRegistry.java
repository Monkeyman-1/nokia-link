package androidx.test.runner.intent;import android.app.*;import android.content.*;import android.os.*;
public class IntentMonitorRegistry { static IntentMonitor m; public static IntentMonitor getInstance(){return m;} public static void registerInstance(IntentMonitor x){m=x;} }
