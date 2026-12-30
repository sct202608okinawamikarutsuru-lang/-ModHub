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
 *
 * <p>なぜこのバッチが必要か: 投稿・削除は「DB と実ファイル」の2か所に
 * またがるため、移動失敗時の補償処理や削除失敗などで、DBから参照されない
 * 実ファイル (孤児ファイル) や、実ファイルが無い Mod レコードが残り得る。
 * このテストは、その回収が「残すべきものを消さない」ことも含めて
 * 正しく働くことを保証する。</p>
 *
 * <p>注意: {@code @SpringBootTest} の実コンテキスト＋実ストレージを使う
 * 統合テストであり、テスト用ファイルは実データと混ざらないよう
 * 専用のファイル名を使い、検証後は後片付けで削除する。</p>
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

    /**
     * 観点: DBから参照されているファイルは残し、参照されていない
     * 孤児ファイルだけが削除されること。
     * 「消えるはず」と「残るはず」を同じ実行で対にして確認することで、
     * バッチが何も消していないだけ・全部消しているだけ、の両方の
     * 誤動作を見分けられるようにしている。
     */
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

    /**
     * 観点: 実ファイルが存在しない Mod レコードが削除されること。
     * ダウンロードできない壊れた投稿が一覧に残り続けるのを防ぐための回収であり、
     * あえて実ファイルを作らずにレコードだけを用意して再現している。
     */
    @Test
    void modRecordWithoutRealFileIsWithdrawn() {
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

        assertTrue(modRepository.findById(id).orElseThrow().isWithdrawn(), "実ファイルのないMODはレコードを保持して非公開にすること");
    }
}
