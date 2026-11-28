package dev.moduled.manager.repo;

import static org.junit.Assert.assertEquals;

import java.io.File;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.Test;

public class CatalogClientCancellationTest {

    @Test
    public void atomicCancellationDuringFetchIsReportedAsCancelled() {
        AtomicBoolean cancel = new AtomicBoolean();
        CatalogClient client = new CatalogClient(new HttpFetcher() {
            @Override
            public byte[] fetch(String url, long maxBytes, int timeoutMs, int maxRedirects,
                                boolean[] legacyCancel) {
                throw new AssertionError("Expected atomic fetch overload");
            }

            @Override
            public byte[] fetch(String url, long maxBytes, int timeoutMs, int maxRedirects,
                                AtomicBoolean atomicCancel) {
                atomicCancel.set(true);
                return new byte[0];
            }

            @Override
            public long fetchToFile(String url, File target, long maxBytes, int timeoutMs,
                                    int maxRedirects, boolean[] legacyCancel) throws IOException {
                throw new AssertionError("Unexpected file fetch");
            }
        });

        assertEquals("CATALOG_CANCELLED",
                client.fetchCatalog("https://catalog.example/index.json", cancel).errorCode());
    }
}
