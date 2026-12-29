package com.sheet.viewer;

import android.app.Activity;
import android.app.Application;
import android.os.Bundle;

/** Loads the chosen colours before any screen is built. */
public final class App extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        Skin.load(this);
        Ui.colours(this);
        registerActivityLifecycleCallbacks(new ActivityLifecycleCallbacks() {
            @Override public void onActivityPreCreated(Activity a, Bundle b) { if (!(a instanceof com.calcs.app.MainActivity)) Skin.dress(a); }
            @Override public void onActivityCreated(Activity a, Bundle b) { }
            @Override public void onActivityStarted(Activity a) { }
            @Override public void onActivityResumed(Activity a) { }
            @Override public void onActivityPaused(Activity a) { }
            @Override public void onActivityStopped(Activity a) { }
            @Override public void onActivitySaveInstanceState(Activity a, Bundle b) { }
            @Override public void onActivityDestroyed(Activity a) { }
        });
    }
}
