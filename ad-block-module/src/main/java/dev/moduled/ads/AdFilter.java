package dev.moduled.ads;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Host model access only: the module has no compile-time dependency on TikTok. */
final class AdFilter {
    private static final int MAX_CACHED_CLASSES = 256;

    private final Class<?> aweme;
    private final Method isAd;
    private final Field explicitAd;
    private final Field feedItems;
    private final Field searchItems;
    private final Map<Class<?>, CardAccess> cards = new ConcurrentHashMap<>();

    AdFilter(Class<?> aweme, Class<?> feed, Class<?> search) {
        this.aweme = aweme;
        isAd = getter(aweme, "isAd");
        explicitAd = field(aweme, "_isAd");
        if ((isAd == null || isAd.getReturnType() != boolean.class)
                && (explicitAd == null || explicitAd.getType() != boolean.class)) {
            throw new IllegalStateException("Hide ads: no explicit Aweme ad marker");
        }
        feedItems = requireListField(feed, "items");
        searchItems = requireListField(search, "mItems");
    }

    boolean isAdvertisement(Object item) {
        if (item == null) return false;
        if (aweme.isInstance(item)) return isAdPost(item);
        Class<?> type = item.getClass();
        CardAccess access = cards.get(type);
        if (access == null) {
            access = new CardAccess(type);
            if (cards.size() < MAX_CACHED_CLASSES) cards.putIfAbsent(type, access);
        }
        // A raw-ad payload alone is not proof that an organic post is an ad.
        return isAdPost(invoke(access.aweme, item))
                || invoke(access.preciseAd, item) != null
                || invoke(access.aiAd, item) != null;
    }

    private boolean isAdPost(Object post) {
        if (!aweme.isInstance(post)) return false;
        // isAd() can be false until the raw ad payload has arrived.
        if (Boolean.TRUE.equals(read(explicitAd, post))) return true;
        return Boolean.TRUE.equals(invoke(isAd, post));
    }

    List<?> withoutAds(List<?> items) {
        if (items == null) return null;
        try {
            ArrayList<Object> kept = null;
            int index = 0;
            for (Object item : items) {
                if (isAdvertisement(item)) {
                    if (kept == null) {
                        kept = new ArrayList<>(items.size());
                        kept.addAll(items.subList(0, index));
                    }
                } else if (kept != null) {
                    kept.add(item);
                }
                index++;
            }
            return kept == null ? items : kept;
        } catch (RuntimeException | LinkageError ignored) {
            // A changing/unknown collection must not prevent a page from loading.
            return items;
        }
    }

    Object filterResult(Object result) {
        if (result instanceof List<?>) return withoutAds((List<?>) result);
        // Gson often writes these fields directly; getter hooks alone miss search.
        filterField(feedItems, result);
        filterField(searchItems, result);
        return result;
    }

    private void filterField(Field field, Object response) {
        if (!field.getDeclaringClass().isInstance(response)) return;
        Object original = read(field, response);
        if (!(original instanceof List<?>)) return;
        List<?> filtered = withoutAds((List<?>) original);
        if (filtered == original) return;
        try {
            field.set(response, filtered);
        } catch (IllegalAccessException | RuntimeException | LinkageError ignored) {
            // Preserve the original response if a future host makes it immutable.
        }
    }

    private static Field requireListField(Class<?> type, String name) {
        Field field = field(type, name);
        if (field == null || !List.class.isAssignableFrom(field.getType())
                || !field.getType().isAssignableFrom(ArrayList.class)
                || Modifier.isFinal(field.getModifiers())
                || Modifier.isStatic(field.getModifiers())) {
            throw new IllegalStateException("Hide ads: incompatible " + type.getName() + "." + name);
        }
        return field;
    }

    private static Field field(Class<?> type, String name) {
        for (Class<?> at = type; at != null; at = at.getSuperclass()) {
            try {
                Field field = at.getDeclaredField(name);
                if (Modifier.isStatic(field.getModifiers())) return null;
                field.setAccessible(true);
                return field;
            } catch (NoSuchFieldException ignored) {
                // Models may inherit fields after an update.
            } catch (RuntimeException | LinkageError ignored) {
                return null;
            }
        }
        return null;
    }

    private static Method getter(Class<?> type, String name) {
        try {
            Method method = type.getMethod(name);
            if (Modifier.isStatic(method.getModifiers()) || method.getReturnType() == void.class) {
                return null;
            }
            method.setAccessible(true);
            return method;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            return null;
        }
    }

    private static Object invoke(Method method, Object receiver) {
        if (method == null || receiver == null) return null;
        try {
            return method.invoke(receiver);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            return null;
        }
    }

    private static Object read(Field field, Object receiver) {
        if (field == null || receiver == null) return null;
        try {
            return field.get(receiver);
        } catch (IllegalAccessException | RuntimeException | LinkageError ignored) {
            return null;
        }
    }

    private static final class CardAccess {
        final Method aweme;
        final Method preciseAd;
        final Method aiAd;

        CardAccess(Class<?> type) {
            aweme = getter(type, "getAweme");
            preciseAd = objectGetter(type, "getPreciseAd");
            aiAd = objectGetter(type, "getAiAdCard");
        }

        private static Method objectGetter(Class<?> type, String name) {
            Method method = getter(type, name);
            return method != null && !method.getReturnType().isPrimitive() ? method : null;
        }
    }
}
