package com.modhub.service;

import com.modhub.model.Mod;
import com.modhub.repository.ModRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.PlatformTransactionManager;

import java.io.IOException;
import java.time.LocalDateTime;

/** 管理者による非公開MODの管理。実ファイルとDBレコードを保持する。 */
@Service
@PreAuthorize("hasRole('ADMIN')")
public class ModArchiveService {
    private final ModRepository mods;
    private final FileStorageService storage;
    private final TransactionTemplate tx;

    public ModArchiveService(ModRepository mods, FileStorageService storage, PlatformTransactionManager transactionManager) {
        this.mods = mods; this.storage = storage; this.tx = new TransactionTemplate(transactionManager);
    }

    public Page<Mod> findArchived(int page) {
        return mods.findByWithdrawnAtIsNotNullOrderByWithdrawnAtDesc(PageRequest.of(Math.max(0, Math.min(page, 1000)), 20));
    }

    public void withdraw(Long id) {
        tx.executeWithoutResult(status -> {
            if (mods.withdraw(id, LocalDateTime.now(), "管理者による公開停止") == 0) {
                throw new IllegalArgumentException("公開中のMODが見つかりません。");
            }
        });
    }

    /** 復元時は実ファイルを再検査。検査不能・欠損時は非公開のまま。 */
    public synchronized void restore(Long id) throws IOException {
        Mod mod = mods.findById(id).orElseThrow(() -> new IllegalArgumentException("MODが見つかりません。"));
        if (!mod.isWithdrawn()) throw new IllegalArgumentException("既に公開中です。");
        var jar = storage.productionPath(mod.getStoredFileName(), false);
        storage.validateStoredFile(jar);
        try {
            var digest = java.security.MessageDigest.getInstance("SHA-256");
            try (var stream = new java.security.DigestInputStream(java.nio.file.Files.newInputStream(jar), digest)) {
                stream.transferTo(java.io.OutputStream.nullOutputStream());
            }
            if (mod.getFileHash() == null || !mod.getFileHash().equals(java.util.HexFormat.of().formatHex(digest.digest()))) {
                throw new IllegalArgumentException("保管ファイルのハッシュが一致しません。再公開できません。");
            }
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256が利用できません。", impossible);
        }
        if (mod.getThumbnailName() != null) {
            storage.validateStoredFile(storage.productionPath(mod.getThumbnailName(), true));
        }
        tx.executeWithoutResult(status -> {
            if (mods.restore(id) == 0) throw new IllegalArgumentException("既に公開中です。");
        });
    }
}
