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

@Controller
public class ModController {

    private final ModService modService;
    private final UserRepository userRepository;

    public ModController(ModService modService, UserRepository userRepository) {
        this.modService = modService;
        this.userRepository = userRepository;
    }

    private User currentUser(Authentication authentication) {
        return userRepository.findByUsername(authentication.getName())
                .orElseThrow(() -> new IllegalStateException("ログインユーザーが見つかりません。"));
    }

    /** トップ / MOD一覧 (カード形式、絞り込み検索、20件/ページ)。 */
    @GetMapping({"/", "/mods"})
    public String index(@RequestParam(required = false) String keyword,
                        @RequestParam(required = false) Long versionId,
                        @RequestParam(required = false) Long loaderId,
                        @RequestParam(defaultValue = "0") int page,
                        Model model) {
        Pageable pageable = PageRequest.of(page, 20, Sort.by(Sort.Direction.DESC, "createdAt"));
        Page<Mod> mods = modService.findMods(keyword, versionId, loaderId, pageable);
        model.addAttribute("mods", mods);
        model.addAttribute("versions", modService.findAllVersions());
        model.addAttribute("loaders", modService.findAllLoaders());
        model.addAttribute("keyword", keyword);
        model.addAttribute("versionId", versionId);
        model.addAttribute("loaderId", loaderId);
        return "index";
    }

    /** MOD詳細。 */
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

    /** MOD新規投稿フォーム。 */
    @GetMapping("/mods/new")
    public String newForm(Model model) {
        model.addAttribute("modForm", new ModForm());
        model.addAttribute("versions", modService.findAllVersions());
        model.addAttribute("loaders", modService.findAllLoaders());
        model.addAttribute("editMode", false);
        return "mod-form";
    }

    /** MOD新規投稿。 */
    @PostMapping("/mods")
    public String create(@Valid @ModelAttribute("modForm") ModForm form,
                         BindingResult bindingResult,
                         @RequestParam("jarFile") MultipartFile jarFile,
                         @RequestParam(value = "thumbnailFile", required = false) MultipartFile thumbnailFile,
                         Authentication authentication, Model model) {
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

    /** MOD編集フォーム (本人のみ)。 */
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

    /** MOD編集 (本人のみ)。 */
    @PreAuthorize("@modSecurity.isOwner(#id, authentication)")
    @PostMapping("/mods/{id}/edit")
    public String update(@PathVariable Long id,
                         @Valid @ModelAttribute("modForm") ModForm form,
                         BindingResult bindingResult,
                         @RequestParam(value = "jarFile", required = false) MultipartFile jarFile,
                         @RequestParam(value = "thumbnailFile", required = false) MultipartFile thumbnailFile,
                         Authentication authentication, Model model) {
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

    /** 削除申請 (本人のみ)。 */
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
