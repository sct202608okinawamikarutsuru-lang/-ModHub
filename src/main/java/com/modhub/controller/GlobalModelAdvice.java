package com.modhub.controller;

import com.modhub.service.UploadRequestService;
import org.springframework.security.core.Authentication;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

/**
 * 全画面共通のモデル属性を補う {@link ControllerAdvice}。
 *
 * <p>現在は「未審査のアップロード申請件数」を管理者にだけ供給し、
 * 共通ヘッダー（fragments）の管理者ダッシュボードリンクにバッジとして
 * 表示するために使う。管理者以外では DB 参照自体を行わない。</p>
 */
@ControllerAdvice
public class GlobalModelAdvice {

    private final UploadRequestService uploadRequestService;

    public GlobalModelAdvice(UploadRequestService uploadRequestService) {
        this.uploadRequestService = uploadRequestService;
    }

    /**
     * 管理者がログインしている場合のみ、未審査件数を {@code pendingUploadCount} として渡す。
     * 未ログイン時は認証情報が匿名になるため、管理者権限の有無で判定している。
     */
    @ModelAttribute
    public void addPendingUploadCount(Model model, Authentication authentication) {
        if (authentication != null && authentication.isAuthenticated()
                && authentication.getAuthorities().stream()
                        .anyMatch(a -> a.getAuthority().equals("ROLE_ADMIN"))) {
            model.addAttribute("pendingUploadCount", uploadRequestService.countPending());
        }
    }
}
