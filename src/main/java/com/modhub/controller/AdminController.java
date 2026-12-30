package com.modhub.controller;

import com.modhub.exception.FileMoveFailedException;
import com.modhub.model.UploadRequest;
import com.modhub.service.AdminService;
import com.modhub.service.FileStorageService;
import com.modhub.service.ModService;
import com.modhub.service.UploadRequestService;
import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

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
    private final UploadRequestService uploadRequestService;
    private final FileStorageService fileStorageService;

    public AdminController(AdminService adminService, ModService modService,
                           UploadRequestService uploadRequestService,
                           FileStorageService fileStorageService) {
        this.adminService = adminService;
        this.modService = modService;
        this.uploadRequestService = uploadRequestService;
        this.fileStorageService = fileStorageService;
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
        // アップロード申請も削除申請と同じく「対応待ち」と「履歴」を分けて渡す
        model.addAttribute("pendingUploadRequests", uploadRequestService.findPendingRequests());
        model.addAttribute("allUploadRequests", uploadRequestService.findAllRequests());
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
            redirectAttributes.addFlashAttribute("message", "削除申請を承認し、MODを非公開にしました。DBと実ファイルは保管しています。");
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

    // ------------------------------------------------------------------
    // アップロード申請の審査
    // ------------------------------------------------------------------

    /**
     * アップロード申請の詳細を表示する。
     * 申請内容（タイトル・対応環境・ファイル情報）を確認し、提出ファイルの
     * ダウンロードと承認／却下を行える画面。審査済みの申請では結果も表示する。
     *
     * @param id 対象のアップロード申請 ID
     * @param model ビューへ渡す属性
     * @return テンプレート名 "admin-upload-request-detail"
     */
    @GetMapping("/admin/upload-requests/{id}")
    public String uploadRequestDetail(@PathVariable Long id, Model model) {
        UploadRequest request = uploadRequestService.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("指定されたアップロード申請が見つかりません。"));
        model.addAttribute("uploadRequest", request);
        return "admin-upload-request-detail";
    }

    /**
     * 審査用に、提出された jar ファイルをダウンロードさせる。
     * ファイルはまだ審査待ち領域にあるため、本番用ダウンロード
     * （{@code DownloadController}）とは別にここで配信する。
     * 配信の作法（ストリーム返却・RFC 5987 のファイル名）は DownloadController と揃えている。
     * 処理済み（承認済み／却下）の申請ではファイルが審査待ち領域に無いため 404 になる。
     *
     * @param id 対象のアップロード申請 ID
     * @return jar ファイルを添付として返すレスポンス
     * @throws IOException ファイルの読み取りに失敗した場合
     */
    @GetMapping("/admin/upload-requests/{id}/download")
    public ResponseEntity<Resource> downloadUploadRequestFile(@PathVariable Long id) throws IOException {
        UploadRequest request = uploadRequestService.findById(id)
                .orElseThrow(() -> new FileNotFoundException("指定されたアップロード申請が見つかりません。"));
        Path filePath = fileStorageService.pendingPath(request.getStoredFileName());
        if (!Files.exists(filePath)) {
            throw new FileNotFoundException("提出ファイルが見つかりません（審査済みの申請ではファイルは移動／削除されています）。");
        }
        InputStreamResource resource = new InputStreamResource(Files.newInputStream(filePath));
        String encodedName = URLEncoder.encode(
                request.getFileName() != null ? request.getFileName() : request.getStoredFileName(),
                StandardCharsets.UTF_8).replace("+", "%20");
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("application/java-archive"))
                .contentLength(Files.size(filePath))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename*=UTF-8''" + encodedName)
                .body(resource);
    }

    /**
     * アップロード申請を承認し、通常の Mod として公開する。
     * 承認処理本体（Mod 作成・ファイルの本番移動）は
     * {@link UploadRequestService#approve(Long)} が担う。
     *
     * @param id 対象のアップロード申請 ID
     * @param redirectAttributes 結果メッセージの受け渡し用
     * @return ダッシュボードへのリダイレクト
     */
    @PostMapping("/admin/upload-requests/{id}/approve")
    public String approveUpload(@PathVariable Long id, RedirectAttributes redirectAttributes) {
        try {
            uploadRequestService.approve(id);
            redirectAttributes.addFlashAttribute("message", "アップロード申請を承認し、MODを公開しました。");
        } catch (IllegalArgumentException | IllegalStateException e) {
            redirectAttributes.addFlashAttribute("error", e.getMessage());
        } catch (FileMoveFailedException e) {
            // ファイル移動失敗はサービス層で補償済みのため、ここでは結果だけ伝える
            redirectAttributes.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/admin";
    }

    /**
     * アップロード申請を却下する（提出ファイルは削除され、公開はされない）。
     * 却下理由は任意で、申請者の履歴画面に表示される。
     *
     * @param id 対象のアップロード申請 ID
     * @param reason 却下理由（任意）
     * @param redirectAttributes 結果メッセージの受け渡し用
     * @return ダッシュボードへのリダイレクト
     */
    @PostMapping("/admin/upload-requests/{id}/reject")
    public String rejectUpload(@PathVariable Long id,
                               @RequestParam(value = "reason", required = false) String reason,
                               RedirectAttributes redirectAttributes) {
        try {
            uploadRequestService.reject(id, reason);
            redirectAttributes.addFlashAttribute("message", "アップロード申請を却下しました。");
        } catch (IllegalArgumentException | IllegalStateException e) {
            redirectAttributes.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/admin";
    }
}
