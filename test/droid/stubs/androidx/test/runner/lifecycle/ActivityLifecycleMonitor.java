package androidx.test.runner.lifecycle;import android.app.*;import android.content.*;import android.os.*;
public interface ActivityLifecycleMonitor { void addLifecycleCallback(ActivityLifecycleCallback c); void removeLifecycleCallback(ActivityLifecycleCallback c); Stage getLifecycleStageOf(Activity a); java.util.Collection<Activity> getActivitiesInStage(Stage s); }
