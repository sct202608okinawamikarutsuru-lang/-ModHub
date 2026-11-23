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
 * 管理者機能 (ROLE_ADMIN のみ。URLレベルでも /admin/** を制限している)。
 */
@Controller
public class AdminController {

    private final AdminService adminService;
    private final ModService modService;

    public AdminController(AdminService adminService, ModService modService) {
        this.adminService = adminService;
        this.modService = modService;
    }

    /** 管理者ダッシュボード (削除申請一覧を含む)。 */
    @GetMapping("/admin")
    public String dashboard(Model model) {
        model.addAttribute("pendingRequests", adminService.findPendingRequests());
        model.addAttribute("allRequests", adminService.findAllRequests());
        model.addAttribute("versions", modService.findAllVersions());
        model.addAttribute("loaders", modService.findAllLoaders());
        return "admin";
    }

    /** マイクラのバージョンを追加する。 */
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

    /** ローダーを追加する。 */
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

    /** 削除申請を承認する。 */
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

    /** 削除申請を却下する。 */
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
