package com.modhub;

import com.modhub.batch.FileCleanupScheduler;
import com.modhub.model.McVersion;
import com.modhub.model.Mod;
import com.modhub.model.ModLoader;
import com.modhub.model.User;
import com.modhub.repository.McVersionRepository;
import com.modhub.repository.ModLoaderRepository;
import com.modhub.repository.ModRepository;
import com.modhub.repository.UserRepository;
import com.modhub.service.FileStorageService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 夜間バッチ (FileCleanupScheduler) の検証テスト。
 * 孤児ファイルの削除と、実ファイルのない Mod レコードの削除を確認する。
 * 実行スケジュール (毎日深夜 2 時) 自体はテストしない。
 */
@SpringBootTest
class FileCleanupSchedulerTests {

    @Autowired
    private FileCleanupScheduler scheduler;

    @Autowired
    private FileStorageService fileStorageService;

    @Autowired
    private ModRepository modRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private McVersionRepository versionRepository;

    @Autowired
    private ModLoaderRepository loaderRepository;

    @Test
    void orphanFileIsDeletedAndReferencedFileIsKept() throws Exception {
        // 参照されている実ファイル (残るはず)
        Path kept = fileStorageService.productionPath("kept-test.jar", false);
        Files.createDirectories(kept.getParent());
        Files.writeString(kept, "kept");

        // 参照されていない孤児ファイル (消えるはず)
        Path orphan = fileStorageService.productionPath("orphan-test.jar", false);
        Files.writeString(orphan, "orphan");

        // 参照元 Mod レコードを作成
        User user = userRepository.findByUsername("admin").orElseThrow();
        McVersion version = versionRepository.findAll().get(0);
        ModLoader loader = loaderRepository.findAll().get(0);
        Mod mod = new Mod();
        mod.setUser(user);
        mod.setTitle("クリーンアップテストMOD");
        mod.setDescription("test");
        mod.setVersion(version);
        mod.setLoader(loader);
        mod.setFileName("kept-test.jar");
        mod.setStoredFileName("kept-test.jar");
        mod.setFileSize(4);
        mod.setFileHash("deadbeef");
        modRepository.save(mod);

        scheduler.cleanupOrphanFiles();

        assertTrue(Files.exists(kept), "参照されているファイルは残ること");
        assertFalse(Files.exists(orphan), "孤児ファイルは削除されること");

        // 後片付け
        modRepository.delete(mod);
        Files.deleteIfExists(kept);
    }

    @Test
    void modRecordWithoutRealFileIsDeleted() {
        User user = userRepository.findByUsername("admin").orElseThrow();
        McVersion version = versionRepository.findAll().get(0);
        ModLoader loader = loaderRepository.findAll().get(0);
        Mod mod = new Mod();
        mod.setUser(user);
        mod.setTitle("実ファイルなしMOD");
        mod.setDescription("test");
        mod.setVersion(version);
        mod.setLoader(loader);
        mod.setFileName("missing.jar");
        mod.setStoredFileName("missing-test.jar");
        mod.setFileSize(1);
        mod.setFileHash("cafebabe");
        mod = modRepository.save(mod);
        Long id = mod.getId();

        scheduler.cleanupOrphanModRecords();

        assertFalse(modRepository.findById(id).isPresent(), "実ファイルのないレコードは削除されること");
    }
}
