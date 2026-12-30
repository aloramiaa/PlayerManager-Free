package dev.aloramia.playermanager.update;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UpdateInstallerTest {

    @TempDir
    Path tempDir;

    @Test
    void verifiesMatchingPluginJars() throws IOException {
        Path good = pluginJar("1.2.0");
        assertTrue(UpdateInstaller.isVerifiedPluginJar(good, "1.2.0"));
        assertFalse(UpdateInstaller.isVerifiedPluginJar(good, "1.1.1"));
    }

    @Test
    void rejectsNonZipsAndMissingMetadata() throws IOException {
        Path html = tempDir.resolve("error-page.jar");
        Files.writeString(html, "<html>rate limited</html>");
        assertFalse(UpdateInstaller.isVerifiedPluginJar(html, "1.2.0"));

        Path noMeta = pluginJarWithoutMetadata();
        assertFalse(UpdateInstaller.isVerifiedPluginJar(noMeta, "1.2.0"));

        assertFalse(UpdateInstaller.isVerifiedPluginJar(tempDir.resolve("missing.jar"), "1.2.0"));
        assertFalse(UpdateInstaller.isVerifiedPluginJar(null, "1.2.0"));
    }

    @Test
    void installSwapsJarsAndKeepsBackup() throws IOException {
        Path plugins = Files.createDirectory(tempDir.resolve("plugins"));
        Path current = plugins.resolve("PlayerManager-Free-1.1.1.jar");
        Files.writeString(current, "old");
        Path staged = plugins.resolve("staged-1.2.0.jar");
        Files.writeString(staged, "new");

        UpdateInstaller.InstallResult result = UpdateInstaller.install(current, staged, "1.2.0");

        assertTrue(result.installed());
        assertEquals("PlayerManager-Free-1.2.0.jar", result.detail());
        assertTrue(Files.readString(plugins.resolve("PlayerManager-Free-1.2.0.jar")).equals("new"));
        assertEquals("old", Files.readString(plugins.resolve("PlayerManager-Free-1.1.1.jar.bak")));
        assertFalse(Files.exists(staged));
    }

    @Test
    void failedInstallRestoresTheOriginalJar() throws IOException {
        Path plugins = Files.createDirectory(tempDir.resolve("plugins"));
        Path current = plugins.resolve("PlayerManager-Free-1.1.1.jar");
        Files.writeString(current, "old");
        // A staged path that cannot be moved onto the target: the target name
        // is occupied by a non-empty directory, so the second move fails.
        Path blockedTarget = plugins.resolve("PlayerManager-Free-9.9.9.jar");
        Files.createDirectory(blockedTarget);
        Files.writeString(blockedTarget.resolve("keep.txt"), "x");
        Path staged = plugins.resolve("staged-9.9.9.jar");
        Files.writeString(staged, "new");

        UpdateInstaller.InstallResult result = UpdateInstaller.install(current, staged, "9.9.9");

        assertFalse(result.installed());
        assertEquals("old", Files.readString(current), "original jar must survive a failed install");
    }

    @Test
    void midSequenceFailureMovesTheBackupBack() throws IOException {
        Path plugins = Files.createDirectory(tempDir.resolve("plugins"));
        Path current = plugins.resolve("PlayerManager-Free-1.1.1.jar");
        Files.writeString(current, "old");
        // The backup move succeeds, but the staged file is gone by the time
        // the second move runs — the restore path must put the jar back.
        Path missing = plugins.resolve("staged-9.9.9.jar");

        UpdateInstaller.InstallResult result = UpdateInstaller.install(current, missing, "9.9.9");

        assertFalse(result.installed());
        assertEquals("old", Files.readString(current), "original jar must be restored after a partial install");
        assertFalse(Files.exists(plugins.resolve("PlayerManager-Free-1.1.1.jar.bak")));
    }

    @Test
    void cleanTempFilesRemovesIncomingOnly() throws IOException {
        Path updates = Files.createDirectory(tempDir.resolve("updates"));
        Files.writeString(updates.resolve("incoming-1.2.0.tmp"), "x");
        Files.writeString(updates.resolve("staged-1.2.0.jar"), "x");

        UpdateInstaller.cleanTempFiles(updates);

        assertFalse(Files.exists(updates.resolve("incoming-1.2.0.tmp")));
        assertTrue(Files.exists(updates.resolve("staged-1.2.0.jar")));
    }

    private Path pluginJar(String version) throws IOException {
        Path jar = tempDir.resolve("plugin-" + version + ".jar");
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(jar))) {
            zip.putNextEntry(new ZipEntry("paper-plugin.yml"));
            zip.write(("name: PlayerManager-Free\nversion: '" + version + "'\napi-version: '26.3'\n")
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        return jar;
    }

    private Path pluginJarWithoutMetadata() throws IOException {
        Path jar = tempDir.resolve("no-metadata.jar");
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(jar))) {
            zip.putNextEntry(new ZipEntry("README.txt"));
            zip.write("nothing here".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        return jar;
    }
}