package com.modhub.controller;

import com.modhub.service.AdminService;
import com.modhub.service.ModService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/**
 * 管理者向け機能のコントローラ。
 *
 * <p>マスタデータ（Minecraftバージョン／ローダー）の追加と、ユーザーからの
 * MOD削除申請の承認・却下を扱う。いずれも管理者専用の操作であるため、
 * 本コントローラ自体の認可に加え、セキュリティ設定側でも URL レベルで
 * {@code /admin/**} を ROLE_ADMIN のみに制限している（二重の防御）。</p>
 *
 * <p>各 POST ハンドラは処理後に必ず {@code redirect:/admin} へリダイレクトし、
 * 結果は {@link RedirectAttributes} のフラッシュ属性でダッシュボードに伝える。
 * これによりブラウザの再読み込みによる二重送信を防ぐ（PRG パターン）。</p>
 */
@Controller
public class AdminController {

    private final AdminService adminService;
    private final ModService modService;

    public AdminController(AdminService adminService, ModService modService) {
        this.adminService = adminService;
        this.modService = modService;
    }

    /**
     * 管理者ダッシュボードを表示する。
     *
     * <p>未対応の削除申請（対応待ち）と全申請履歴を分けて渡すのは、
     * 画面上で「対応が必要なもの」を際立たせるため。またマスタ追加フォーム用に
     * 登録済みのバージョン／ローダー一覧も併せて渡す。</p>
     *
     * @param model ビュー（admin テンプレート）へ渡す属性
     * @return テンプレート名 "admin"
     */
    @GetMapping("/admin")
    public String dashboard(Model model) {
        model.addAttribute("pendingRequests", adminService.findPendingRequests());
        model.addAttribute("allRequests", adminService.findAllRequests());
        model.addAttribute("versions", modService.findAllVersions());
        model.addAttribute("loaders", modService.findAllLoaders());
        return "admin";
    }

    /**
     * Minecraft のバージョン（マスタ）を追加する。
     *
     * <p>空文字や重複などの入力不備はサービス層が
     * {@link IllegalArgumentException} で知らせる前提のため、ここではそれを捕捉し、
     * 例外メッセージをそのままエラー表示用フラッシュ属性に載せる。
     * 成功メッセージでは前後の空白を取り除いた名前を表示する（登録側でも
     * 同様に正規化される想定）。</p>
     *
     * @param name 追加するバージョン名（フォーム入力値）
     * @param redirectAttributes リダイレクト先へ一度だけ表示するメッセージの受け渡し用
     * @return ダッシュボードへのリダイレクト
     */
    @PostMapping("/admin/masters/version")
    public String addVersion(@RequestParam String name, RedirectAttributes redirectAttributes) {
        try {
            adminService.addVersion(name);
            redirectAttributes.addFlashAttribute("message", "バージョン「" + name.trim() + "」を追加しました。");
        } catch (IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/admin";
    }

    /**
     * ローダー（Forge / Fabric 等のマスタ）を追加する。
     * 処理の流れは {@link #addVersion(String, RedirectAttributes)} と同じ。
     *
     * @param name 追加するローダー名（フォーム入力値）
     * @param redirectAttributes 結果メッセージの受け渡し用
     * @return ダッシュボードへのリダイレクト
     */
    @PostMapping("/admin/masters/loader")
    public String addLoader(@RequestParam String name, RedirectAttributes redirectAttributes) {
        try {
            adminService.addLoader(name);
            redirectAttributes.addFlashAttribute("message", "ローダー「" + name.trim() + "」を追加しました。");
        } catch (IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/admin";
    }

    /**
     * 削除申請を承認し、対象 MOD を実際に削除する。
     *
     * <p>申請が存在しない場合は {@link IllegalArgumentException}、
     * 既に処理済みなど状態が不正な場合は {@link IllegalStateException} が
     * サービス層から投げられるため、両方を捕捉してエラー表示に切り替える。</p>
     *
     * @param id 対象の削除申請 ID
     * @param redirectAttributes 結果メッセージの受け渡し用
     * @return ダッシュボードへのリダイレクト
     */
    @PostMapping("/admin/deletion-requests/{id}/approve")
    public String approve(@PathVariable Long id, RedirectAttributes redirectAttributes) {
        try {
            adminService.approveDeletion(id);
            redirectAttributes.addFlashAttribute("message", "削除申請を承認し、MODを削除しました。");
        } catch (IllegalArgumentException | IllegalStateException e) {
            redirectAttributes.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/admin";
    }

    /**
     * 削除申請を却下する（MOD は削除されない）。
     * 例外の扱いは {@link #approve(Long, RedirectAttributes)} と同じ。
     *
     * @param id 対象の削除申請 ID
     * @param redirectAttributes 結果メッセージの受け渡し用
     * @return ダッシュボードへのリダイレクト
     */
    @PostMapping("/admin/deletion-requests/{id}/reject")
    public String reject(@PathVariable Long id, RedirectAttributes redirectAttributes) {
        try {
            adminService.rejectDeletion(id);
            redirectAttributes.addFlashAttribute("message", "削除申請を却下しました。");
        } catch (IllegalArgumentException | IllegalStateException e) {
            redirectAttributes.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/admin";
    }
}
