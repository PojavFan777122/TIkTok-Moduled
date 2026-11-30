package dev.moduled.clipboard;

import android.app.Activity;
import android.app.Application;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.Bundle;
import dev.moduled.api.ModuleContext;
import dev.moduled.api.ModuleLogger;
import dev.moduled.api.TModule;

/** Copies hello world whenever an activity in the host application resumes. */
public final class ClipboardModule implements TModule, Application.ActivityLifecycleCallbacks {

    private static final String TEXT = "hello world";

    private Application application;
    private ModuleLogger logger;

    @Override
    public void onLoad(ModuleContext context) {
        if (application != null) {
            return;
        }
        Context host = context.hostContext();
        Context appContext = host instanceof Application ? host
                : host != null ? host.getApplicationContext() : null;
        if (!(appContext instanceof Application)) {
            throw new IllegalStateException("Host application unavailable");
        }

        logger = context.log();
        Application app = (Application) appContext;
        app.registerActivityLifecycleCallbacks(this);
        application = app;
        logger.i("Clipboard module loaded: copies hello world whenever an activity resumes");
    }

    @Override
    public void onActivityResumed(Activity activity) {
        if (application == null) {
            return;
        }
        try {
            ClipboardManager clipboard = (ClipboardManager)
                    activity.getSystemService(Context.CLIPBOARD_SERVICE);
            if (clipboard == null) {
                logger.w("Clipboard service unavailable");
                return;
            }
            clipboard.setPrimaryClip(ClipData.newPlainText(TEXT, TEXT));
        } catch (RuntimeException e) {
            // A clipboard failure must not interrupt the host activity's lifecycle.
            logger.e("Could not copy hello world to the clipboard", e);
        }
    }

    @Override
    public void onUnload() {
        if (application != null) {
            application.unregisterActivityLifecycleCallbacks(this);
            application = null;
            logger.i("Clipboard module unloaded");
        }
    }

    @Override
    public void onActivityCreated(Activity activity, Bundle savedInstanceState) {
    }

    @Override
    public void onActivityStarted(Activity activity) {
    }

    @Override
    public void onActivityPaused(Activity activity) {
    }

    @Override
    public void onActivityStopped(Activity activity) {
    }

    @Override
    public void onActivitySaveInstanceState(Activity activity, Bundle outState) {
    }

    @Override
    public void onActivityDestroyed(Activity activity) {
    }
}
