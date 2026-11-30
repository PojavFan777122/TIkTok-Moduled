package dev.moduled.clipboard;

import static org.junit.Assert.*;
import android.app.Activity;
import android.app.Application;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import dev.moduled.api.ModuleContext;
import dev.moduled.api.ModuleLogger;
import java.lang.reflect.Proxy;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, manifest = Config.NONE)
public class ClipboardModuleTest {
    @Test public void copiesOnEveryResumeAndUnregistersOnUnload() {
        Application application = RuntimeEnvironment.getApplication();
        ModuleLogger logger = new ModuleLogger() {
            public void log(Level level, String message) { }
            public void log(Level level, String message, Throwable failure) {
                throw new AssertionError(message, failure);
            }
        };
        ModuleContext context = (ModuleContext) Proxy.newProxyInstance(ModuleContext.class.getClassLoader(),
                new Class<?>[]{ModuleContext.class}, (proxy, method, args) -> {
                    if (method.getName().equals("hostContext")) return application;
                    if (method.getName().equals("log")) return logger;
                    throw new AssertionError("Unexpected context call: " + method);
                });
        ClipboardModule module = new ClipboardModule();
        module.onLoad(context);
        module.onLoad(context);
        ClipboardManager clipboard = (ClipboardManager) application.getSystemService(Context.CLIPBOARD_SERVICE);
        try (ActivityController<Activity> activity = Robolectric.buildActivity(Activity.class).create().start()) {
            activity.resume();
            assertEquals("hello world", clipboard.getPrimaryClip().getItemAt(0).getText());
            activity.pause();
            clipboard.setPrimaryClip(ClipData.newPlainText("test", "between resumes"));
            activity.resume();
            assertEquals("hello world", clipboard.getPrimaryClip().getItemAt(0).getText());
            module.onUnload();
            activity.pause();
            clipboard.setPrimaryClip(ClipData.newPlainText("test", "after unload"));
            activity.resume();
            assertEquals("after unload", clipboard.getPrimaryClip().getItemAt(0).getText());
        } finally {
            module.onUnload();
        }
    }
}
