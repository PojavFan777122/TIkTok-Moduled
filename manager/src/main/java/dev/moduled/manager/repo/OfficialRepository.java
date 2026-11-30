package dev.moduled.manager.repo;

/** Pinned official source. Names, module IDs and similar URL prefixes confer no trust. */
public final class OfficialRepository {
    public static final String BASE_URL = "https://rubcut.github.io/TModuled-OFRepo/";
    public static final String CATALOG_URL = BASE_URL + "catalog.json";
    public static final String LEGACY_CATALOG_URL = "https://rubcut.github.io/TIkTok-Moduled/catalog.json";

    private OfficialRepository() { }

    public static boolean isOfficial(String url) {
        return CATALOG_URL.equals(url);
    }

    /** Called only after CatalogClient has validated the descriptor, hash and ZIP. */
    public static boolean trustsDownload(String catalogUrl, String descriptorUrl,
                                         CatalogClient.DownloadedModule module) {
        if (!isOfficial(catalogUrl) || module == null) return false;
        String id = module.manifest.id;
        return (BASE_URL + "descriptors/" + id + ".json").equals(descriptorUrl)
                && (BASE_URL + "downloads/" + id + "/" + module.manifest.versionCode + "/"
                    + module.archiveSha256 + ".zip").equals(module.descriptor.downloadUrl);
    }
}
