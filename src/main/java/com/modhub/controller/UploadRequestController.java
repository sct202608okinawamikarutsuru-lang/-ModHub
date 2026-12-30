package com.modhub.controller;

import com.modhub.dto.ModForm;
import com.modhub.exception.DuplicateFileException;
import com.modhub.exception.RateLimitExceededException;
import com.modhub.model.UploadRequest;
import com.modhub.model.User;
import com.modhub.repository.UserRepository;
import com.modhub.service.ModService;
import com.modhub.service.UploadRequestService;
import jakarta.validation.Valid;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.io.IOException;

/**
 * 一般ユーザーの Mod アップロード申請を扱うコントローラ。
 *
 * <p>一般ユーザーは Mod を直接公開できないため、投稿はこの申請フローに一本化する
 * （管理者は従来通り {@link ModController} から即時公開する）。
 * 申請フォームの入力項目は通常投稿と共通の {@link ModForm} を使い、
 * 送信されたファイルは審査待ち領域に隔離保存され、承認されるまで公開されない。</p>
 *
 * <p>申請履歴は本人のものだけを表示する。他人の申請を引く手段はこのコントローラには
 * 用意せず、管理者向けの閲覧は {@link AdminController} 側に寄せている。</p>
 */
@Controller
public class UploadRequestController {

    private final UploadRequestService uploadRequestService;
    private final ModService modService;
    private final UserRepository userRepository;

    public UploadRequestController(UploadRequestService uploadRequestService,
                                   ModService modService,
                                   UserRepository userRepository) {
        this.uploadRequestService = uploadRequestService;
        this.modService = modService;
        this.userRepository = userRepository;
    }

    /** ログインユーザーのエンティティ取得ヘルパー（ModController と同じ流儀）。 */
    private User currentUser(Authentication authentication) {
        return userRepository.findByUsername(authentication.getName())
                .orElseThrow(() -> new IllegalStateException("ログインユーザーが見つかりません。"));
    }

    /**
     * アップロード申請フォームを表示する。
     * 入力項目は通常投稿と共通だが、送信先と見出しが申請用になるため
     * テンプレートは分けている（upload-request-form）。
     */
    @GetMapping("/upload-requests/new")
    public String newForm(Model model) {
        model.addAttribute("modForm", new ModForm());
        model.addAttribute("versions", modService.findAllVersions());
        model.addAttribute("loaders", modService.findAllLoaders());
        return "upload-request-form";
    }

    /**
     * アップロード申請を送信する。
     * jar の必須チェックやエラー時のフォーム再表示の扱いは
     * {@link ModController#create} と揃えている。
     * 成功時は自分の申請履歴へリダイレクトし、結果をフラッシュ属性で伝える。
     */
    @PostMapping("/upload-requests")
    public String submit(@Valid @ModelAttribute("modForm") ModForm form,
                         BindingResult bindingResult,
                         @RequestParam("jarFile") MultipartFile jarFile,
                         @RequestParam(defaultValue = "false") boolean rightsConfirmed,
                         @RequestParam(value = "thumbnailFile", required = false) MultipartFile thumbnailFile,
                         Authentication authentication, Model model,
                         RedirectAttributes redirectAttributes) {
        if (!rightsConfirmed) bindingResult.reject("rights.required", "配布権限と利用ガイドラインを確認してください。");
        if (jarFile == null || jarFile.isEmpty()) {
            bindingResult.rejectValue("title", "jar.required", "MODファイル (.jar) を選択してください。");
        }
        if (bindingResult.hasErrors()) {
            model.addAttribute("versions", modService.findAllVersions());
            model.addAttribute("loaders", modService.findAllLoaders());
            return "upload-request-form";
        }
        try {
            UploadRequest request = uploadRequestService.submitRequest(
                    form, jarFile, thumbnailFile, currentUser(authentication));
            redirectAttributes.addFlashAttribute("message",
                    "アップロード申請を送信しました。管理者の審査が完了すると公開されます。");
            return "redirect:/upload-requests";
        } catch (DuplicateFileException | RateLimitExceededException | IllegalArgumentException e) {
            bindingResult.reject("upload.failed", e.getMessage());
            model.addAttribute("versions", modService.findAllVersions());
            model.addAttribute("loaders", modService.findAllLoaders());
            return "upload-request-form";
        } catch (IOException e) {
            bindingResult.reject("upload.failed", "ファイルの保存に失敗しました。しばらく待ってから再度お試しください。");
            model.addAttribute("versions", modService.findAllVersions());
            model.addAttribute("loaders", modService.findAllLoaders());
            return "upload-request-form";
        }
    }

    /** 自分の申請履歴を表示する（審査中／承認済み／却下の状態と、却下理由・公開先リンクを含む）。 */
    @GetMapping("/upload-requests")
    public String myRequests(Model model, Authentication authentication) {
        var requests = uploadRequestService.findMyRequests(currentUser(authentication));
        model.addAttribute("requests", requests);
        model.addAttribute("publicModIds", uploadRequestService.publicModIds(requests));
        return "my-upload-requests";
    }
}
