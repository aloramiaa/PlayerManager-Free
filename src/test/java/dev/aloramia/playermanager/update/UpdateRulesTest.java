package dev.aloramia.playermanager.update;

import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UpdateRulesTest {

    @Test
    void stripsVersionPrefixes() {
        assertEquals("1.2.0", UpdateRules.versionFromTag("v1.2.0"));
        assertEquals("1.2.0", UpdateRules.versionFromTag("V1.2.0"));
        assertEquals("1.2.0", UpdateRules.versionFromTag("1.2.0"));
        assertEquals("", UpdateRules.versionFromTag(null));
    }

    @Test
    void comparesVersionsComponentWise() {
        assertTrue(UpdateRules.isNewer("1.1.2", "1.1.1"));
        assertTrue(UpdateRules.isNewer("1.2.0", "1.1.9"));
        assertTrue(UpdateRules.isNewer("2.0.0", "1.99.99"));
        assertTrue(UpdateRules.isNewer("1.1.1", "1.1"));
        assertTrue(UpdateRules.isNewer("1.1.1.1", "1.1.1"));
        assertFalse(UpdateRules.isNewer("1.1.1", "1.1.1"));
        assertFalse(UpdateRules.isNewer("1.1.0", "1.1.1"));
        assertFalse(UpdateRules.isNewer("v1.1.1", "1.1.1"));
    }

    @Test
    void treatsGarbageAsOlder() {
        assertTrue(UpdateRules.isNewer("1.0.0", "garbage"));
        assertFalse(UpdateRules.isNewer("garbage", "1.0.0"));
        assertFalse(UpdateRules.isNewer(null, "1.0.0"));
        assertFalse(UpdateRules.isNewer("1.0.0", null));
    }

    @Test
    void ignoresPreReleaseSuffixesForOrdering() {
        assertTrue(UpdateRules.isNewer("1.2.0", "1.2.0-beta"));
        assertFalse(UpdateRules.isNewer("1.2.0-beta", "1.2.0"));
    }

    @Test
    void parsesReleaseWithMatchingAsset() {
        String json = """
                {
                  "tag_name": "v1.2.0",
                  "draft": false,
                  "prerelease": false,
                  "assets": [
                    {"name": "source.zip", "browser_download_url": "https://example.com/source.zip", "size": 10},
                    {"name": "PlayerManager-Free-1.2.0.jar", "browser_download_url": "https://example.com/pm.jar", "size": 2048}
                  ]
                }
                """;
        Optional<UpdateRules.Release> release = UpdateRules.parseRelease(json);
        assertTrue(release.isPresent());
        assertEquals("1.2.0", release.get().version());
        assertEquals("PlayerManager-Free-1.2.0.jar", release.get().assetName());
        assertEquals("https://example.com/pm.jar", release.get().assetUrl());
        assertEquals(2048, release.get().assetSize());
    }

    @Test
    void fallsBackToFirstJarAsset() {
        String json = """
                {
                  "tag_name": "v9.9.9",
                  "assets": [
                    {"name": "other-1.0.jar", "browser_download_url": "https://example.com/other.jar", "size": 1},
                    {"name": "weird-name.jar", "browser_download_url": "https://example.com/weird.jar", "size": 2}
                  ]
                }
                """;
        Optional<UpdateRules.Release> release = UpdateRules.parseRelease(json);
        assertTrue(release.isPresent());
        assertEquals("other-1.0.jar", release.get().assetName());
        assertEquals("https://example.com/other.jar", release.get().assetUrl());
    }

    @Test
    void rejectsDraftPrereleaseAndMissingAssets() {
        assertTrue(UpdateRules.parseRelease("""
                {"tag_name":"v2.0.0","draft":true,"assets":[]}
                """).isEmpty());
        assertTrue(UpdateRules.parseRelease("""
                {"tag_name":"v2.0.0","prerelease":true,"assets":[{"name":"a.jar","browser_download_url":"https://x/a.jar"}]}
                """).isEmpty());
        assertTrue(UpdateRules.parseRelease("""
                {"tag_name":"v2.0.0","assets":[]}
                """).isEmpty());
        assertTrue(UpdateRules.parseRelease("not json").isEmpty());
        assertTrue(UpdateRules.parseRelease(null).isEmpty());
        assertTrue(UpdateRules.parseRelease("""
                {"assets":[{"name":"a.jar","browser_download_url":"https://x/a.jar"}]}
                """).isEmpty());
    }

    @Test
    void downloadUrlsMustBeHttpsOrLoopback() {
        assertTrue(UpdateRules.isAllowedUrl("https://github.com/x/y/releases/download/v1/a.jar"));
        assertTrue(UpdateRules.isAllowedUrl("http://127.0.0.1:8080/a.jar"));
        assertTrue(UpdateRules.isAllowedUrl("http://localhost:8080/a.jar"));
        assertFalse(UpdateRules.isAllowedUrl("http://example.com/a.jar"));
        assertFalse(UpdateRules.isAllowedUrl("ftp://example.com/a.jar"));
        assertFalse(UpdateRules.isAllowedUrl("file:///etc/passwd"));
        assertFalse(UpdateRules.isAllowedUrl(""));
        assertFalse(UpdateRules.isAllowedUrl(null));
        assertFalse(UpdateRules.isAllowedUrl("https://"));
    }
}