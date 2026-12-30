package com.modhub.service;

import com.modhub.model.ContentReport;
import com.modhub.model.Mod;
import com.modhub.repository.ContentReportRepository;
import com.modhub.repository.ModRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Set;

@Service
public class ContentReportService {
    private final ContentReportRepository reports;
    private final ModRepository mods;
    public ContentReportService(ContentReportRepository reports, ModRepository mods) {
        this.reports = reports; this.mods = mods;
    }

    public synchronized void submit(Long modId, String category, String details, String contact) {
        if (!Set.of("著作権・再配布", "危険なファイル", "その他").contains(category)
                || details == null || details.isBlank() || details.length() > 2000
                || (contact != null && contact.length() > 254)) {
            throw new IllegalArgumentException("通報内容を確認してください。");
        }
        if (reports.count() >= 2000) throw new IllegalStateException("現在通報の受付上限に達しています。");
        Mod mod = mods.findByIdAndWithdrawnAtIsNull(modId).orElseThrow(() -> new IllegalArgumentException("指定されたMODが見つかりません。"));
        reports.saveAndFlush(new ContentReport(mod, category, details, contact));
    }

    @PreAuthorize("hasRole('ADMIN')")
    public Page<ContentReport> list(boolean handled, int page) {
        return reports.findByHandledOrderByCreatedAtAsc(handled, PageRequest.of(Math.max(0, Math.min(page, 100)), 20));
    }

    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    public void handle(Long reportId, boolean removeMod) {
        ContentReport report = reports.findById(reportId).orElseThrow(() -> new IllegalArgumentException("通報が見つかりません。"));
        if (report.isHandled()) throw new IllegalArgumentException("この通報は対応済みです。");
        if (removeMod) {
            Mod mod = mods.findById(report.getModId()).orElse(null);
            if (mod != null) {
                if (!java.util.Objects.equals(report.getModHash(), mod.getFileHash())) {
                    throw new IllegalArgumentException("通報後にファイルが更新されています。現在のMODを再確認してください。");
                }
                mods.withdraw(mod.getId(), java.time.LocalDateTime.now(), "管理者による通報対応");
            }
        }
        report.markHandled();
        reports.save(report);
    }

    @PreAuthorize("hasRole('ADMIN')")
    public void deleteHandled(Long id) {
        ContentReport report = reports.findById(id).orElseThrow(() -> new IllegalArgumentException("通報が見つかりません。"));
        if (!report.isHandled()) throw new IllegalArgumentException("未対応の通報は削除できません。");
        reports.delete(report);
    }
}
