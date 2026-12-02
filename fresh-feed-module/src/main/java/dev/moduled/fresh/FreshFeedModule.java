package dev.moduled.fresh;

import dev.moduled.api.HookApi;
import dev.moduled.api.HookCallback;
import dev.moduled.api.HookHandle;
import dev.moduled.api.HookParam;
import dev.moduled.api.HookResult;
import dev.moduled.api.ModuleContext;
import dev.moduled.api.TModule;
import java.lang.annotation.Annotation;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/** Hides videos older than max_age_days from feed lists. */
public final class FreshFeedModule implements TModule {
    private static final String AWEME = "com.ss.android.ugc.aweme.feed.model.Aweme";
    private static final String FEED = "com.ss.android.ugc.aweme.feed.model.FeedItemList";
    private static final String SERIALIZED = "com.google.gson.annotations.SerializedName";

    private final List<HookHandle> handles = new ArrayList<>();
    private final AtomicBoolean enabled = new AtomicBoolean();
    private ModuleContext context;
    private Class<?> awemeClass;
    private Method createTimeGetter;
    private Field createTimeField;
    private long maxAgeSeconds;

    @Override
    public void onLoad(ModuleContext context) throws Exception {
        if (!handles.isEmpty()) throw new IllegalStateException("Fresh feed: already loaded");
        this.context = context;
        if (!"com.zhiliaoapp.musically".equals(context.host().packageName())
                || !context.host().adapterSupported()) {
            throw new UnsupportedOperationException("Fresh feed: unsupported host "
                    + context.host().packageName() + " " + context.host().versionName());
        }
        HookApi hooks = context.hooks();
        if (hooks == null || !hooks.isAvailable()) {
            throw new IllegalStateException("Fresh feed: hook backend unavailable");
        }
        maxAgeSeconds = readDays(context.config().text()) * 86400L;

        try {
            awemeClass = requireClass(hooks, AWEME);
            Class<?> feed = requireClass(hooks, FEED);
            resolveCreateTime(hooks);

            Method feedGet = feed.getMethod("getItems");
            Method feedSet = feed.getMethod("setItems", List.class);
            if (feedGet.getReturnType() != List.class || feedSet.getReturnType() != void.class
                    || Modifier.isStatic(feedGet.getModifiers())
                    || Modifier.isStatic(feedSet.getModifiers())) {
                throw new IllegalStateException("Fresh feed: incompatible feed accessors");
            }

            install(hooks, feedGet, new HookCallback() {
                @Override public void after(HookParam param) {
                    if (!enabled.get() || param.throwable() != null) return;
                    Object result = param.result();
                    if (result instanceof List<?>) {
                        List<?> filtered = keepFresh((List<?>) result);
                        if (filtered != result) param.setResult(filtered);
                    }
                }
            });
            install(hooks, feedSet, new HookCallback() {
                @Override public void before(HookParam param) {
                    if (enabled.get() && param.arg(0) instanceof List<?>) {
                        List<?> original = (List<?>) param.arg(0);
                        List<?> filtered = keepFresh(original);
                        if (filtered != original) param.setArg(0, filtered);
                    }
                }
            });
            enabled.set(true);
            context.log().i("Fresh feed: " + handles.size() + " hooks installed, max age "
                    + (maxAgeSeconds / 86400L) + " days. Device verification is still required.");
        } catch (Exception | LinkageError error) {
            onUnload();
            throw error;
        }
    }

    private List<?> keepFresh(List<?> original) {
        if (original == null || original.isEmpty()) return original;
        long now = System.currentTimeMillis() / 1000L;
        List<Object> kept = new ArrayList<>(original.size());
        for (Object item : original) {
            long created = createTime(item);
            if (created <= 0L || now - created <= maxAgeSeconds) kept.add(item);
        }
        // Never hand back an empty feed: that would break loading more videos.
        if (kept.isEmpty() || kept.size() == original.size()) return original;
        return kept;
    }

    private long createTime(Object item) {
        if (item == null || !awemeClass.isInstance(item)) return 0L;
        try {
            Object value = createTimeGetter != null
                    ? createTimeGetter.invoke(item) : createTimeField.get(item);
            long time = value instanceof Number ? ((Number) value).longValue() : 0L;
            return time > 100000000000L ? time / 1000L : time;
        } catch (Exception | LinkageError error) {
            return 0L;
        }
    }

    private void resolveCreateTime(HookApi hooks) throws Exception {
        try {
            Method getter = awemeClass.getMethod("getCreateTime");
            Class<?> type = getter.getReturnType();
            if (!Modifier.isStatic(getter.getModifiers()) && (type == long.class || type == int.class)) {
                createTimeGetter = getter;
                return;
            }
        } catch (NoSuchMethodException ignored) {
            // fall through to the structural lookup below
        }
        Class<?> annotation = hooks.findClass(SERIALIZED, context.hostClassLoader());
        if (annotation != null) {
            Method valueMethod = annotation.getMethod("value");
            Class<? extends Annotation> annotationType = annotation.asSubclass(Annotation.class);
            for (Class<?> c = awemeClass; c != null && c != Object.class; c = c.getSuperclass()) {
                for (Field field : c.getDeclaredFields()) {
                    Class<?> type = field.getType();
                    if (Modifier.isStatic(field.getModifiers())
                            || (type != long.class && type != int.class)) continue;
                    Annotation found = field.getAnnotation(annotationType);
                    if (found != null && "create_time".equals(valueMethod.invoke(found))) {
                        field.setAccessible(true);
                        createTimeField = field;
                        return;
                    }
                }
            }
        }
        throw new IllegalStateException("Fresh feed: create_time of Aweme not found");
    }

    private static int readDays(String text) {
        int days = 7;
        if (text != null) {
            for (String line : text.split("\\r?\\n")) {
                String s = line.trim();
                if (!s.startsWith("max_age_days=")) continue;
                try {
                    days = Integer.parseInt(s.substring(13).trim());
                } catch (NumberFormatException ignored) {
                    // keep previous value
                }
            }
        }
        return Math.max(1, Math.min(days, 3650));
    }

    private Class<?> requireClass(HookApi hooks, String name) {
        Class<?> type = hooks.findClass(name, context.hostClassLoader());
        if (type == null) throw new IllegalStateException("Fresh feed: missing target " + name);
        return type;
    }

    private void install(HookApi hooks, Method method, HookCallback callback) {
        HookResult result = hooks.hook(method, callback);
        if (result == null || !result.isSuccess()) {
            throw new IllegalStateException("Fresh feed: hook failed for " + method + ": "
                    + (result == null ? "empty result" : result.errorCode()));
        }
        handles.add(result.handle());
    }

    @Override
    public void onUnload() {
        enabled.set(false);
        for (int i = handles.size() - 1; i >= 0; i--) {
            HookHandle handle = handles.get(i);
            try {
                if (!handle.unhook()) context.log().w("Fresh feed: could not remove " + handle.targetDescription());
            } catch (RuntimeException | LinkageError error) {
                context.log().w("Fresh feed: could not remove hook: " + error);
            }
        }
        handles.clear();
    }
} 
