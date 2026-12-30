package com.modhub.controller;

import com.modhub.dto.ModForm;
import com.modhub.exception.DuplicateFileException;
import com.modhub.exception.FileMoveFailedException;
import com.modhub.exception.RateLimitExceededException;
import com.modhub.model.DeletionRequest;
import com.modhub.model.Mod;
import com.modhub.model.User;
import com.modhub.repository.UserRepository;
import com.modhub.service.ModService;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.io.IOException;
import java.util.Optional;

/**
 * MOD の閲覧・投稿・編集・削除申請を担う中心的なコントローラ。
 *
 * <p>一覧と詳細は未ログインでも閲覧できる公開画面、投稿・編集・削除申請は
 * ログイン必須である。特に編集と削除申請は「投稿者本人だけ」という所有権チェックを
 * {@link PreAuthorize} でメソッド単位に課している（チェック失敗時は
 * {@code GlobalExceptionHandler} が 403 画面へ振り分ける）。</p>
 *
 * <p>ファイルアップロードを伴う処理では、入力エラーや業務エラーが発生しても
 * フォーム画面に戻れるよう、エラー時はセレクトボックス用の一覧などを
 * モデルへ再設定してからフォームを再表示する。</p>
 */
@Controller
public class ModController {

    private final ModService modService;
    private final UserRepository userRepository;

    public ModController(ModService modService, UserRepository userRepository) {
        this.modService = modService;
        this.userRepository = userRepository;
    }

    /**
     * 現在の認証情報からログイン中の {@link User} エンティティを取得するヘルパー。
     * 認証済みであることと DB 上のユーザーが存在することは別問題のため、
     * 見つからない場合は不整合として {@link IllegalStateException} を投げる。
     *
     * @param authentication Spring Security が注入する認証情報
     * @return ログインユーザー
     */
    private User currentUser(Authentication authentication) {
        return userRepository.findByUsername(authentication.getName())
                .orElseThrow(() -> new IllegalStateException("ログインユーザーが見つかりません。"));
    }

    /**
     * トップ／MOD 一覧を表示する（カード形式、絞り込み検索、20件／ページ）。
     *
     * <p>キーワード・バージョン・ローダーは任意の絞り込み条件で、未指定（null）の
     * 条件はサービス層側で「絞り込まない」として扱われる。並び順は新着順
     * （createdAt の降順）固定。検索条件の現在値は、画面で選択状態を保持し
     * ページングリンクにも引き継げるよう、そのままモデルへ戻している。</p>
     *
     * @param keyword タイトル等への部分一致キーワード（任意）
     * @param versionId バージョンによる絞り込み（任意）
     * @param loaderId ローダーによる絞り込み（任意）
     * @param page 0 始まりのページ番号（デフォルト 0）
     * @param model ビューへ渡す属性
     * @return テンプレート名 "index"
     */
    @GetMapping({"/", "/mods"})
    public String index(@RequestParam(required = false) String keyword,
                        @RequestParam(required = false) Long versionId,
                        @RequestParam(required = false) Long loaderId,
                        @RequestParam(defaultValue = "0") int page,
                        Model model) {
        if (keyword != null && keyword.length() > 200) keyword = keyword.substring(0, 200);
        Pageable pageable = PageRequest.of(Math.max(0, Math.min(page, 10000)), 20, Sort.by(Sort.Direction.DESC, "createdAt"));
        Page<Mod> mods = modService.findMods(keyword, versionId, loaderId, pageable);
        model.addAttribute("mods", mods);
        model.addAttribute("versions", modService.findAllVersions());
        model.addAttribute("loaders", modService.findAllLoaders());
        model.addAttribute("keyword", keyword);
        model.addAttribute("versionId", versionId);
        model.addAttribute("loaderId", loaderId);
        return "index";
    }

