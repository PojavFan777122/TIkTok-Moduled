package dev.moduled.manager.repo;

import static org.junit.Assert.*;
import dev.moduled.core.RemoteDescriptor;
import java.nio.charset.StandardCharsets;
import org.junit.Test;

public class OfficialRepositoryTest {
    @Test public void trustRequiresExactOfficialCatalogDescriptorAndContentAddressedArchive() throws Exception {
        String hash = "a".repeat(64);
        String manifestJson = "{\"id\":\"test.module\",\"name\":\"Test\",\"description\":\"Test\","
                + "\"version\":\"1.0\",\"versionCode\":1,\"apiVersion\":1,\"entrypoint\":\"test.Module\","
                + "\"targetPackages\":[\"com.zhiliaoapp.musically\"]}";
        String downloadUrl = OfficialRepository.BASE_URL + "downloads/test.module/1/" + hash + ".zip";
        var descriptor = RemoteDescriptor.validate((manifestJson.substring(0, manifestJson.length() - 1)
                + ",\"downloadUrl\":\"" + downloadUrl + "\",\"archiveSha256\":\"" + hash + "\"}").getBytes(StandardCharsets.UTF_8));
        assertTrue(descriptor.errorMessage(), descriptor.isOk());
        var manifest = descriptor.value().manifest;
        var module = new CatalogClient.DownloadedModule(null, descriptor.value(), manifest, hash, 0);
        String url = OfficialRepository.BASE_URL + "descriptors/" + manifest.id + ".json";
        assertTrue(OfficialRepository.trustsDownload(OfficialRepository.CATALOG_URL, url, module));
        for (String source : new String[] {"https://evil.example/catalog.json", OfficialRepository.CATALOG_URL + "?x=1",
                "https://rubcut.github.io/TModuled-OFRepo-evil/catalog.json", OfficialRepository.LEGACY_CATALOG_URL}) {
            assertFalse(OfficialRepository.trustsDownload(source, url, module));
        }
        assertFalse(OfficialRepository.trustsDownload(OfficialRepository.CATALOG_URL, "https://evil.example/module.json", module));
        var foreignDescriptor = RemoteDescriptor.validate((manifestJson.substring(0, manifestJson.length() - 1)
                + ",\"downloadUrl\":\"https://evil.example/module.zip\",\"archiveSha256\":\"" + hash + "\"}").getBytes(StandardCharsets.UTF_8));
        assertFalse(OfficialRepository.trustsDownload(OfficialRepository.CATALOG_URL, url,
                new CatalogClient.DownloadedModule(null, foreignDescriptor.value(), manifest, hash, 0)));
    }
}
