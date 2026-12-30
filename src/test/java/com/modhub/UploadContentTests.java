package com.modhub;

import com.modhub.service.FileStorageService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import static org.junit.jupiter.api.Assertions.*;

class UploadContentTests {
    @TempDir Path temp;

    private byte[] zip(String name) throws Exception {
        var bytes = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry(name));
            zip.write(new byte[]{1, 2, 3});
            zip.closeEntry();
        }
        return bytes.toByteArray();
    }

    @Test void acceptsRealZipAndRejectsFakeAndTraversal() throws Exception {
        FileStorageService storage = new FileStorageService(temp.toString(), 1024 * 1024, 0, false, "");
        storage.init();
        String good = UUID.randomUUID() + ".jar";
        storage.saveTemp(new MockMultipartFile("jar", "test.jar", "application/java-archive", zip("test.class")), good, false);
        assertTrue(Files.exists(storage.getTmpDir().resolve(good)));
        for (byte[] payload : new byte[][]{new byte[]{1, 2, 3}, zip("../bad.class")}) {
            String bad = UUID.randomUUID() + ".jar";
            assertThrows(IllegalArgumentException.class, () -> storage.savePending(new MockMultipartFile("jar", "bad.jar", "application/java-archive", payload), bad));
            assertFalse(Files.exists(storage.getPendingDir().resolve(bad)));
        }
    }

    @Test void quotaAndMissingScannerFailClosed() throws Exception {
        FileStorageService storage = new FileStorageService(temp.resolve("quota").toString(), 4, 0, false, "");
        storage.init();
        var jar = new MockMultipartFile("jar", "test.jar", "application/java-archive", zip("test.class"));
        assertThrows(IllegalArgumentException.class, () -> storage.saveTemp(jar, "test.jar", false));
        FileStorageService production = new FileStorageService(temp.resolve("scan").toString(), 1024 * 1024, 0, true, "");
        production.init();
        assertThrows(IllegalArgumentException.class, () -> production.savePending(jar, "test.jar"));
        assertFalse(Files.exists(production.getPendingDir().resolve("test.jar")));
    }
}