    /**
     * MOD 詳細を表示する。
     *
     * <p>存在しない ID の場合は {@link IllegalArgumentException} を投げ、
     * {@code GlobalExceptionHandler} に 404 画面への振り分けを任せる。</p>
     *
     * <p>編集・削除申請ボタンの表示制御のため、閲覧者が「投稿者本人か」
     * 「管理者か」「削除申請が対応待ちか」を判定してモデルへ渡す。
     * 本人判定では、未ログイン時に principal が文字列 "anonymousUser" になる
     * Spring Security の仕様を除外している点に注意（名前の偶然の一致による
     * 誤判定を防ぐため）。</p>
     *
     * @param id 表示対象の MOD ID
     * @param model ビューへ渡す属性
     * @param authentication 閲覧者の認証情報（未ログイン時は匿名認証が入る場合がある）
     * @return テンプレート名 "mod-detail"
     */
    @GetMapping("/mods/{id}")
    public String detail(@PathVariable Long id, Model model, Authentication authentication) {
        Mod mod = modService.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("指定されたMODが見つかりません。"));
        model.addAttribute("modItem", mod);
        boolean isOwner = authentication != null && authentication.isAuthenticated()
                && !"anonymousUser".equals(authentication.getPrincipal())
                && mod.getUser() != null
                && mod.getUser().getUsername().equals(authentication.getName());
        boolean isAdmin = authentication != null && authentication.getAuthorities().stream()
                .anyMatch(a -> a.getAuthority().equals("ROLE_ADMIN"));
        model.addAttribute("isOwner", isOwner);
        model.addAttribute("isAdmin", isAdmin);
        model.addAttribute("hasPendingRequest", modService.hasPendingDeletionRequest(mod));
        Optional<DeletionRequest> pending = modService.findPendingDeletionRequest(mod);
        model.addAttribute("pendingRequest", pending.orElse(null));
        return "mod-detail";
    }

    /**
     * MOD 新規投稿フォームを表示する。
     * 新規／編集で同じテンプレート（mod-form）を使い回すため、
     * {@code editMode=false} で新規であることを画面側へ伝える。
     *
     * <p>直接投稿は管理者のみ。一般ユーザーはアップロード申請フォームへ誘導する
     * （申請フローは {@link UploadRequestController} を参照）。</p>
     *
     * @param model ビューへ渡す属性
     * @param authentication 閲覧者の認証情報
     * @return テンプレート名 "mod-form"（一般ユーザーの場合は申請フォームへのリダイレクト）
     */
    @GetMapping("/mods/new")
    public String newForm(Model model, Authentication authentication) {
        if (!currentUser(authentication).isAdmin()) {
            return "redirect:/upload-requests/new";
        }
        model.addAttribute("modForm", new ModForm());
        model.addAttribute("versions", modService.findAllVersions());
        model.addAttribute("loaders", modService.findAllLoaders());
        model.addAttribute("editMode", false);
        return "mod-form";
    }

    /**
     * MOD を新規投稿する（管理者のみ）。
     *
     * <p>一般ユーザーの投稿はアップロード申請制になったため、即時公開される
     * この直接投稿は管理者専用とし、{@link PreAuthorize} で ROLE_ADMIN に制限する。
     * 一般ユーザーが送信した場合は {@code GlobalExceptionHandler} が 403 画面へ振り分ける。</p>
     *
     * <p>jar ファイルは投稿に必須だが、ファイル入力は DTO のフィールドではないため
     * {@code @Valid} では検証できない。そこで未選択チェックをここで行い、
     * エラーは便宜上 title フィールドに紐付けて {@code bindingResult} に追加する
     * （フォーム上部にまとめて表示させるため）。サムネイルは任意。</p>
     *
     * <p>サービス層のエラーは性質で分けて捕捉しているが、いずれも利用者へ
     * メッセージを見せてフォームへ戻す点は共通：重複ファイル・投稿頻度制限・
     * 入力不備は利用者側の問題、ファイル移動失敗や I/O エラーはサーバ側の問題である。
     * フォーム再表示時はセレクトボックス用の一覧を再設定しないと画面が壊れるため、
     * 各分岐で versions／loaders／editMode を必ず入れ直している。</p>
     *
     * @param form 投稿フォームの入力値
     * @param bindingResult バリデーション結果
     * @param jarFile アップロードされた MOD 本体（必須）
     * @param thumbnailFile アップロードされたサムネイル画像（任意）
     * @param authentication 投稿者の認証情報
     * @param model ビューへ渡す属性
     * @return 成功時は作成した MOD の詳細へのリダイレクト、エラー時は "mod-form"
     */
    @PreAuthorize("hasRole('ADMIN')")
    @PostMapping("/mods")
    public String create(@Valid @ModelAttribute("modForm") ModForm form,
                         BindingResult bindingResult,
                         @RequestParam("jarFile") MultipartFile jarFile,
                         @RequestParam(defaultValue = "false") boolean rightsConfirmed,
                         @RequestParam(value = "thumbnailFile", required = false) MultipartFile thumbnailFile,
                         Authentication authentication, Model model) {
        if (!rightsConfirmed) bindingResult.reject("rights.required", "配布権限と利用ガイドラインを確認してください。");
        if (jarFile == null || jarFile.isEmpty()) {
            bindingResult.rejectValue("title", "jar.required", "MODファイル (.jar) を選択してください。");
        }
        if (bindingResult.hasErrors()) {
            model.addAttribute("versions", modService.findAllVersions());
            model.addAttribute("loaders", modService.findAllLoaders());
            model.addAttribute("editMode", false);
            return "mod-form";
        }
        try {
            Mod mod = modService.createMod(form, jarFile, thumbnailFile, currentUser(authentication));
            return "redirect:/mods/" + mod.getId();
        } catch (DuplicateFileException | RateLimitExceededException | IllegalArgumentException e) {
            bindingResult.reject("upload.failed", e.getMessage());
            model.addAttribute("versions", modService.findAllVersions());
            model.addAttribute("loaders", modService.findAllLoaders());
            model.addAttribute("editMode", false);
            return "mod-form";
        } catch (FileMoveFailedException | IOException e) {
            bindingResult.reject("upload.failed", e.getMessage());
            model.addAttribute("versions", modService.findAllVersions());
            model.addAttribute("loaders", modService.findAllLoaders());
            model.addAttribute("editMode", false);
            return "mod-form";
        }
    }

    /**
     * MOD 編集フォームを表示する（投稿者本人のみ）。
     * 所有権チェックは {@link PreAuthorize} でメソッド実行前に行われる。
     * 既存の値を初期値としてフォームに詰め替え、{@code editMode=true} で
     * 新規投稿と画面の出し分けを行う。
     *
     * @param id 編集対象の MOD ID
     * @param model ビューへ渡す属性
     * @return テンプレート名 "mod-form"
     */
    @PreAuthorize("@modSecurity.isOwner(#id, authentication)")
    @GetMapping("/mods/{id}/edit")
    public String editForm(@PathVariable Long id, Model model) {
        Mod mod = modService.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("指定されたMODが見つかりません。"));
        ModForm form = new ModForm();
        form.setTitle(mod.getTitle());
        form.setDescription(mod.getDescription());
        if (mod.getVersion() != null) {
            form.setVersionId(mod.getVersion().getId());
        }
        if (mod.getLoader() != null) {
            form.setLoaderId(mod.getLoader().getId());
        }
        model.addAttribute("modItem", mod);
        model.addAttribute("modForm", form);
        model.addAttribute("versions", modService.findAllVersions());
        model.addAttribute("loaders", modService.findAllLoaders());
        model.addAttribute("editMode", true);
        return "mod-form";
    }

    /**
     * MOD の編集内容を保存する（投稿者本人のみ）。
     *
     * <p>新規投稿との違い：jar／サムネイルはどちらも任意で、未選択の場合は
     * 既存ファイルを引き継ぐ（その判定はサービス層側）。エラー時にフォームへ
     * 戻す際は、画面表示に必要な対象 MOD 本体（modItem）も再取得して入れ直す。
     * なお頻度制限は新規投稿のみが対象のため、ここでは捕捉していない。</p>
     *
     * @param id 編集対象の MOD ID
     * @param form 編集フォームの入力値
     * @param bindingResult バリデーション結果
     * @param jarFile 差し替える場合のみ指定される MOD 本体（任意）
     * @param thumbnailFile 差し替える場合のみ指定されるサムネイル画像（任意）
     * @param authentication 編集者の認証情報
     * @param model ビューへ渡す属性
     * @return 成功時は編集した MOD の詳細へのリダイレクト、エラー時は "mod-form"
     */
    @PreAuthorize("@modSecurity.isOwner(#id, authentication)")
    @PostMapping("/mods/{id}/edit")
    public String update(@PathVariable Long id,
                         @Valid @ModelAttribute("modForm") ModForm form,
                         BindingResult bindingResult,
                         @RequestParam(value = "jarFile", required = false) MultipartFile jarFile,
                         @RequestParam(defaultValue = "false") boolean rightsConfirmed,
                         @RequestParam(value = "thumbnailFile", required = false) MultipartFile thumbnailFile,
                         Authentication authentication, Model model) {
        if (((jarFile != null && !jarFile.isEmpty()) || (thumbnailFile != null && !thumbnailFile.isEmpty())) && !rightsConfirmed) {
            bindingResult.reject("rights.required", "配布権限と利用ガイドラインを確認してください。");
        }
        if (bindingResult.hasErrors()) {
            Mod mod = modService.findById(id).orElseThrow();
            model.addAttribute("modItem", mod);
            model.addAttribute("versions", modService.findAllVersions());
            model.addAttribute("loaders", modService.findAllLoaders());
            model.addAttribute("editMode", true);
            return "mod-form";
        }
        try {
            Mod mod = modService.updateMod(id, form, jarFile, thumbnailFile, currentUser(authentication));
            return "redirect:/mods/" + mod.getId();
        } catch (DuplicateFileException | IllegalArgumentException e) {
            bindingResult.reject("upload.failed", e.getMessage());
            Mod mod = modService.findById(id).orElseThrow();
            model.addAttribute("modItem", mod);
            model.addAttribute("versions", modService.findAllVersions());
            model.addAttribute("loaders", modService.findAllLoaders());
            model.addAttribute("editMode", true);
            return "mod-form";
        } catch (FileMoveFailedException | IOException e) {
            bindingResult.reject("upload.failed", e.getMessage());
            Mod mod = modService.findById(id).orElseThrow();
            model.addAttribute("modItem", mod);
            model.addAttribute("versions", modService.findAllVersions());
            model.addAttribute("loaders", modService.findAllLoaders());
            model.addAttribute("editMode", true);
            return "mod-form";
        }
    }

    /**
     * MOD の削除申請を送信する（投稿者本人のみ）。
     *
     * <p>即時削除ではなく管理者の承認制のため、ここでは申請レコードの作成のみを行い、
     * 実際の削除は管理者側の承認処理（AdminController）に委ねる。理由は任意入力。
     * 既に申請中など状態が不正な場合は {@link IllegalStateException}、
     * 対象が存在しない場合は {@link IllegalArgumentException} が投げられ、
     * いずれも詳細画面へ戻してフラッシュ属性でエラーを表示する。</p>
     *
     * @param id 削除申請対象の MOD ID
     * @param reason 削除理由（任意）
     * @param authentication 申請者の認証情報
     * @param redirectAttributes 結果メッセージの受け渡し用
     * @return 対象 MOD の詳細へのリダイレクト
     */
    @PreAuthorize("@modSecurity.isOwner(#id, authentication)")
    @PostMapping("/mods/{id}/delete-request")
    public String requestDeletion(@PathVariable Long id,
                                  @RequestParam(value = "reason", required = false) String reason,
                                  Authentication authentication,
                                  RedirectAttributes redirectAttributes) {
        try {
            modService.requestDeletion(id, reason, currentUser(authentication));
            redirectAttributes.addFlashAttribute("message", "削除申請を送信しました。管理者の承認をお待ちください。");
        } catch (IllegalStateException | IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/mods/" + id;
    }
}
