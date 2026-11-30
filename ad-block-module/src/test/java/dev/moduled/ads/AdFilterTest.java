package dev.moduled.ads;

import static org.junit.Assert.*;

import java.util.AbstractList;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.Test;

public class AdFilterTest {
    final AdFilter filter = new AdFilter(Post.class, Feed.class, Search.class);

    @Test public void explicitFlagRemovesAnAdBeforeItsPayloadArrives() {
        Post ad = new Post(true, null);
        assertFalse(ad.isAd());
        assertTrue(filter.isAdvertisement(ad));
        assertTrue(ad._isAd);
    }

    @Test public void rawPayloadAloneDoesNotRemoveAnOrganicPost() {
        assertFalse(filter.isAdvertisement(new Post(false, new Object())));
        assertTrue(filter.isAdvertisement(new Post(false, null) {
            @Override public boolean isAd() { return true; }
        }));
    }

    @Test public void removesMarkedAdsWrappedAdsAndBothSearchCardKindsInOrder() {
        Post organic = new Post(false, null);
        Card normal = new Card(organic, null, null);
        List<?> source = Arrays.asList(organic, new Post(true, null), normal,
                new Card(new Post(true, new Object()), null, null),
                new Card(null, new Object(), null), new Card(null, null, new Object()),
                "unknown", null);
        List<?> kept = filter.withoutAds(Collections.unmodifiableList(source));
        assertEquals(Arrays.asList(organic, normal, "unknown", null), kept);
        assertEquals(8, source.size());
        assertSame(kept, filter.withoutAds(kept));
    }

    @Test public void nullEmptyOrganicAndAllAdListsAreHandledWithoutMutation() {
        assertNull(filter.withoutAds(null));
        List<?> clean = Arrays.asList(new Post(false, null), new Object(), null);
        assertSame(clean, filter.withoutAds(clean));
        assertSame(Collections.emptyList(), filter.withoutAds(Collections.emptyList()));
        List<?> ads = List.of(new Post(true, null));
        assertTrue(filter.withoutAds(ads).isEmpty());
        assertEquals(1, ads.size());
    }

    @Test public void throwingGettersDoNotHideUnknownContentOrDefeatAnotherExplicitMarker() {
        Post unknown = new Post(false, null) {
            @Override public boolean isAd() { throw new IllegalStateException(); }
        };
        Post flagged = new Post(true, null) {
            @Override public boolean isAd() { throw new IllegalStateException(); }
        };
        Card ad = new Card(null, null, new Object()) {
            @Override public Object getPreciseAd() { throw new IllegalStateException(); }
        };
        assertFalse(filter.isAdvertisement(unknown));
        assertTrue(filter.isAdvertisement(flagged));
        assertTrue(filter.isAdvertisement(ad));
    }

    @Test public void failingCollectionsPassThroughUntouched() {
        List<?> broken = new AbstractList<Object>() {
            @Override public Object get(int index) { throw new IllegalStateException(); }
            @Override public int size() { return 1; }
        };
        assertSame(broken, filter.withoutAds(broken));
    }

    @Test public void rawResponseFieldsAreFilteredWhilePaginationAndOriginalListsSurvive() {
        List<?> source = List.of(new Post(false, null), new Post(true, null));
        Feed feed = new Feed(); feed.items = source;
        Search search = new Search(); search.mItems = source;
        assertSame(feed, filter.filterResult(feed));
        assertSame(search, filter.filterResult(search));
        assertEquals(1, feed.items.size());
        assertEquals(1, search.mItems.size());
        assertEquals(2, source.size());
        assertEquals(42, feed.cursor);
        assertTrue(search.hasMore);
        Object filtered = feed.items;
        filter.filterResult(feed);
        assertSame(filtered, feed.items);
    }

    @Test public void unrelatedModelsAndOrganicContentKindsArePreserved() {
        Feed feed = new Feed();
        Post live = new Post(false, null), photo = new Post(false, null), story = new Post(false, null);
        feed.items = List.of(live, photo, story);
        List<?> original = feed.items;
        filter.filterResult(feed);
        assertSame(original, feed.items);
        OtherResponse other = new OtherResponse();
        assertSame(other, filter.filterResult(other));
        assertEquals(1, other.items.size());
        assertNull(filter.filterResult(null));
    }

    @Test public void misleadingPrimitiveCardGettersAreNotAdPayloads() {
        assertFalse(filter.isAdvertisement(new Object() {
            public boolean getPreciseAd() { return false; }
            public int getAiAdCard() { return 0; }
        }));
    }

    @Test public void changedModelsFailCompatibilityChecks() {
        assertThrows(IllegalStateException.class, () -> new AdFilter(Object.class, Feed.class, Search.class));
        assertThrows(IllegalStateException.class, () -> new AdFilter(Post.class, Object.class, Search.class));
        assertThrows(IllegalStateException.class, () -> new AdFilter(Post.class, Feed.class, Object.class));
    }

    public static class Post {
        private final boolean _isAd;
        final Object rawAd;
        public Post(boolean ad, Object rawAd) { this._isAd = ad; this.rawAd = rawAd; }
        public boolean isAd() { return _isAd && rawAd != null; }
    }
    public static class Card {
        final Post post;
        final Object precise, ai;
        public Card(Post post, Object precise, Object ai) { this.post = post; this.precise = precise; this.ai = ai; }
        public Post getAweme() { return post; }
        public Object getPreciseAd() { return precise; }
        public Object getAiAdCard() { return ai; }
    }
    public static class Feed {
        public List<?> items;
        public int cursor = 42;
        public List<?> getItems() { return items; }
        public void setItems(List<?> items) { this.items = items; }
    }
    public static class Search { public List<?> mItems; public boolean hasMore = true; }
    public static class OtherResponse { public List<?> items = new ArrayList<>(List.of(new Post(true, null))); }
}
